package com.moviro

import com.moviro.lib.topcinema.*

import android.util.Log
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.network.CloudflareKiller
import okhttp3.Interceptor
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlin.collections.component1
import kotlin.collections.component2

class TopCinemaProvider : MainAPI() {
    private val playback by lazy { TopCinemaProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://web8.topcinema.cam"
    override var name = "Top Cinema"
    override val hasMainPage = true
    override var lang = "ar"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries
    )

    private val standardHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Mobile Safari/537.36",
        "Accept-Language" to "ar-EG,ar;q=0.9,en-US;q=0.8,en;q=0.7",
        "Referer" to "$mainUrl/"
    )
    private suspend fun httpGet(url: String, referer: String? = null): org.jsoup.nodes.Document { with(playback) {
        return app.get(
            url,
            referer = referer ?: mainUrl,
            headers = standardHeaders,
            interceptor = cfInterceptor
        ).document
    } }

    private suspend fun httpPost(
        url: String,
        data: Map<String, String>,
        referer: String? = null
    ): String { with(playback) {
        return app.post(
            url,
            data = data,
            referer = referer ?: mainUrl,
            headers = postHeaders,
            interceptor = cfInterceptor
        ).text
    } }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse { with(playback) {
        val document = httpGet(mainUrl)
        val homePageList = arrayListOf<HomePageList>()

        val mainSlider = document.select(".Slides--Main .Slides--Item")
        if (mainSlider.isNotEmpty()) {
            val featuredList = mainSlider.mapNotNull { toSearchResponse(it) }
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
            }
        }
        return newHomePageResponse(homePageList)
    } }
    private fun toSearchResponse(element: Element): SearchResponse? { with(playback) {
        val link = element.selectFirst("a") ?: return null
        val href = link.attr("href")
        if (href.isBlank()) return null
        val title = link.attr("title")
        val posterUrl = link.selectFirst("img")?.let {
            it.attr("data-src").ifBlank { it.attr("src") }
        }

        val isMovie = title.contains("فيلم")
        val isSeries = title.contains("مسلسل")

        return when {
            isMovie -> newMovieSearchResponse(title, href, TvType.Movie) {
                this.addPoster(posterUrl, headers = standardHeaders)
            }

            isSeries -> newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.addPoster(posterUrl, headers = standardHeaders)
            }
            else -> {
                if (element.selectFirst(".number, .epnum") != null || href.contains("/series/")) {
                    newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                        this.addPoster(posterUrl, headers = standardHeaders)
                    }
                } else {
                    newMovieSearchResponse(title, href, TvType.Movie) {
                        this.addPoster(posterUrl, headers = standardHeaders)
                    }
                }
            }
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val url = "$mainUrl/search/?query=$query&type=all"
        val document = httpGet(url)
        return document.select(".Posts--List .Small--Box").mapNotNull {
            toSearchResponse(it)
        }
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        val document = httpGet(url)

        val title = document.selectFirst("h1.post-title a")?.text()?.trim()
            ?: document.selectFirst("h1.post-title")?.text()?.trim()!!
        val poster = document.selectFirst(".MainSingle .left .image img")?.attr("src")
        val plot = document.selectFirst(".story p")?.text()
        val tags = document.select(".RightTaxContent li:contains(نوع) a").map { it.text() }
        val year =
            document.selectFirst(".RightTaxContent li:contains(الصدور) a")?.text()?.toIntOrNull()
        val scoreValue = document.selectFirst(".imdbR span")?.text()?.toDoubleOrNull()
        val actors =
            document.select(".RightTaxContent li.actor a").map { Actor(it.text(), it.attr("href")) }

        val isTvSeries = document.selectFirst("section.tabs") != null

        return if (isTvSeries) {
            var episodes = emptyList<Episode>()
            val seasonsElements = document.select("section.allseasonss .Small--Box.Season a")
            if (seasonsElements.isNotEmpty()) {
                episodes = seasonsElements.amap { seasonLink ->
                    val seasonUrl = seasonLink.attr("href")
                    val seasonPoster = seasonLink.selectFirst("img")?.attr("src")
                    val seasonNum =
                        seasonLink.selectFirst(".epnum")?.text()?.replace("الموسم", "")?.trim()
                            ?.toIntOrNull()

                    val seasonDoc = httpGet(seasonUrl)
                    seasonDoc.select(".allepcont .row > a").map { ep ->
                        val epUrl = ep.attr("href")
                        val data = "$epUrl/watch/||$epUrl/download/"
                        val epTitle = ep.selectFirst("h2")?.text()
                        val episodeNumber =
                            ep.selectFirst(".epnum")?.text()?.replace("الحلقة", "")?.trim()
                                ?.toIntOrNull()
                        val episode = newEpisode(
                            data = data
                        ) {
                            name = epTitle
                            season = seasonNum
                            episode = episodeNumber
                            posterUrl = seasonPoster
                        }
                        episode // Return the modified episode object
                    }.reversed()
                }.flatten()
            }
            if (episodes.isEmpty()) {
                val seasonNumFromTitle = title.let {
                    Regex("""الموسم (\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull()
                } ?: 1
                episodes = document.select(".allepcont .row > a").map { ep ->
                    val epUrl = ep.attr("href")
                    val data = "$epUrl/watch/||$epUrl/download/"
                    val epTitle = ep.selectFirst("h2")?.text()
                    val epThumb = ep.selectFirst("img")?.attr("src")
                    val episodeNumber =
                        ep.selectFirst(".epnum")?.text()?.replace("الحلقة", "")?.trim()
                            ?.toIntOrNull()

                    val episode = newEpisode(
                        data = data,
                    ) {
                        name = epTitle
                        season = seasonNumFromTitle
                        episode = episodeNumber
                        posterUrl = epThumb
                    }
                    episode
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
    } }
    private val postHeaders = standardHeaders.plus(
        mapOf(
            "X-Requested-With" to "XMLHttpRequest",
            "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
            "Accept" to "*/*" // <-- مهم لطلبات AJAX
        )
    )

    override suspend fun loadLinks(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)
}
