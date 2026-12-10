package com.moviro

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

import com.moviro.lib.faselhdx.FaselHDXPlayback

class FaselHDX : MainAPI() {
    override var mainUrl = "https://www.faselhd.cc"

    override var name = "FaselHDX"

    override val usesWebView = true

    override val hasMainPage = true

    override var lang = "ar"

    override val hasDownloadSupport = true

    override val supportedTypes = setOf(
        TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.AsianDrama
    )

    // The app kills the whole home page after 30 s; allow room for one
    // Cloudflare solve plus the parallel section requests.

    override val getMainPageTimeoutMs: Long? = 150_000L

    override val searchTimeoutMs: Long? = 120_000L

    override val loadTimeoutMs: Long? = 60_000L

    override val loadLinksTimeoutMs: Long? = 60_000L

    /*
     * faselhd.cc serves only its landing page (/) plainly: every listing
     * (/most_recent, /series, /movies, …), the search AJAX, the feeds and
     * the sitemaps answer with a Cloudflare "Just a moment..." managed
     * challenge, so the clearance cookie has to be obtained once from the
     * device's WebView.
     *
     * Instead of driving that WebView by hand, the app's own bypass is used
     * (CloudflareKiller). It is the same code in every CloudStream version,
     * it caches the clearance per host, reuses the WebView user agent that
     * obtained it and attaches both to every request. It is shared by all
     * requests here, and the first solve is serialised: CloudStream asks
     * every home section in parallel, and starting one WebView per section
     * is what used to hang the home page.
     *
     * When that solve fails, the challenge is tried once more in a WebView
     * that announces a current desktop Chrome: several Android TV WebViews
     * are rejected by Cloudflare as old browsers and only pass when their
     * user agent is modern. The cookie of that attempt is written back to
     * the app cookie jar, which is exactly where CloudflareKiller looks
     * for it. A failed solve is cached for a short while so a locked-out
     * device shows "no items" quickly instead of hanging the home page.
     *
     * Finally, the plugin warms the clearance as soon as the app loads the
     * plugins (see FaselHDXPlugin), so opening FaselHDX later shows the
     * home page without waiting for the challenge.
     */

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

    override val mainPage = mainPageOf(
        "$mainUrl/most_recent"   to "المضاف حديثاَ",
        "$mainUrl/series"        to "مسلسلات",
        "$mainUrl/movies"        to "أفلام",
        "$mainUrl/asian-series"  to "مسلسلات آسيوية",
        "$mainUrl/anime"         to "الأنمي",
        "$mainUrl/tvshows"       to "البرامج التلفزيونية",
        "$mainUrl/dubbed-movies" to "أفلام مدبلجة",
        "$mainUrl/hindi"         to "أفلام هندية",
        "$mainUrl/asian-movies"  to "أفلام آسيوية",
        "$mainUrl/anime-movies"  to "أفلام أنمي",
    )

    /**
     * Warms the Cloudflare clearance when the app loads the plugins, so the
     * first visit to FaselHDX does not pay for the challenge.
     */

    fun prewarm() = playback.prewarm()

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page == 1) request.data else "${request.data.trimEnd('/')}/page/$page"
        val doc = playback.cfGet(url)
        // Listing/category pages use div.postDiv; the home page uses div.blockMovie.
        val list = doc?.select("div.postDiv, div.blockMovie")?.mapNotNull { it.toSearchResult() }
            ?: emptyList()
        return newHomePageResponse(request.name, list)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val href = selectFirst("a")?.attr("href")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        val title = selectFirst("div.h1, div.h5, .h1, .h5")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        val img = selectFirst("div.imgdiv-class img") ?: selectFirst("img")
        var posterUrl = img?.attr("data-src")?.trim().orEmpty().ifEmpty { img?.attr("src") }
        if (!posterUrl.isNullOrEmpty() && posterUrl.startsWith("//"))
            posterUrl = "https:$posterUrl"
        val quality = selectFirst("span.quality")?.text()
        return newMovieSearchResponse(title, href, TvType.Movie) {
            if (!posterUrl.isNullOrEmpty()) this.posterUrl = posterUrl
            this.quality = getQualityFromString(quality)
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Search – live search via WordPress admin-ajax (the /?s= route is 403)
    // ──────────────────────────────────────────────────────────────────────────

    override suspend fun search(query: String): List<SearchResponse> {
        val ajaxUrl = "$mainUrl/wp-admin/admin-ajax.php"
        val request: suspend () -> Document? = {
            try {
                withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                    app.post(
                        ajaxUrl,
                        data = mapOf("action" to "dtc_live", "trsearch" to query),
                        referer = mainUrl,
                        headers = playback.cfHeaders(mapOf("X-Requested-With" to "XMLHttpRequest")),
                        interceptor = playback.cfInterceptor
                    ).document
                }
            } catch (_: Throwable) {
                null
            }
        }

        var doc = request()
        if (doc == null || playback.isCloudflareChallenge(doc)) {
            if (!playback.ensureCf()) return emptyList()
            doc = request()
        }
        if (doc == null || playback.isCloudflareChallenge(doc)) {
            playback.invalidateCf()
            return emptyList()
        }
        return doc.select("div.postDiv").mapNotNull { it.toSearchResult() }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Load (detail page)
    // ──────────────────────────────────────────────────────────────────────────

    override suspend fun load(url: String): LoadResponse? {
        val doc = playback.cfGet(url) ?: return null
        val title = doc.selectFirst(".singleInfo .title, .singleInfo h1, div.title")
            ?.ownText()?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("title")?.text()
                ?.replace(" - فاصل إعلاني FaselHD", "")
                ?.replace(" - فاصل إعلاني", "")
                ?.trim() ?: ""
        val poster = doc.selectFirst("div.posterImg img")?.attr("src")?.trim()
        val desc   = doc.selectFirst("div.singleDesc p")?.text()
        val infoRows = doc.select("div#singleList div[class*=col-]")
        val year = infoRows.find { it.text().contains("سنة الإنتاج") }
            ?.text()?.let { Regex("""\d{4}""").find(it)?.value?.toIntOrNull() }
        val duration = infoRows.find { it.text().contains("مدة") }
            ?.text()?.substringAfter(":")?.trim()?.filter(Char::isDigit)?.toIntOrNull()
        val episodes = doc.select("div#epAll a").mapNotNull { el ->
            val epUrl = el.attr("href").trim().ifEmpty { return@mapNotNull null }
            val epTitle = el.text().trim()
            val epNum = Regex("""الحلقة\s*(\d+)""").find(epTitle)
                ?.groupValues?.get(1)?.toIntOrNull()
            newEpisode(epUrl) { name = epTitle; episode = epNum }
        }
        val recommendations = doc.select("div.postDiv").mapNotNull { it.toSearchResult() }
        return if (episodes.isEmpty()) {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster; this.year = year
                this.plot = desc; this.duration = duration
                this.recommendations = recommendations
            }
        } else {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster; this.year = year
                this.plot = desc; this.recommendations = recommendations
            }
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Load Links
    // The player (video_player?player_token=…) builds its jwplayer HLS playlist
    // from heavily obfuscated JS, so the only reliable way to get the master
    // .m3u8 is to let the page run inside a WebView and intercept the request.
    // ──────────────────────────────────────────────────────────────────────────

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.resolve(data, isCasting, subtitleCallback, callback)

    private val playback by lazy { FaselHDXPlayback({ mainUrl }, { name }) }

}
