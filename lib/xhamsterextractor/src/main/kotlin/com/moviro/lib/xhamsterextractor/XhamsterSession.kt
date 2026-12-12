package com.moviro.lib.xhamsterextractor

import com.moviro.lib.core.extractorClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Stateful client for the public xhamster.com site.
 *
 * Content mode is applied twice per request: the `x_content_preference_index`
 * cookie and the path prefix. `/search/<q>` answers with the cookie's mode, but
 * gay/trans listings are only served under `/gay/...` and `/shemale/...`, so
 * both are needed. A mode change bumps [epoch]; a response from the previous
 * mode never writes its `Set-Cookie` back into the jar.
 */
class XhamsterSession(
    private val client: OkHttpClient = extractorClient,
    preferredMode: XhamsterMode = XhamsterMode.STRAIGHT,
    storedCookies: String? = null,
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * Player key override (tests, and a future player revision). The default
     * embedded key is validated by the cipher checksum on every source, so a
     * stale key yields "no stream" rather than a corrupted URL.
     */
    private val keyOverride: XhamsterCipher.Key? = null,
) {
    @Volatile
    var mode: XhamsterMode = preferredMode
        private set

    val cookieJar: XhamsterCookieJar = XhamsterCookieJar.parse(storedCookies)

    private val modeMutex = Mutex()

    @Volatile
    private var epoch = 0

    private val userAgent = XhamsterUrls.USER_AGENT

    init {
        cookieJar.set(MODE_COOKIE, preferredMode.cookieValue, MODE_HOST)
        if (!cookieJar.has(CONSENT_COOKIE_NAME, now())) {
            XhamsterUrls.CONSENT_COOKIE.split(';').forEach { pair ->
                val index = pair.indexOf('=')
                if (index > 0) {
                    cookieJar.set(pair.substring(0, index).trim(), pair.substring(index + 1).trim(), MODE_HOST)
                }
            }
        }
        if (!cookieJar.has(CSRF_COOKIE, now())) cookieJar.set(CSRF_COOKIE, "1", MODE_HOST)
    }

    fun exportedCookies(): String = cookieJar.serialize()

    /** Applies the saved preference; the mode cookie is what the site actually reads. */
    suspend fun ensureMode(preferred: XhamsterMode) {
        if (mode == preferred && cookieJar.get(MODE_COOKIE, now()) == preferred.cookieValue) return
        modeMutex.withLock {
            if (mode == preferred && cookieJar.get(MODE_COOKIE, now()) == preferred.cookieValue) return
            cookieJar.set(MODE_COOKIE, preferred.cookieValue, MODE_HOST)
            mode = preferred
            epoch += 1
        }
    }

    suspend fun listing(page: Int = 1, mode: XhamsterMode = this.mode, path: String = "/"): XhamsterListing =
        withContext(Dispatchers.IO) {
            val url = XhamsterUrls.listingUrl(mode, page, path)
            val page0 = fetchPage(url, mode)
            val listing = XhamsterParser.parseListing(page0.body, page0.url)
            if (listing.items.isEmpty()) {
                throw IOException(
                    "xHamster returned no video cards for this page " +
                        "(age wall, region block, or a removed listing)",
                )
            }
            listing
        }

    suspend fun search(query: String, page: Int = 1, mode: XhamsterMode = this.mode): XhamsterListing =
        withContext(Dispatchers.IO) {
            require(query.isNotBlank()) { "xHamster search query is empty" }
            val url = XhamsterUrls.searchUrl(mode, query, page)
            val page0 = fetchPage(url, mode)
            XhamsterParser.parseListing(page0.body, page0.url)
        }

    /**
     * Loads a video page and reads fresh sources from it. CDN URLs are signed
     * and time limited, so nothing is cached between calls.
     */
    suspend fun video(target: String, mode: XhamsterMode = this.mode): XhamsterVideoDetail =
        withContext(Dispatchers.IO) {
            val url = normalizeVideoUrl(target)
            val page0 = fetchPage(url, mode)
            val initials = XhamsterParser.parseInitials(page0.body)
                ?: throw IOException(
                    "The xHamster page did not expose video data " +
                        "(age wall, login wall, region block, or removed video)",
                )
            if (!initials.path("videoModel").isObject) {
                throw IOException("The xHamster page did not expose video data (removed or restricted video)")
            }
            val key = keyOverride ?: embeddedPlayerKey()
            val preload = XhamsterParser.preloadHlsUrl(page0.body)
            val detail = XhamsterParser.parseVideo(initials, page0.url, mode, key, preload)
                ?: throw IOException("The xHamster page did not contain video metadata")
            val hlsReference = detail.streams.firstOrNull { it.type == XhamsterStreamType.HLS }?.url
            val variants = if (hlsReference != null) {
                runCatching { hlsVariants(hlsReference, page0.url) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            detail.copy(hlsVariants = variants, related = detail.related.take(24))
        }

    /** Recommendation endpoint (`/api/front/player/video-list/<id>`); falls back to page data. */
    suspend fun related(detail: XhamsterVideoDetail, mode: XhamsterMode = this.mode): List<XhamsterListingItem> =
        withContext(Dispatchers.IO) {
            for (id in listOfNotNull(detail.numericId, detail.idHash).distinct()) {
                val fetched = runCatching {
                    val body = request(
                        url = XhamsterUrls.relatedApiUrl(id),
                        mode = mode,
                        referer = detail.url,
                        accept = "application/json",
                    ).body
                    XhamsterParser.parseThumbList(XhamsterParser.parseJson(body))
                }.getOrDefault(emptyList())
                if (fetched.isNotEmpty()) return@withContext fetched
            }
            detail.related
        }

    fun hlsVariants(url: String, referer: String): List<XhamsterHlsVariant> {
        val fetched = request(
            url = url,
            mode = mode,
            referer = referer,
            accept = "application/vnd.apple.mpegurl,*/*",
        )
        // Relative variants resolve against the *final* playlist URL after redirects.
        return XhamsterParser.parseM3u8Master(fetched.body, fetched.url)
    }

    /** Turns `/videos/<slug>-<numericId>` and embed URLs into a canonical page URL. */
    fun normalizeVideoUrl(target: String): String {
        val text = target.trim()
        if (text.isEmpty()) throw IOException("xHamster video URL is empty")
        val withScheme = when {
            text.startsWith("http://", true) || text.startsWith("https://", true) -> text
            text.startsWith("//") -> "https:$text"
            else -> "https://$text"
        }
        if (!XhamsterUrls.isSiteUrl(withScheme)) throw IOException("Not an xhamster.com URL")
        return withScheme
    }

    // ------------------------------------------------------------- internals

    private data class FetchedPage(val url: String, val body: String)

    private fun fetchPage(url: String, requestedMode: XhamsterMode): FetchedPage {
        val fetched = request(url, requestedMode, referer = requestedMode.baseUrl + "/")
        if (isChallenge(fetched.body)) {
            throw IOException(
                "xHamster returned a challenge/age-verification page; " +
                    "try again later or from another region",
            )
        }
        return FetchedPage(fetched.url, fetched.body)
    }

    private data class Fetched(val url: String, val body: String)

    private fun request(
        url: String,
        mode: XhamsterMode,
        referer: String?,
        accept: String = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    ): Fetched {
        val startedEpoch = epoch
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Accept", accept)
            .apply { referer?.let { header("Referer", it) } }
        // The mode cookie belongs to *this* request, not to a newer choice.
        buildCookieHeader(url, mode).takeIf { it.isNotBlank() }?.let { builder.header("Cookie", it) }
        if (url.contains("/api/front/")) {
            builder.header("x-csrf-token", cookieJar.get(CSRF_COOKIE, now()) ?: "1")
        }

        return client.newCall(builder.build()).execute().use { response ->
            val finalUrl = response.request.url.toString()
            if (epoch == startedEpoch) {
                cookieJar.absorbAll(response.headers.values("Set-Cookie"), finalUrl, now())
                // The site may answer with a different orientation; the request mode wins.
                cookieJar.set(MODE_COOKIE, mode.cookieValue, MODE_HOST)
            }
            if (!response.isSuccessful) {
                throw IOException("xHamster returned HTTP ${response.code} for ${response.request.url.encodedPath}")
            }
            Fetched(finalUrl, response.body?.string().orEmpty())
        }
    }

    private fun buildCookieHeader(url: String, requestedMode: XhamsterMode): String {
        if (!XhamsterUrls.isSiteUrl(url)) return ""
        val scoped = cookieJar.headerFor(url, now())
        val parts = scoped.split("; ").filter {
            it.isNotBlank() && !it.startsWith("$MODE_COOKIE=") && !it.startsWith("$CSRF_COOKIE=")
        }.toMutableList()
        parts += "$MODE_COOKIE=${requestedMode.cookieValue}"
        parts += "$CSRF_COOKIE=${cookieJar.get(CSRF_COOKIE, now()) ?: "1"}"
        return parts.joinToString("; ")
    }

    private fun isChallenge(body: String): Boolean {
        if (INITIALS_MARKER.containsMatchIn(body)) return false
        return CHALLENGE.containsMatchIn(body.take(4000))
    }

    companion object {
        const val MODE_COOKIE = "x_content_preference_index"
        const val CSRF_COOKIE = "x_csrf_token"
        private const val MODE_HOST = "xhamster.com"
        private const val CONSENT_COOKIE_NAME = "cookie_accept_v2"

        private val INITIALS_MARKER = Regex("""window\.initials\s*=\s*\{""")
        private val CHALLENGE = Regex(
            """cf-challenge|challenge-platform|Just a moment\.\.\.|Access Denied|Enable JavaScript and cookies""",
            RegexOption.IGNORE_CASE,
        )

        /**
         * `window.initials.xplayerRev` decoded (verified live on 12 Dec 2026 against
         * `https://xhamster.com/videos/xhNZ6AL`). It describes the cipher *itself*
         * (algorithm order + table) and is stable across requests; the actual
         * source values and their seeds change on every page load.
         */
        private const val EMBEDDED_KEY =
            """{"id":1,"key":1237489019,""" +
                """"table":"mK5kEwoGMevnTQcqLdYz-jt394J6xy_10hSIPAROBW8lCUrZiHVDp2gNufsbX7aF","order":[4,5,1,0,2,3]}"""

        fun embeddedPlayerKey(): XhamsterCipher.Key? = XhamsterCipher.parseKey(EMBEDDED_KEY)

        /** Parsed lazily so tests can also exercise a page-supplied key. */
        fun keyFromPage(initialsRev: String?): XhamsterCipher.Key? =
            XhamsterCipher.parseKey(initialsRev) ?: embeddedPlayerKey()
    }
}

/** URL parse helper kept local so the library does not depend on provider extensions. */
internal fun String.parseHttpUrl(): okhttp3.HttpUrl? = toHttpUrlOrNull()
