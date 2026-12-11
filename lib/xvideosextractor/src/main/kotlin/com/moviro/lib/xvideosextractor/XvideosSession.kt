package com.moviro.lib.xvideosextractor

import com.moviro.lib.core.extractorClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Small stateful client for the public xvideos.com site.
 *
 * The orientation preference lives in the site session cookie (`session_token`),
 * not in local filtering: switching modes posts to
 * `/switch-sexual-orientation/<mode>/<from>` and keeps the cookies it returns.
 */
class XvideosSession(
    private val client: OkHttpClient = extractorClient,
    preferredMode: XvideosMode = XvideosMode.STRAIGHT,
    storedCookies: String? = null,
    /** Orientation the persisted cookies were last switched to; null for legacy or no session. */
    storedOrientation: XvideosMode? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    var mode: XvideosMode = preferredMode
        private set

    /** Last orientation the site session actually accepted; lesbian does not change it. */
    @Volatile
    private var orientation: XvideosMode =
        storedOrientation?.takeIf { it.switchesOrientation }
            ?: preferredMode.takeIf { it.switchesOrientation }
            ?: XvideosMode.STRAIGHT

    /** Orientation used by the stored cookie session, so a later switch posts the right `from`. */
    val orientationMode: XvideosMode get() = orientation

    val cookieJar: XvideosCookieJar = XvideosCookieJar.parse(storedCookies)

    private val switchMutex = Mutex()

    /** Bumped whenever the orientation changes so in-flight responses from the old mode are discarded. */
    @Volatile
    private var epoch = 0

    private val userAgent =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun exportedCookies(): String = cookieJar.serialize()

    /**
     * Applies the saved preference. A missing `session_token` means the previous
     * session expired, so the switch is posted again even for the same mode.
     */
    suspend fun ensureMode(preferred: XvideosMode) {
        if (isReady(preferred)) return
        switchMutex.withLock {
            if (isReady(preferred)) return
            if (!preferred.switchesOrientation) {
                // Lesbian is a tag listing; posting it would be a 404 and is not needed.
                mode = preferred
                return
            }
            switchOrientation(preferred)
        }
    }

    private fun isReady(preferred: XvideosMode): Boolean = mode == preferred &&
        (
            !preferred.switchesOrientation ||
                (cookieJar.has("session_token") && orientation == preferred)
            )

    suspend fun switchOrientation(next: XvideosMode) = withContext(Dispatchers.IO) {
        require(next.switchesOrientation) { "${next.id} is a tag listing, not a site orientation" }
        val from = orientation
        val url = XvideosUrls.switchUrl(next, from)
        val noRedirect = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        val body = "".toRequestBody("application/x-www-form-urlencoded; charset=UTF-8".toMediaType())
        val request = Request.Builder()
            .url(url)
            .post(body)
            .header("User-Agent", userAgent)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Accept", "*/*")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", XvideosUrls.SITE)
            .header("Referer", "${XvideosUrls.SITE}/")
            .apply {
                cookieJar.headerFor(url, now()).takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            }
            .build()

        noRedirect.newCall(request).execute().use { response ->
            cookieJar.absorbAll(response.headers.values("Set-Cookie"), url, now())
            if (response.code !in 200..399) {
                throw IOException("XVideos orientation switch failed with HTTP ${response.code}")
            }
        }
        orientation = next
        mode = next
        epoch += 1
    }

    suspend fun listing(
        kind: XvideosListingKind,
        page: Int = 1,
        mode: XvideosMode = this.mode,
        query: String = "",
        tag: String = "",
        period: String = "",
    ): XvideosListing = withContext(Dispatchers.IO) {
        require(kind != XvideosListingKind.SEARCH || query.isNotBlank()) { "XVideos search query is empty" }
        val url = XvideosUrls.listingUrl(kind, mode, page, query, tag, period)
        val startedEpoch = epoch
        val html = get(url, startedEpoch)
        val effective = if (epoch == startedEpoch) html else {
            // The orientation changed while this page was loading; read it again so the
            // listing matches the session that is active now.
            get(XvideosUrls.listingUrl(kind, mode, page, query, tag, period), epoch)
        }
        val listing = XvideosParser.parseListing(effective, url)
        if (listing.items.isEmpty() && effective.isBlank()) {
            throw IOException("XVideos returned an empty listing for ${url.substringBefore('?')}")
        }
        listing
    }

    suspend fun video(target: String): XvideosVideoDetail = withContext(Dispatchers.IO) {
        val url = XvideosParser.normalizeVideoUrl(target)
        val startedEpoch = epoch
        val html = get(url, startedEpoch)
        val detail = XvideosParser.parseVideo(html, url)
        if (detail.title.isBlank()) {
            throw IOException("XVideos video page could not be read (removed or region-blocked)")
        }
        val variants = detail.streams.hlsUrl?.let { hls ->
            // A failed playlist request must not drop the master URL or the MP4 sources.
            runCatching { XvideosParser.parseHls(get(hls, epoch), hls) }.getOrDefault(emptyList())
        }.orEmpty()
        detail.copy(
            streams = detail.streams.copy(hlsVariants = variants),
            related = detail.related.take(24),
        )
    }

    private fun get(url: String, expectEpoch: Int): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .apply {
                cookieJar.headerFor(url, now()).takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            }
            .build()

        return client.newCall(request).execute().use { response ->
            val finalUrl = response.request.url.toString()
            // Never let a response from the previous orientation overwrite the new session.
            if (epoch == expectEpoch) {
                cookieJar.absorbAll(response.headers.values("Set-Cookie"), finalUrl, now())
            }
            if (!response.isSuccessful) {
                throw IOException("XVideos returned HTTP ${response.code} for ${response.request.url.encodedPath}")
            }
            val body = response.body.string()
            if (isChallenge(body)) {
                throw IOException("XVideos returned an anti-bot challenge page; retry later or open the site in a browser")
            }
            body
        }
    }

    private fun isChallenge(body: String): Boolean {
        val head = body.take(4000)
        return Regex(
            """Just a moment\.\.\.|cf-challenge|challenge-platform|<title>Attention Required|Access Denied|Enable JavaScript and cookies""",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(head)
    }
}
