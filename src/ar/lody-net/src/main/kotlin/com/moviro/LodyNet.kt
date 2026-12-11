package com.moviro
import com.moviro.lib.lodynet.LodyNetPlayback.ServerJson

import com.moviro.lib.lodynet.*

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.delay

class LodyNet : MainAPI() {
    private val playback by lazy { LodyNetPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://lodynet.watch"
    override var name = "LodyNet"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama
    )

    private val searchApi = "$mainUrl/wp-content/themes/Lodynet2020/Api/RequestSearch.php"

    private fun Element.getPosterUrl(): String? { with(playback) {
        val dataSrc = this@getPosterUrl.attr("data-src")
        if (!dataSrc.isNullOrBlank()) return dataSrc

        val style = this@getPosterUrl.attr("style") ?: ""
        return Regex("""url\s*\(\s*['"]?([^'")]*)['"]?\s*\)""").find(style)?.groupValues?.get(1)
    } }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val doc = app.get(mainUrl).document
        val homePageList = ArrayList<HomePageList>()

        doc.select(".IndexNewlyField").forEach { container ->
            val title = container.select(".IndexFieldTitle a").text().trim()
            val movies = container.select(".ItemNewlyField").mapNotNull { item ->
                val aTag = item.selectFirst("a") ?: return@mapNotNull null
                val name = item.select(".NewlyTitle").text().trim()
                val link = fixUrl(aTag.attr("href"))
                val poster = item.selectFirst(".NewlyCover")?.getPosterUrl()

                newMovieSearchResponse(name, link, TvType.Movie) {
                    this.posterUrl = poster
                }
            }
            if (movies.isNotEmpty()) {
                homePageList.add(HomePageList(title, movies))
            }
        }

        val pinnedMovies = doc.select("#IndexPinned .ItemPinnedField").mapNotNull { item ->
            val aTag = item.selectFirst("a") ?: return@mapNotNull null
            val name = item.select(".NewlyTitle").text().trim()
            val link = fixUrl(aTag.attr("href"))
            val poster = item.selectFirst(".NewlyCover")?.getPosterUrl()

            newMovieSearchResponse(name, link, TvType.Movie) {
                this.posterUrl = poster
            }
        }

        if (pinnedMovies.isNotEmpty()) {
            homePageList.add(0, HomePageList("مثبتات", pinnedMovies))
        }

        return newHomePageResponse(homePageList)
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val url = "$searchApi?value=$encodedQuery"
        val response = app.get(url).text

        return try {
            val jsonList = tryParseJson<List<Any>>(response)
            if (jsonList == null || jsonList.size < 2) return emptyList()

            val rawResults = jsonList[1]
            val mapper = com.fasterxml.jackson.databind.ObjectMapper()
            val jsonString = mapper.writeValueAsString(rawResults)
            val results = parseJson<List<SearchResultJson>>(jsonString)

            results.amap { item ->
                val fullLink = fixUrl(item.url)
                val doc = app.get(fullLink).document

                val realPoster = doc.selectFirst("#CoverSingle")?.getPosterUrl()
                    ?: doc.selectFirst(".ItemNewly .NewlyCover")?.getPosterUrl()
                    ?: item.cover
                    ?: ""

                newMovieSearchResponse(item.title ?: "", fullLink, TvType.TvSeries) {
                    this.posterUrl = realPoster
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        var doc = app.get(url).document

        val isCategoryPage = doc.select("#ListEpisodes").isEmpty() && doc.select("#AreaNewly .ItemNewly a").isNotEmpty()

        if (isCategoryPage) {
            val firstEpLink = doc.select("#AreaNewly .ItemNewly a").firstOrNull()?.attr("href")
            if (firstEpLink != null) {
                val newDoc = app.get(fixUrl(firstEpLink)).document
                if (newDoc.select("#ListEpisodes").isNotEmpty() || newDoc.select("#AreaWetch").isNotEmpty()) {
                    doc = newDoc
                }
            }
        }

        var title = doc.select("h1#PrimaryTitle").text().trim()
        val episodeTitleRegex = Regex("""\s*[-]*\s*(\d+|\d+\s*|)\s*(الحلقة|حلقة)\s*\d+.*""")
        title = title.replace(episodeTitleRegex, "").trim()

        val description = doc.select("#ContentDetails p").text().trim()

        val poster = doc.selectFirst("#CoverSingle")?.getPosterUrl()
            ?: doc.selectFirst(".ItemNewly .NewlyCover")?.getPosterUrl()
            ?: ""

        val ribbonTags = doc.select(".NewlyRibbon").map { it.text().trim() }
        val categoryTags = doc.select("#ListCategories li a").map { it.text().trim() }
        val tags = (categoryTags + ribbonTags).distinct()

        val year = doc.select("#DateDetails").attr("content").take(4).toIntOrNull()
        val episodes = ArrayList<Episode>()
        val sliderElements = doc.select("#ListEpisodes .ItemEpisode, #ListEpisodes .CurrentEpisode")

        if (sliderElements.isNotEmpty()) {
            sliderElements.forEach { element ->
                val epLink = fixUrl(element.attr("href"))
                val epName = element.text().trim()

                val epNum = element.attr("id").replace("Ep", "").toIntOrNull()
                    ?: Regex("(\\d+)").find(epName)?.groupValues?.get(1)?.toIntOrNull()

                episodes.add(newEpisode(epLink) {
                    this.name = epName
                    this.episode = epNum
                    this.posterUrl = poster
                })
            }

            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = description
                this.year = year
                this.tags = tags
                this.recommendations = doc.select("#RelatedNewly .ItemNewly").mapNotNull {
                    val recName = it.select(".NewlyTitle").text()
                    val recLink = fixUrl(it.select("a").attr("href"))
                    val recPoster = it.selectFirst(".NewlyCover")?.getPosterUrl()
                    newTvSeriesSearchResponse(recName, recLink, TvType.TvSeries) { this.posterUrl = recPoster }
                }
            }
        } else {
            return newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = description
                this.year = year
                this.tags = tags
                this.recommendations = doc.select("#RelatedNewly .ItemNewly").mapNotNull {
                    val recName = it.select(".NewlyTitle").text()
                    val recLink = fixUrl(it.select("a").attr("href"))
                    val recPoster = it.selectFirst(".NewlyCover")?.getPosterUrl()
                    newMovieSearchResponse(recName, recLink, TvType.Movie) { this.posterUrl = recPoster }
                }
            }
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)

    data class InertiaResponse(
        @JsonProperty("props") val props: InertiaProps
    )
    data class InertiaProps(
        @JsonProperty("streams") val streams: StreamsData?
    )
    data class StreamsData(
        @JsonProperty("data") val data: List<StreamItem>?
    )
    data class StreamItem(
        @JsonProperty("resolution") val resolution: String?,
        @JsonProperty("label") val label: String?,
        @JsonProperty("mirrors") val mirrors: List<MirrorItem>?
    )
    data class MirrorItem(
        @JsonProperty("link") val link: String?,
        @JsonProperty("symbol") val symbol: String?,
        @JsonProperty("driver") val driver: String?
    )

    data class SearchResultJson(
        @JsonProperty("Title") val title: String?,
        @JsonProperty("Url") val url: String,
        @JsonProperty("Category") val category: String?,
        @JsonProperty("Cover") val cover: String?
    )

}
