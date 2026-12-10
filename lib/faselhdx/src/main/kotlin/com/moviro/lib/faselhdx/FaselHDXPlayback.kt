package com.moviro.lib.faselhdx

import android.webkit.CookieManager
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import com.lagradost.nicehttp.requestCreator
import okhttp3.Interceptor
import okhttp3.Request
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.nodes.Document

class FaselHDXPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    private val cloudflareKiller by lazy { CloudflareKiller() }

    val cfInterceptor: Interceptor get() = cloudflareKiller

    private val cfLock = Mutex()

    private val cfScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var cfJob: Deferred<Boolean>? = null

    @Volatile private var cfSolved = false

    @Volatile private var cfSolvedAt = 0L

    @Volatile private var cfFailedAt = 0L
    // A failed pre-warm must not create a "no items" window for the user.

    @Volatile private var cfQuiet = false

    companion object {
        private const val CF_TTL_MS = 20 * 60 * 1000L          // reuse a good clearance cookie
        private const val CF_FAIL_TTL_MS = 60 * 1000L           // do not loop on a failed solve
        private const val CF_SOLVE_TIMEOUT_MS = 30_000L         // WebView budget for one challenge
        private const val CF_SOLVE_WAIT_MS = 75_000L            // max wait for the shared solve
        private const val CF_POLL_MS = 5_000L                    // wait for the cookie to arrive
        private const val REQUEST_TIMEOUT_MS = 25_000L          // every plain HTTP request
        private const val PLAYER_VIEW_TIMEOUT_MS = 20_000L
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"
    }

    private fun cfIsFresh(): Boolean =
        cfSolved && System.currentTimeMillis() - cfSolvedAt < CF_TTL_MS

    private fun cfRecentlyFailed(): Boolean =
        cfFailedAt > 0L && System.currentTimeMillis() - cfFailedAt < CF_FAIL_TTL_MS

    /**
     * cf_clearance cookie currently stored in this app's WebView cookie jar.
     * The jar survives app restarts, so a device that solved the challenge
     * once does not need a WebView again until the cookie expires.
     */

    private fun cookieFromJar(): String? {
        return try {
            CookieManager.getInstance()
                ?.getCookie(mainUrl)
                ?.takeIf { it.contains("cf_clearance") }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Waits (up to [CF_SOLVE_WAIT_MS]) for the single shared Cloudflare
     * solve. The solve runs in its own scope because the WebView call blocks
     * the thread it is called on; waiting for it inline is what used to
     * freeze the whole home page.
     * Returns true when a usable clearance cookie is available.
     */

    suspend fun ensureCf(): Boolean {
        if (cfIsFresh()) return true
        if (cfRecentlyFailed()) return false

        val job = try {
            cfLock.withLock {
                val running = cfJob
                if (running != null && running.isActive) {
                    running
                } else {
                    cfScope.async {
                        val solved = solveCf()
                        cfSolved = solved
                        if (solved) {
                            cfSolvedAt = System.currentTimeMillis()
                        } else if (!cfQuiet) {
                            cfFailedAt = System.currentTimeMillis()
                        }
                        solved
                    }.also { cfJob = it }
                }
            }
        } catch (_: Throwable) {
            return false
        }

        return try {
            withTimeoutOrNull(CF_SOLVE_WAIT_MS) { job.await() } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun solveCf(): Boolean {
        // The app's own bypass: WebView solve, clearance cached per host.
        if (warmUp()) return true
        // Android TV WebViews that Cloudflare rejects as old browsers.
        if (solveWithWebView(USER_AGENT)) return warmUp()
        return false
    }

    /** One request that lets CloudflareKiller solve and cache the clearance. */

    private suspend fun warmUp(): Boolean {
        val doc = try {
            withTimeoutOrNull(CF_SOLVE_TIMEOUT_MS + 15_000L) {
                app.get(
                    "$mainUrl/most_recent",
                    headers = cfHeaders(),
                    interceptor = cfInterceptor
                ).document
            }
        } catch (_: Throwable) {
            null
        }
        return doc != null && !isCloudflareChallenge(doc)
    }

    /**
     * Opens a hidden WebView on a listing page and lets the JS challenge
     * pass, then keeps the cf_clearance cookie from the WebView's own
     * requests (falling back to its cookie jar) in the app cookie jar.
     */

    private suspend fun solveWithWebView(userAgent: String?): Boolean {
        // A stale clearance from an earlier session must not make the
        // callback below report success before this challenge actually passed.
        val staleCookie = cookieFromJar()
        var freshCookie: String? = null
        try {
            WebViewResolver(
                // Never treat a matching URL as "done"; the callback decides.
                interceptUrl = Regex(".^"),
                // Fire the callback for every request the WebView makes.
                additionalUrls = listOf(Regex(".")),
                userAgent = userAgent,
                // OkHttp inside the WebView breaks Cloudflare's cookies.
                useOkhttp = false,
                timeout = CF_SOLVE_TIMEOUT_MS
            ).resolveUsingWebView("$mainUrl/most_recent") { request: Request ->
                // Reading the cookie from the intercepted request works even
                // when the device's cookie jar cannot be read back or syncs
                // late, which is common on TV boxes.
                request.header("Cookie")
                    ?.takeIf { it.contains("cf_clearance") }
                    ?.let {
                        freshCookie = it
                        true
                    } ?: false
            }
        } catch (_: Throwable) {
        }

        var cookie = freshCookie ?: cookieFromJar()?.takeIf { it != staleCookie }
        var waited = 0L
        while (cookie == null && waited < CF_POLL_MS) {
            delay(500)
            waited += 500
            cookie = freshCookie ?: cookieFromJar()?.takeIf { it != staleCookie }
        }
        if (cookie.isNullOrBlank()) return false

        // Keep the clearance for CloudflareKiller and the next app start.
        try {
            val manager = CookieManager.getInstance()
            manager.setCookie(mainUrl, cookie)
            manager.setCookie("https://faselhd.cc", cookie)
            manager.flush()
        } catch (_: Throwable) {
        }
        return true
    }

    fun cfHeaders(extra: Map<String, String> = emptyMap()): Map<String, String> {
        val headers = HashMap<String, String>(extra)
        headers.putIfAbsent("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        headers.putIfAbsent("Accept-Language", "ar,en-US;q=0.9,en;q=0.8")
        // The user agent and the clearance cookie are added by CloudflareKiller.
        return headers
    }

    fun invalidateCf() {
        cfSolved = false
        cfSolvedAt = 0L
        cfFailedAt = System.currentTimeMillis()
    }

    private suspend fun fetchDocument(url: String, referer: String? = null): Document? {
        return try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                app.get(
                    url,
                    referer = referer,
                    headers = cfHeaders(),
                    interceptor = cfInterceptor
                ).document
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Plain request with the clearance cookie; when Cloudflare still
     * challenges it (cookie missing, expired, or the jar was not synced yet)
     * the challenge is solved and the request is retried once.
     */

    suspend fun cfGet(url: String, referer: String? = null): Document? {
        var doc = fetchDocument(url, referer)
        if (doc != null && !isCloudflareChallenge(doc)) return doc

        if (!ensureCf()) return null

        doc = fetchDocument(url, referer)
        if (doc != null && !isCloudflareChallenge(doc)) return doc

        // The clearance we used is not accepted; force a new solve next time.
        invalidateCf()
        return null
    }

    fun isCloudflareChallenge(doc: Document): Boolean {
        val title = doc.selectFirst("title")?.text().orEmpty()
        return title.contains("Just a moment", ignoreCase = true) ||
                title.contains("Attention Required", ignoreCase = true) ||
                doc.selectFirst("form#challenge-form, div#cf-challenge-stage, body#challenge-body") != null
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Main Page
    // ──────────────────────────────────────────────────────────────────────────

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = cfGet(data) ?: return false

        // Collect every server (player) URL: the iframe plus each server tab.
        val playerUrls = LinkedHashSet<String>()
        doc.select("iframe[name=player_iframe], iframe[src*=video_player], iframe[data-src*=video_player]")
            .forEach { f ->
                val u = f.attr("data-src").ifBlank { f.attr("src") }.trim()
                if (u.startsWith("http")) playerUrls.add(u)
            }
        doc.select("ul.tabs-ul li[onclick], li[onclick*=video_player]").forEach { li ->
            Regex("""(https?://[^'"]*video_player\?player_token=[^'"]+)""")
                .find(li.attr("onclick"))
                ?.groupValues?.get(1)?.trim()
                ?.let { playerUrls.add(it) }
        }
        if (playerUrls.isEmpty()) return false

        var anyFound = false
        for (playerUrl in playerUrls) {
            if (resolveWithWebView(playerUrl, data, callback)) anyFound = true
        }
        return anyFound
    }

    /**
     * The player host can have its own Cloudflare protection, so only touch
     * CloudflareKiller when a cheap probe actually hits a challenge. This keeps
     * the old behaviour without a second blocking WebView on every title.
     */

    private suspend fun warmPlayerHost(playerUrl: String, referer: String) {
        val probe = fetchDocument(playerUrl, referer)
        if (probe == null || !isCloudflareChallenge(probe)) return
        try {
            WebViewResolver(
                interceptUrl = Regex(".^"),
                additionalUrls = listOf(Regex(".")),
                userAgent = null,
                useOkhttp = false,
                timeout = PLAYER_VIEW_TIMEOUT_MS
            ).resolveUsingWebView(playerUrl, referer = referer)
        } catch (_: Throwable) {
        }
    }

    private suspend fun resolveWithWebView(
        playerUrl: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            warmPlayerHost(playerUrl, referer)

            val resolver = WebViewResolver(
                interceptUrl = Regex("""\.m3u8|\.mp4"""),
                userAgent = null,
                // OkHttp breaks Cloudflare's cookie handling inside the WebView.
                useOkhttp = false,
                timeout = PLAYER_VIEW_TIMEOUT_MS,
                script = """
                    (function() {
                        try {
                            ['.jw-icon-display','.play-button','.btn-play','.vjs-big-play-button','.pd-play']
                                .forEach(function(s){var e=document.querySelector(s);if(e){try{e.click();}catch(_){}}});
                            var v=document.querySelector('video');if(v){try{v.play();}catch(_){}}
                        } catch(_) {}
                    })();
                """.trimIndent()
            )
            val videoUrl = resolver.resolveUsingWebView(
                requestCreator(
                    "GET", playerUrl,
                    headers = mapOf("User-Agent" to USER_AGENT, "Referer" to referer)
                )
            ).first?.url?.toString()

            when {
                videoUrl.isNullOrBlank() -> false
                videoUrl.contains(".m3u8", ignoreCase = true) -> {
                    M3u8Helper.generateM3u8(name, videoUrl, referer = mainUrl).forEach(callback)
                    true
                }
                videoUrl.contains(".mp4", ignoreCase = true) -> {
                    callback.invoke(
                        newExtractorLink(name, "$name MP4", videoUrl, ExtractorLinkType.VIDEO) {
                            this.referer = mainUrl
                            this.quality = Qualities.Unknown.value
                        }
                    )
                    true
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun prewarm() {
        cfScope.launch {
            delay(3_000)
            cfQuiet = true
            try {
                ensureCf()
            } catch (_: Throwable) {
            } finally {
                cfQuiet = false
            }
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Cloudflare clearance: solve once, reuse everywhere
    // ──────────────────────────────────────────────────────────────────────────

}
