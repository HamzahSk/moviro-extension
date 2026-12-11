package com.moviro
import com.moviro.lib.fivetv.FiveTVProviderPlayback.ServerTarget

import com.moviro.lib.fivetv.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.Qualities
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URL

class FiveTVProvider : MainAPI() {
    private val playback by lazy { FiveTVProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://5tv.rest"
    override var name = "5TV"
    override var lang = "ar"
    override val hasMainPage = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Anime
    )

    override val mainPage = mainPageOf(
        mainUrl to "الرئيسية"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val document = app.get(mainUrl, headers = browserHeaders).document
        val homeSections = mutableListOf<HomePageList>()

        document.select("section.ftv-home-section").forEach { section ->
            val sectionTitle = section.selectFirst("h2")?.text()?.trim() ?: return@forEach
            val items = mutableListOf<SearchResponse>()

            section.select("article.ftv-home-poster-card").forEach { card ->
                parseCard(card)?.let { items.add(it) }
            }

            section.select("article.ftv-home-episode-card").forEach { card ->
                parseEpisodeCard(card)?.let { items.add(it) }
            }

            section.select("article.ftv-status-row__card").forEach { card ->
                parseStatusCard(card)?.let { items.add(it) }
            }

            if (items.isNotEmpty()) {
                homeSections.add(HomePageList(sectionTitle, items))
            }
        }

        return newHomePageResponse(homeSections)
    } }

    private fun parseCard(element: Element): SearchResponse? { with(playback) {
        val title = element.selectFirst(".ftv-home-poster-card__title")?.text()?.trim() ?: return null
        val url = element.selectFirst(".ftv-home-poster-card__image")?.attr("href") ?: return null
        val poster = element.selectFirst("img")?.let {
            it.attr("src").ifEmpty { it.attr("data-src") }
        }

        val isMovie = element.hasClass("ftv-home-poster-card--movie") || url.contains("/movie/")

        return if (isMovie) {
            newMovieSearchResponse(title, url, TvType.Movie) {
                this.posterUrl = poster
            }
        } else {
            newTvSeriesSearchResponse(title, url, TvType.TvSeries) {
                this.posterUrl = poster
            }
        }
    } }

    private fun parseEpisodeCard(element: Element): SearchResponse? { with(playback) {
        val titleEl = element.selectFirst(".ftv-home-episode-card__title") ?: return null
        val title = titleEl.text().trim()
        val url = titleEl.attr("href") ?: return null
        val poster = element.selectFirst("img")?.let {
            it.attr("src").ifEmpty { it.attr("data-src") }
        }
        val meta = element.selectFirst(".ftv-home-episode-card__meta")?.text()?.replace("\n", " ")?.trim()
        val fullTitle = if (!meta.isNullOrEmpty()) "$title ($meta)" else title

        return newTvSeriesSearchResponse(fullTitle, url, TvType.TvSeries) {
            this.posterUrl = poster
        }
    } }

    private fun parseStatusCard(element: Element): SearchResponse? { with(playback) {
        val link = element.selectFirst("a.ftv-status-row__link") ?: return null
        val url = link.attr("href") ?: return null
        val title = element.selectFirst("h3")?.text()?.trim() ?: return null
        val poster = element.selectFirst("img")?.attr("src")

        return newTvSeriesSearchResponse(title, url, TvType.TvSeries) {
            this.posterUrl = poster
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val searchUrl = "$mainUrl/search/?q=$query"
        val document = app.get(searchUrl, headers = browserHeaders).document

        return document.select(".ftv-search-grid article").mapNotNull { element ->
            parseCard(element)
        }
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        var finalUrl = url
        if (url.contains("/episode/")) {
            try {
                val epDoc = app.get(url, headers = browserHeaders).document
                val backLink = epDoc.selectFirst("a.ftv-episode-poster-back")?.attr("href")
                if (!backLink.isNullOrEmpty()) {
                    finalUrl = backLink
                }
            } catch (_: Exception) {}
        }

        val document = app.get(finalUrl, headers = browserHeaders).document

        val title = document.selectFirst("h1.ftv-content-hero__title")?.text()?.trim() ?: return null
        val poster = document.selectFirst(".ftv-content-hero__poster img")?.attr("src")
        val description = document.selectFirst(".ftv-content-hero__description p")?.text()?.trim()
        val year = document.selectFirst(".ftv-content-hero__year a")?.text()?.trim()?.toIntOrNull()
        val genres = document.select(".ftv-content-hero__genres a").map { it.text().trim() }

        val isMovie = finalUrl.contains("/movie/")

        return if (isMovie) {
            newMovieLoadResponse(title, finalUrl, TvType.Movie, finalUrl) {
                this.posterUrl = poster
                this.plot = description
                this.year = year
                this.tags = genres
            }
        } else {
            val episodes = mutableListOf<Episode>()
            val episodeElements = document.select(".ftv-series-episodes-grid .ftv-episode-completion-item, .ftv-episodes-grid .ftv-episode-completion-item")

            episodeElements.forEach { el ->
                val epHref = el.selectFirst("a.ftv-series-episode-card, a.ftv-episode-card")?.attr("href") ?: return@forEach
                val epTitle = el.selectFirst(".ftv-series-episode-card__body strong, .ftv-episode-card__text strong")?.text()?.trim() ?: "حلقة"
                val epNum = Regex("""\d+""").find(epTitle)?.value?.toIntOrNull()

                episodes.add(
                    newEpisode(epHref) {
                        this.name = epTitle
                        this.episode = epNum
                        this.posterUrl = poster
                    }
                )
            }
            episodes.sortBy { it.episode }

            newTvSeriesLoadResponse(title, finalUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = description
                this.year = year
                this.tags = genres
            }
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)
}
