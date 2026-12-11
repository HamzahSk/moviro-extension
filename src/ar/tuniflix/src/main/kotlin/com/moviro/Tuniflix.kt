package com.moviro

import com.moviro.lib.tuniflix.*
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import com.fasterxml.jackson.annotation.JsonProperty
import kotlinx.coroutines.delay
import java.net.URI

class Tuniflix : MainAPI() {
    private val playback by lazy { TuniflixPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://tuniflix.site"
    override var name = "Tuni flix"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    override val mainPage = mainPageOf(
        "$mainUrl/movies/page/" to "أفلام",
        "$mainUrl/series/page/" to "مسلسلات",
        "$mainUrl/tg/tunisian-movies/page/" to "أفلام تونسية",
        "$mainUrl/tg/arabic-movies/page/" to "أفلام عربية",
        "$mainUrl/tg/turkish-series/page/" to "مسلسلات تركية"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val url = request.data + page
        val document = app.get(url).document
        val home = document.select("article.TPost.B").mapNotNull {
            it.toSearchResponse()
        }
        return newHomePageResponse(request.name, home)
    } }

    private fun Element.toSearchResponse(): SearchResponse? { with(playback) {
        val link = this@toSearchResponse.selectFirst("a") ?: return null
        val href = link.attr("href")
        val title = this@toSearchResponse.selectFirst(".Title")?.text() ?: return null

        var posterUrl = this@toSearchResponse.selectFirst(".Image img")?.let { img ->
            img.attr("data-src") ?: img.attr("src")
        }
        if (posterUrl?.startsWith("//") == true) {
            posterUrl = "https:$posterUrl"
        }

        return if (href.contains("/serie/") || this@toSearchResponse.select(".TpTv").text().contains("Serie", true)) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
            }
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val url = "$mainUrl/?s=$query"
        val document = app.get(url).document
        return document.select("article.TPost.B").mapNotNull {
            it.toSearchResponse()
        }
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        val document = app.get(url).document

        val title = document.selectFirst("h1.Title")?.text()?.trim() ?: "Unknown"
        val desc = document.selectFirst(".Description p")?.text()?.trim()

        var poster = document.selectFirst(".Image img.TPostBg")?.attr("src")
            ?: document.selectFirst(".Image img")?.attr("src")
        if (poster?.startsWith("//") == true) poster = "https:$poster"

        val year = document.selectFirst(".Date")?.text()?.toIntOrNull()
        val tags = document.select(".Tags a").map { it.text() }

        val isSeries = url.contains("/serie/") || document.select(".SeasonBx").isNotEmpty()

        if (isSeries) {
            val episodes = mutableListOf<Episode>()
            val seasonLinks = document.select(".SeasonBx .Title a").map { it.attr("href") }

            seasonLinks.amap { seasonUrl ->
                try {
                    val seasonDoc = app.get(seasonUrl).document
                    val seasonTitle = seasonDoc.selectFirst("h1.Title")?.text() ?: ""
                    val seasonNum = Regex("Season\\s*(\\d+)").find(seasonTitle)?.groupValues?.get(1)?.toIntOrNull() ?: 1

                    seasonDoc.select(".TPTblCn table tr").forEach { tr ->
                        val epLink = tr.selectFirst("a")?.attr("href") ?: return@forEach
                        val epName = tr.selectFirst(".MvTbTtl a")?.text() ?: "Episode"
                        val epNum = tr.selectFirst(".Num")?.text()?.toIntOrNull()

                        episodes.add(newEpisode(epLink) {
                            this.name = epName
                            this.season = seasonNum
                            this.episode = epNum
                            this.posterUrl = poster
                        })
                    }
                } catch (e: Exception) {
                }
            }
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.year = year
                this.plot = desc
                this.tags = tags
            }
        } else {
            return newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.year = year
                this.plot = desc
                this.tags = tags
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
