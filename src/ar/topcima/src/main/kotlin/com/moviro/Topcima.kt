@file:Suppress("DEPRECATION", "DEPRECATION_ERROR", "NewApi")

package com.moviro

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.ExtractorLink
import org.jsoup.nodes.Element

import com.moviro.lib.topcima.TopcimaPlayback

class Topcima : MainAPI() {
    override var mainUrl = "https://web.topcinema.io"

    override var name = "Topcima"

    override val hasMainPage = true

    override var lang = "ar"

    override val hasDownloadSupport = true

    override val usesWebView = true

    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime
    )

    private suspend fun httpGet(url: String, referer: String? = null) =
        app.get(
            url,
            referer = referer ?: mainUrl,
            headers = playback.standardHeaders(referer ?: mainUrl),
            interceptor = playback.cfInterceptor
        )

    private suspend fun httpPost(
        url: String,
        data: Map<String, String>,
        referer: String? = null
    ) = app.post(
        url,
        data = data,
        referer = referer ?: mainUrl,
        headers = playback.postHeaders(referer ?: mainUrl),
        interceptor = playback.cfInterceptor
    )

    // ─── Main page & search ────────────────────────────────────────────────

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val document = try {
            httpGet(mainUrl).document
        } catch (t: Throwable) {

            return newHomePageResponse(request.name, emptyList())
        }
        val homePageList = arrayListOf<HomePageList>()

        val mainSlider = document.select(".Slides--Main .Slides--Item")
        if (mainSlider.isNotEmpty()) {
            val featuredList = mainSlider.mapNotNull { toSearchResponse(it) }
            if (featuredList.isNotEmpty())
                homePageList.add(HomePageList("أبرز العروض", featuredList))
        }

        document.select("section.Two--Items").forEach { section ->
            try {
                val title = section.selectFirst(".Title--Box h3")?.text()?.trim() ?: return@forEach
                val items = section.select(".Posts--List .Small--Box").mapNotNull {
                    toSearchResponse(it)
                }
                if (items.isNotEmpty()) {
                    homePageList.add(HomePageList(title, items))
                }
            } catch (e: Exception) {
                logError(e)
            }
        }
        return newHomePageResponse(homePageList)
    }

    private fun toSearchResponse(element: Element): SearchResponse? {
        val link = element.selectFirst("a") ?: return null
        val href = link.attr("abs:href").ifBlank { link.attr("href") }
        if (href.isBlank()) return null
        val title = link.attr("title").ifBlank {
            link.selectFirst("h2, h3, .title, .name")?.text()?.trim() ?: return null
        }
        val posterUrl: String? = link.selectFirst("img")?.let {
            it.attr("abs:data-src").ifBlank { it.attr("data-src") }
                .ifBlank { it.attr("abs:src") }.ifBlank { it.attr("src") }
        }?.trim()?.takeIf { it.isNotBlank() }

        val isMovie = title.contains("فيلم") || href.contains("/movie/", true) || href.contains("/film/", true)
        val isSeries = title.contains("مسلسل") || href.contains("/series/", true) || element.selectFirst(".number, .epnum") != null
        val isAnime = title.contains("انمي") || title.contains("أنمي") || title.contains("كرتون") ||
            href.contains("/anime/", true) || href.contains("/cartoon/", true)

        val type = when {
            isAnime -> TvType.Anime
            isSeries -> TvType.TvSeries
            else -> TvType.Movie
        }

        return when (type) {
            TvType.TvSeries -> newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
            }
            TvType.Anime -> newAnimeSearchResponse(title, href, TvType.Anime) {
                this.posterUrl = posterUrl
            }
            else -> newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim().ifBlank { return emptyList() }
        return try {
            val url = "$mainUrl/search/?query=${java.net.URLEncoder.encode(q, "UTF-8")}&type=all"
            val document = httpGet(url).document
            document.select(".Posts--List .Small--Box").mapNotNull { toSearchResponse(it) }
        } catch (t: Throwable) {

            emptyList()
        }
    }

    // ─── Load (movie / series) ─────────────────────────────────────────────

    override suspend fun load(url: String): LoadResponse? {
        return try {
            val document = httpGet(url).document

            val title = document.selectFirst("h1.post-title a")?.text()?.trim()
                ?: document.selectFirst("h1.post-title")?.text()?.trim()
                ?: document.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
                ?: return null

            val poster: String? = document.selectFirst(".MainSingle .left .image img")?.let {
                it.attr("abs:data-src").ifBlank { it.attr("abs:src") }
            }?.takeIf { it.isNotBlank() }
                ?: document.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() }

            val plot = document.selectFirst(".story p")?.text()?.trim()
                ?: document.selectFirst("meta[property=og:description]")?.attr("content")?.trim()

            val tags = document.select(".RightTaxContent li:contains(نوع) a").map { it.text() }
            val year =
                document.selectFirst(".RightTaxContent li:contains(الصدور) a")?.text()?.toIntOrNull()
            val scoreValue = document.selectFirst(".imdbR span")?.text()?.toDoubleOrNull()
            val actors =
                document.select(".RightTaxContent li.actor a").map { Actor(it.text(), it.attr("abs:href")) }

            val isTvSeries = document.selectFirst("section.tabs, section.allseasonss") != null

            if (isTvSeries) {
                var episodes = emptyList<Episode>()
                val seasonsElements = document.select("section.allseasonss .Small--Box.Season a")
                if (seasonsElements.isNotEmpty()) {
                    episodes = seasonsElements.amap { seasonLink ->
                        val seasonUrl = seasonLink.attr("abs:href").ifBlank { seasonLink.attr("href") }
                        val seasonPoster: String? = seasonLink.selectFirst("img")?.let {
                            it.attr("abs:data-src").ifBlank { it.attr("abs:src") }.takeIf { it.isNotBlank() }
                        }
                        val seasonNum =
                            seasonLink.selectFirst(".epnum")?.text()?.replace("الموسم", "")?.trim()
                                ?.toIntOrNull()

                        val seasonDoc = try {
                            httpGet(seasonUrl).document
                        } catch (_: Exception) {
                            return@amap emptyList()
                        }
                        seasonDoc.select(".allepcont .row > a").map { ep ->
                            val epUrl = ep.attr("abs:href").ifBlank { ep.attr("href") }
                            val data = "$epUrl/watch/||$epUrl/download/"
                            val epTitle = ep.selectFirst("h2")?.text()?.trim()
                            val epThumb: String? = ep.selectFirst("img")?.let {
                                it.attr("abs:data-src").ifBlank { it.attr("abs:src") }.takeIf { it.isNotBlank() }
                            }
                            val episodeNumber =
                                ep.selectFirst(".epnum")?.text()?.replace("الحلقة", "")?.trim()
                                    ?.toIntOrNull()
                            newEpisode(data = data) {
                                name = epTitle
                                season = seasonNum
                                episode = episodeNumber
                                posterUrl = epThumb ?: seasonPoster
                            }
                        }.reversed()
                    }.flatten()
                }
                if (episodes.isEmpty()) {
                    val seasonNumFromTitle = title.let {
                        Regex("""الموسم (\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull()
                    } ?: 1
                    episodes = document.select(".allepcont .row > a").map { ep ->
                        val epUrl = ep.attr("abs:href").ifBlank { ep.attr("href") }
                        val data = "$epUrl/watch/||$epUrl/download/"
                        val epTitle = ep.selectFirst("h2")?.text()?.trim()
                        val epThumb: String? = ep.selectFirst("img")?.let {
                            it.attr("abs:data-src").ifBlank { it.attr("abs:src") }.takeIf { it.isNotBlank() }
                        }
                        val episodeNumber =
                            ep.selectFirst(".epnum")?.text()?.replace("الحلقة", "")?.trim()
                                ?.toIntOrNull()

                        newEpisode(data = data) {
                            name = epTitle
                            season = seasonNumFromTitle
                            episode = episodeNumber
                            posterUrl = epThumb ?: poster
                        }
                    }.reversed()
                }

                newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = poster
                    this.plot = plot
                    this.year = year
                    this.tags = tags
                    this.score = Score.from10(scoreValue)
                }
            } else {
                val data = "$url/watch/||$url/download/"
                newMovieLoadResponse(title, url, TvType.Movie, data) {
                    this.posterUrl = poster
                    this.plot = plot
                    this.year = year
                    this.tags = tags
                    this.score = Score.from10(scoreValue)
                }
            }
        } catch (t: Throwable) {

            logError(t)
            null
        }
    }

    // ─── Link resolution helpers ───────────────────────────────────────────

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.resolve(data, isCasting, subtitleCallback, callback)

    private val playback by lazy { TopcimaPlayback({ mainUrl }, { name }) }

}
