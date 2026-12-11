package com.moviro
import com.moviro.lib.qeseh.GessehProviderPlayback.GessehPayload

import com.moviro.lib.qeseh.GessehProviderPlayback.GessehServer

import com.moviro.lib.qeseh.GessehProviderPlayback.QesehDailymotionExtractor

import com.moviro.lib.qeseh.*

import android.util.Base64
import java.net.URLDecoder
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.nodes.Element
import org.jsoup.Jsoup
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.M3u8Helper.Companion.generateM3u8
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URI
import kotlin.collections.component1
import kotlin.collections.component2
import kotlin.collections.forEach
import com.fasterxml.jackson.annotation.JsonProperty // استيراد Jackson لتأمين فك البيانات

class GessehProvider : MainAPI() {
    private val playback by lazy { GessehProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://qeseh.net"
    override var name = "عشق 2"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(
        TvType.TvSeries,
        TvType.Movie,
    )

    override val mainPage = mainPageOf(
        "$mainUrl/all-series/page/" to "جميع المسلسلات",
        "$mainUrl/category/الأفلام-التركية/page/" to "افلام تركية",
        "$mainUrl/page/" to "آخر الحلقات",
    )

    private fun Element.toSearchResponse(): SearchResponse? { with(playback) {
        val linkTag = this@toSearchResponse.selectFirst("a") ?: return null
        val href = linkTag.attr("href")
        val title = linkTag.selectFirst("div.title")?.text()?.trim() ?: return null

        var posterUrl = linkTag.selectFirst("div.imgBg, div.imgSer")?.attr("style")
            ?.substringAfter("url(")?.substringBefore(")")
            ?.replace("\"", "")?.replace("'", "")?.trim()

        if (posterUrl.isNullOrBlank()) {
            val imgTag = linkTag.selectFirst("img")
            posterUrl = imgTag?.attr("data-src")?.takeIf { it.isNotBlank() }
                ?: imgTag?.attr("data-lazy-src")?.takeIf { it.isNotBlank() }
                        ?: imgTag?.attr("src")
        }

        return when {
            href.contains("/movies/") -> {
                newMovieSearchResponse(title, href, TvType.Movie) {
                    this.posterUrl = fixUrlNull(posterUrl)
                }
            }
            else -> {
                newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                    this.posterUrl = fixUrlNull(posterUrl)
                }
            }
        }
    } }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse { with(playback) {
        val document = app.get(request.data + page, headers = defaultHeaders).document

        val home = document.select("article.post, article.postEp").mapNotNull {
            it.toSearchResponse()
        }
        return newHomePageResponse(request.name, home)
    } }
    private suspend fun performSearch(query: String): List<SearchResponse> { with(playback) {
        val document = app.get("$mainUrl/?s=$query", headers = defaultHeaders).document
        return document.select("article.post").mapNotNull {
            it.toSearchResponse()
        }
    } }
    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val initialResults = performSearch(query)
        if (initialResults.isEmpty() && query.trim().equals("over", ignoreCase = true)) {
            return performSearch("مسلسل")
        }
        return initialResults
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        val realUrl = resolveRealUrl(url)

        val document = app.get(realUrl, headers = defaultHeaders).document

        val seriesUrl = document.selectFirst("div.singleSeries div.info h1 a")?.attr("href")
        if (seriesUrl != null) {
            return load(seriesUrl)
        }

        val title = document.selectFirst("div.info h1")?.text()?.trim() ?: ""

        var poster = document.selectFirst("div.cover div.img")?.attr("style")
            ?.substringAfter("url(")?.substringBefore(")")
            ?.replace("\"", "")?.replace("'", "")?.trim()

        if (poster.isNullOrBlank()) {
            val imgTag = document.selectFirst("div.cover img")
            poster = imgTag?.attr("data-src") ?: imgTag?.attr("src")
        }

        val description = document.selectFirst("div.story")?.text()?.trim()

        if (realUrl.contains("/movies/")) {
            return newMovieLoadResponse(title, realUrl, TvType.Movie, realUrl) {
                this.posterUrl = fixUrlNull(poster)
                this.plot = description
            }
        } else {
            val episodes = document.select("article.postEp").mapNotNull {
                val epUrl = it.selectFirst("a")?.attr("href") ?: return@mapNotNull null
                val epTitle = it.selectFirst("div.title")?.text()?.trim()
                val epNum = it.selectFirst("div.episodeNum span:last-child")?.text()?.toIntOrNull()

                var epPoster = it.selectFirst("div.imgSer")?.attr("style")
                    ?.substringAfter("url(")?.substringBefore(")")
                    ?.replace("\"", "")?.replace("'", "")?.trim()

                if (epPoster.isNullOrBlank()) {
                    val imgTag = it.selectFirst("img")
                    epPoster = imgTag?.attr("data-src") ?: imgTag?.attr("src")
                }

                newEpisode(epUrl) {
                    name = epTitle
                    episode = epNum
                    posterUrl = fixUrlNull(epPoster)
                }
            }.reversed()

            return newTvSeriesLoadResponse(title, realUrl, TvType.TvSeries, episodes) {
                this.posterUrl = fixUrlNull(poster)
                this.plot = description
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
