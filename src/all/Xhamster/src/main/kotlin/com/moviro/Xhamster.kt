package com.moviro

import android.util.Log
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.moviro.lib.core.extractorClient
import com.moviro.lib.xhamsterextractor.XhamsterListingItem
import com.moviro.lib.xhamsterextractor.XhamsterMode
import com.moviro.lib.xhamsterextractor.XhamsterPreviewSearchResponse
import com.moviro.lib.xhamsterextractor.XhamsterSession
import com.moviro.lib.xhamsterextractor.XhamsterStreamType
import com.moviro.lib.xhamsterextractor.XhamsterUrls

/**
 * xHamster catalogue.
 *
 * The saved content mode is applied through the `x_content_preference_index`
 * cookie *and* the matching path prefix (the site answers `/search/...` with the
 * cookie's mode but serves gay/transgender listings only under `/gay` and
 * `/shemale`). The `mode:*` rows switch the session for one request without
 * touching the saved preference.
 *
 * Playback comes from the page's own `xplayerSettings` sources; those values are
 * ciphered and time limited, so `loadLinks` always reloads the page instead of
 * caching a URL. Downloaded templates, trailers and previews are never emitted
 * as full videos.
 */
class Xhamster(private val preferences: XhamsterPreferences) : MainAPI() {
    override var mainUrl = XhamsterUrls.SITE
    override var name = "Xhamster"
    override val hasMainPage = true
    override var lang = "all"
    override val supportedTypes = setOf(TvType.NSFW)

    override val mainPage = mainPageOf(
        "home" to "Beranda",
        "newest" to "Terbaru",
        "mode:gay" to "Gay",
        "mode:shemale" to "Transgender",
    )

    @Volatile
    private var sessionInstance: XhamsterSession? = null

    internal fun session(): XhamsterSession = sessionInstance ?: synchronized(this) {
        sessionInstance ?: XhamsterSession(
            extractorClient,
            preferences.mode,
            preferences.cookies,
        ).also { sessionInstance = it }
    }

    /**
     * Applies the saved preference before the request. A failed sync must not
     * break browsing: the path prefix still follows the saved mode and the sync is
     * retried on the next request.
     */
    private suspend fun prepared(): XhamsterSession {
        val session = session()
        runCatching { preferences.syncSession { session } }
            .onFailure { Log.w("Xhamster", "mode sync failed: ${it.message}") }
        prefsSave(session)
        return session
    }

    private fun prefsSave(session: XhamsterSession) {
        runCatching { preferences.cookies = session.exportedCookies() }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val session = prepared()
        // Read after the sync so a change made while this page was loading is not lost.
        val mode = preferences.mode
        val listing = try {
            when {
                request.data == "home" -> session.listing(page, mode, "/")
                request.data == "newest" -> session.listing(page, mode, "/newest")
                request.data.startsWith("mode:") -> {
                    val chosen = XhamsterMode.fromId(request.data.removePrefix("mode:"))
                    session.ensureMode(chosen)
                    session.listing(page, chosen, "/")
                }
                else -> throw ErrorLoadingException("Unknown Xhamster section: ${request.data}")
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
        require(page >= 1) { "Xhamster search page must be positive" }
        if (query.isBlank()) return newSearchResponseList(emptyList(), false)
        val session = prepared()
        val listing = try {
            session.search(query.trim(), page, preferences.mode)
        } finally {
            prefsSave(session)
        }
        return newSearchResponseList(listing.items.mapNotNull { it.toSearchResponse() }, listing.hasNext)
    }

    override suspend fun load(url: String): LoadResponse {
        val session = prepared()
        val detail = try {
            session.video(url, XhamsterMode.inferFromUrl(url))
        } finally {
            prefsSave(session)
        }
        val related = runCatching { session.related(detail, XhamsterMode.inferFromUrl(url)) }
            .getOrDefault(detail.related)
        return newMovieLoadResponse(detail.title, url, TvType.NSFW, detail.url) {
            this.posterUrl = detail.thumbnail
            this.plot = detail.description
            this.tags = (detail.categories + detail.tags + detail.pornstars)
                .distinct()
                .take(MAX_TAGS)
            this.duration = detail.durationSeconds?.let { (it / 60).takeIf { minutes -> minutes > 0 } }
            this.recommendations = related.mapNotNull { it.toSearchResponse() }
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
            // Always a fresh page load: the CDN URLs are signed and expire.
            session.video(data, XhamsterMode.inferFromUrl(data))
        } finally {
            prefsSave(session)
        }

        val referer = detail.url.ifBlank { "$mainUrl/" }
        val headers = mapOf(
            "Referer" to referer,
            "User-Agent" to XhamsterUrls.USER_AGENT,
            "Origin" to XhamsterUrls.SITE,
        )
        val seen = mutableSetOf<String>()

        suspend fun emit(url: String?, title: String, type: ExtractorLinkType, quality: Int) {
            if (url.isNullOrBlank() || !seen.add(url)) return
            callback(newExtractorLink(name, title, url, type) {
                this.referer = referer
                this.headers = headers
                this.quality = quality
            })
        }

        val hls = detail.streams.filter { it.type == XhamsterStreamType.HLS }
        val mp4 = detail.streams.filter { it.type == XhamsterStreamType.MP4 }

        // Adaptive sources first: the master playlist plus its variants.
        for (stream in hls) {
            val quality = stream.resolvedHeight?.toQuality() ?: Qualities.Unknown.value
            val label = stream.resolvedHeight?.let { "$name ${it}p" } ?: "$name HLS"
            emit(stream.url, label, ExtractorLinkType.M3U8, quality)
        }
        for (variant in detail.hlsVariants) {
            emit(
                variant.url,
                "$name ${variant.quality}",
                ExtractorLinkType.M3U8,
                variant.height?.toQuality() ?: Qualities.Unknown.value,
            )
        }
        // Progressive (MP4) sources from the same page.
        for (stream in mp4) {
            val height = stream.resolvedHeight
            emit(
                stream.url,
                height?.let { "$name ${it}p" } ?: "$name MP4",
                ExtractorLinkType.VIDEO,
                height?.toQuality() ?: Qualities.Unknown.value,
            )
        }

        if (seen.isEmpty()) {
            throw ErrorLoadingException("xHamster tidak menyediakan stream yang bisa diputar untuk video ini")
        }
        return true
    }

    private fun Int.toQuality(): Int = when {
        this >= 2160 -> Qualities.P2160.value
        this >= 1440 -> Qualities.P1440.value
        this >= 1080 -> Qualities.P1080.value
        this >= 720 -> Qualities.P720.value
        this >= 480 -> Qualities.P480.value
        this >= 360 -> Qualities.P360.value
        this >= 240 -> Qualities.P240.value
        else -> Qualities.Unknown.value
    }

    private fun XhamsterListingItem.toSearchResponse(): SearchResponse? {
        if (title.isBlank() || url.isBlank()) return null
        val card = newMovieSearchResponse(title, url, TvType.NSFW) {
            this.posterUrl = thumbnail
            this.posterHeaders = mapOf(
                "Referer" to "$mainUrl/",
                "User-Agent" to XhamsterUrls.USER_AGENT,
            )
        }
        return videoPreview?.let {
            XhamsterPreviewSearchResponse(
                card,
                it,
                mapOf(
                    "Referer" to "$mainUrl/",
                    "User-Agent" to XhamsterUrls.USER_AGENT,
                ),
            )
        } ?: card
    }

    companion object {
        private const val MAX_TAGS = 24
    }
}
