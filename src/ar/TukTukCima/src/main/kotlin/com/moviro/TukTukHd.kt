package com.moviro
import com.moviro.lib.tuktukcima.TukTukHdPlayback.InertiaProps

import com.moviro.lib.tuktukcima.TukTukHdPlayback.InertiaResponse

import com.moviro.lib.tuktukcima.TukTukHdPlayback.MirrorItem

import com.moviro.lib.tuktukcima.TukTukHdPlayback.StreamItem

import com.moviro.lib.tuktukcima.TukTukHdPlayback.StreamsData

import com.moviro.lib.tuktukcima.*

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.nodes.Element
import java.net.URLEncoder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.JsUnpacker
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.delay
import java.net.URI
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson

class TukTukHd : MainAPI() {
    private val playback by lazy { TukTukHdPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://tuktukhd.com"
    override var name = "TukTukcima"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)
    override val mainPage = mainPageOf(
        "$mainUrl/recent/page/" to "المضاف حديثاً",
        "$mainUrl/category/movies-2/page/" to "أحدث الأفلام",
        "$mainUrl/category/series-1/page/" to "أحدث الحلقات",
        "$mainUrl/category/movies-2/%d8%a7%d9%81%d9%84%d8%a7%d9%85-%d9%85%d8%af%d8%a8%d9%84%d8%ac%d8%a9/page/" to "أفلام مدبلجة"
    )
    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val url = request.data + page
        val document = app.get(url).document
        val home = document.select("li.Small--Box, div.Block--Item").mapNotNull {
            toSearchResult(it)
        }
        return newHomePageResponse(request.name, home)
    } }
    private fun toSearchResult(element: Element): SearchResponse? { with(playback) {
        val linkTag = element.selectFirst("a") ?: return null
        val title = element.selectFirst(".title")?.text() ?: linkTag.attr("title")
        val href = fixUrl(linkTag.attr("href"))
        val imgTag = element.selectFirst("img")
        val posterUrl = imgTag?.attr("data-src").takeIf { !it.isNullOrEmpty() }
            ?: imgTag?.attr("src")
        val isMovie =
            !title.contains("مسلسل") && !title.contains("حلقة") && !href.contains("series")

        return if (isMovie) {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
            }
        } else {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
            }
        }
    } }
        override suspend fun search(query: String): List<SearchResponse> {
            return search(query, 1)?.items ?: emptyList()
        }

    override suspend fun search(query: String, page: Int): SearchResponseList? = with(playback) {  coroutineScope {

        val encoded = URLEncoder.encode(query, "utf-8")
        val page1 = (page - 1) * 2 + 1
        val page2 = page1 + 1

        val urls = listOf(
            "$mainUrl/?s=$encoded&page=$page1",
            "$mainUrl/?s=$encoded&page=$page2"
        )

        val results = urls.map { url ->
            async {
                runCatching {
                    val doc = app.get(url).document
                    doc.select("div.Block--Item, li.Small--Box")
                        .mapNotNull { toSearchResult(it) }
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
        val cleaned = mergeSimilarResults(results)

        newSearchResponseList(cleaned, cleaned.isNotEmpty())
    } }
    private fun mergeSimilarResults(list: List<SearchResponse>): List<SearchResponse> { with(playback) {

        val grouped = mutableMapOf<String, SearchResponse>()

        for (item in list) {

            val title = item.name
            if (title.contains("فيلم", true) ||
                title.contains("فلم", true) ||
                title.contains("movie", true)
            ) {
                grouped[item.url] = item
                continue
            }
            val normalized = title
                .replace(Regex("""الحلقة\s*\d+"""), "")
                .replace(Regex("""episode\s*\d+""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\d+$"""), "")
                .trim()
            if (!grouped.containsKey(normalized)) {
                grouped[normalized] = item
            }
        }

        return grouped.values.toList()
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        val doc = app.get(url).document
        val fullTitle = doc.selectFirst("h1.post-title a")?.text() ?: doc.selectFirst("h1")?.text() ?: "Unknown"
        val cleanTitle = fullTitle.replace(Regex("""\s*(الحلقة\s*\d+|الموسم\s*\d+|مترجم|مدبلج).*"""), "").trim()

        val desc = doc.select(".story p").text()
        val poster = doc.selectFirst(".MainSingle .left .image img")?.attr("src")
        val bgPoster = doc.selectFirst(".homepage__bg")?.attr("style")?.substringAfter("url(")?.substringBefore(")") ?: poster

        val year = doc.select(".RightTaxContent a[href*='release-year']").text().filter { it.isDigit() }.toIntOrNull()
        val ratingText = doc.select(".imdbS strong").text()
        val scoreValue = ratingText.toDoubleOrNull()?.times(1000)?.toInt()
        val isSeries = doc.select(".allepcont, .allseasonss, .SeriesEpisodes, .SeriesSeasons").isNotEmpty()

        if (isSeries) {
            val episodesList = ArrayList<Episode>()
            val seasonElements = doc.select(".allseasonss .Block--Item a, .SeriesSeasons .Block--Item a")

            if (seasonElements.isNotEmpty()) {
                seasonElements.amap { seasonEl ->
                    val seasonUrl = fixUrl(seasonEl.attr("href"))
                    val seasonName = seasonEl.select("h3").text().ifEmpty { seasonEl.attr("title") }
                    val seasonNum = seasonName.filter { it.isDigit() }.toIntOrNull() ?: 1

                    val seasonDoc = app.get(seasonUrl).document
                    seasonDoc.select(".allepcont a, .SeriesEpisodesGrid a.SeriesEpisodeCard").forEach { ep ->
                        val epTitle = ep.select(".ep-info h2, .SeriesEpisodeInfo h3").text().ifEmpty { ep.attr("title") }
                        val epHref = fixUrl(ep.attr("href"))
                        val epNum = ep.select(".epnum, .SeriesEpisodeNumber strong").text().filter { it.isDigit() }.toIntOrNull()
                        val epThumb = ep.select("img").attr("data-src")
                            .ifEmpty { ep.select("img").attr("src") }

                        episodesList.add(
                            newEpisode(epHref) {
                                this.name = epTitle
                                episode = epNum
                                season = seasonNum
                                posterUrl = epThumb
                            }
                        )
                    }
                }
            } else {
                doc.select(".allepcont a, .SeriesEpisodesGrid a.SeriesEpisodeCard").forEach { ep ->
                    val epTitle = ep.select(".ep-info h2, .SeriesEpisodeInfo h3").text().ifEmpty { ep.attr("title") }
                    val epHref = fixUrl(ep.attr("href"))
                    val epNum = ep.select(".epnum, .SeriesEpisodeNumber strong").text().filter { it.isDigit() }.toIntOrNull()
                    val epThumb = ep.select("img").attr("data-src").ifEmpty { ep.select("img").attr("src") }

                    episodesList.add(
                        newEpisode(epHref) {
                            this.name = epTitle
                            this.episode = epNum
                            this.season = 1
                            this.posterUrl = epThumb
                        }
                    )
                }
            }
            val sortedEpisodes = episodesList.sortedWith(compareBy({ it.season }, { it.episode }))

            return newTvSeriesLoadResponse(cleanTitle, url, TvType.TvSeries, sortedEpisodes) {
                this.posterUrl = poster
                this.plot = desc
                this.year = year
                this.score = Score.from10(scoreValue)
            }

        } else {
            return newMovieLoadResponse(cleanTitle, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = desc
                this.year = year
                this.score = Score.from10(scoreValue)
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
