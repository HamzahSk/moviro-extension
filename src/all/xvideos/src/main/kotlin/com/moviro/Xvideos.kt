package com.moviro

import android.util.Log
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.moviro.lib.core.extractorClient
import com.moviro.lib.xvideosextractor.XvideosPreviewSearchResponse
import com.moviro.lib.xvideosextractor.XvideosListingItem
import com.moviro.lib.xvideosextractor.XvideosListingKind
import com.moviro.lib.xvideosextractor.XvideosMode
import com.moviro.lib.xvideosextractor.XvideosSession
import com.moviro.lib.xvideosextractor.XvideosUrls

/**
 * XVideos catalogue.
 *
 * The saved content mode is applied through the site session cookie (see
 * [XvideosPreferences]), so home, search, tags and related rows follow it.
 * Lesbian is the exception: the site has no lesbian orientation, so its home
 * row uses `/tags/lesbian` while search and related keep the site's own settings.
 * The `mode:*` rows show one orientation without changing the saved default.
 * Playback comes from the page's own `setVideoHLS` / `setVideoUrlHigh` /
 * `setVideoUrlLow` values; signed CDN queries are passed through unchanged.
 */
class Xvideos(private val preferences: XvideosPreferences) : MainAPI() {
    override var mainUrl = XvideosUrls.SITE
    override var name = "XVideos"
    override val hasMainPage = true
    override var lang = "all"
    override val supportedTypes = setOf(TvType.NSFW)

    override val mainPage = mainPageOf(
        "home" to "New",
        "best" to "Popular This Month",
        "tag:lesbian" to "Lesbian",
        "mode:gay" to "Gay",
        "mode:trans" to "Trans",
    )

    @Volatile
    private var sessionInstance: XvideosSession? = null

    internal fun session(): XvideosSession = sessionInstance ?: synchronized(this) {
        sessionInstance ?: XvideosSession(
            extractorClient,
            preferences.mode,
            preferences.cookies,
            preferences.storedOrientation,
        ).also { sessionInstance = it }
    }

    /**
     * Applies the saved preference before the request. A failed orientation switch
     * must not break browsing: the listing paths still follow the saved mode and
     * the switch is retried on the next request.
     */
    private suspend fun prepared(): XvideosSession {
        val session = session()
        runCatching { preferences.syncSession { session } }
            .onFailure { Log.w("XVideos", "mode sync failed: ${it.message}") }
        prefsSave(session)
        return session
    }

    private fun prefsSave(session: XvideosSession) {
        runCatching { preferences.cookies = session.exportedCookies() }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val session = prepared()
        // Read after the sync so a change made while this page was loading is not lost.
        val mode = preferences.mode
        val listing = try {
            when {
                request.data == "home" -> session.listing(XvideosListingKind.HOME, page, mode)
                request.data == "best" -> session.listing(
                    XvideosListingKind.BEST,
                    page,
                    mode,
                    period = XvideosUrls.currentMonthMillis(),
                )
                request.data.startsWith("tag:") -> session.listing(
                    XvideosListingKind.TAG,
                    page,
                    mode,
                    tag = request.data.removePrefix("tag:"),
                )
                request.data.startsWith("mode:") -> session.listing(
                    XvideosListingKind.HOME,
                    page,
                    XvideosMode.fromId(request.data.removePrefix("mode:")),
                )
                else -> throw ErrorLoadingException("Unknown XVideos section: ${request.data}")
            }
        } finally {
            prefsSave(session)
        }
        return newHomePageResponse(
            request.name,
            listing.items.mapNotNull { it.toSearchResponse() },
            hasNext = listing.hasNext,
        )
    }

    override suspend fun search(query: String): List<SearchResponse> = search(query, 1).items

    override suspend fun search(query: String, page: Int): SearchResponseList {
        require(page >= 1) { "XVideos search page must be positive" }
        if (query.isBlank()) return newSearchResponseList(emptyList(), false)
        val session = prepared()
        val listing = try {
            session.listing(
                XvideosListingKind.SEARCH,
                page,
                preferences.mode,
                query = query.trim(),
            )
        } finally {
            prefsSave(session)
        }
        return newSearchResponseList(listing.items.mapNotNull { it.toSearchResponse() }, listing.hasNext)
    }

    override suspend fun load(url: String): LoadResponse {
        val session = prepared()
        val detail = try {
            session.video(url)
        } finally {
            prefsSave(session)
        }
        return newMovieLoadResponse(detail.title, url, TvType.NSFW, detail.url) {
            this.posterUrl = detail.thumbnail
            this.plot = detail.description
            this.tags = detail.tags
            this.duration = detail.durationSeconds?.let { (it / 60).takeIf { minutes -> minutes > 0 } }
            this.recommendations = detail.related.mapNotNull { it.toSearchResponse() }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val session = prepared()
        val detail = try {
            session.video(data)
        } finally {
            prefsSave(session)
        }

        val referer = "$mainUrl/"
        val headers = mapOf("Referer" to referer, "User-Agent" to USER_AGENT)
        val seen = mutableSetOf<String>()

        suspend fun emit(url: String?, title: String, type: ExtractorLinkType, quality: Int) {
            if (url.isNullOrBlank() || !seen.add(url)) return
            callback(newExtractorLink(name, title, url, type) {
                this.referer = referer
                this.headers = headers
                this.quality = quality
            })
        }

        val hls = detail.streams.hlsUrl
        if (!hls.isNullOrBlank()) {
            val variants = detail.streams.hlsVariants
            emit(hls, "$name HLS", ExtractorLinkType.M3U8, variants.mapNotNull { it.height }.maxOrNull() ?: Qualities.Unknown.value)
            for (variant in variants) {
                emit(variant.url, "$name ${variant.quality}", ExtractorLinkType.M3U8, variant.height ?: Qualities.Unknown.value)
            }
        }
        // The page labels its progressive files 360p (high) and 240p (low); the same
        // URL can be used for both on some videos, hence the shared dedupe set.
        emit(detail.streams.mp4High, "$name 360p", ExtractorLinkType.VIDEO, Qualities.P360.value)
        emit(detail.streams.mp4Low, "$name 240p", ExtractorLinkType.VIDEO, Qualities.P240.value)

        if (seen.isEmpty()) {
            throw ErrorLoadingException("XVideos did not expose a playable stream for this video")
        }
        return true
    }

    private fun XvideosListingItem.toSearchResponse(): SearchResponse? {
        if (title.isBlank() || url.isBlank()) return null
        val card = newMovieSearchResponse(title, url, TvType.NSFW) {
            this.posterUrl = thumbnail
            this.posterHeaders = mapOf("Referer" to "$mainUrl/")
        }
        return videoPreview?.let {
            XvideosPreviewSearchResponse(card, it, mapOf("Referer" to "$mainUrl/", "User-Agent" to USER_AGENT))
        } ?: card
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
