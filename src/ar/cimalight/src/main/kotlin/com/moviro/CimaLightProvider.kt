package com.moviro

import com.moviro.lib.arabichosts.*

import com.moviro.lib.cimalight.*

import android.util.Log
import android.webkit.CookieManager
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URL
import java.net.URLDecoder

class CimaLightProvider : MainAPI() {
    private val playback by lazy { CimaLightProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://r.cimalight.co"
    override var name = "CimaLight"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries
    )

    override val mainPage = mainPageOf(
        "$mainUrl/main16" to "الرئيسية",
        "$mainUrl/movies.php" to "أحدث الأفلام",
        "$mainUrl/episodes.php" to "أحدث الحلقات",
        "$mainUrl/all-series.php" to "أحدث المسلسلات"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val document = getDocOrSolve(request.data) ?: return newHomePageResponse(emptyList())
        val homePageList = ArrayList<HomePageList>()
        val addedSectionNames = mutableSetOf<String>()

        if (request.data.contains("main16")) {
            val featured = document.select("ul[id*=pm-carousel_featured] > li, div.sSlide.feat li.block-post")
            if (featured.isNotEmpty()) {
                val items = featured.mapNotNull { it.toSearchResult() }
                if (items.isNotEmpty()) {
                    homePageList.add(HomePageList("أعمال مميزة", items))
                    addedSectionNames.add("أعمال مميزة")
                }
            }
        }

        val sections = document.select("div.pm-section-head, h2.pm-section-title")
        sections.forEach { head ->
            val title = head.selectFirst("h2 a")?.text()?.trim()
                ?: head.selectFirst("h2")?.text()?.trim()
                ?: head.text().trim()

            if (title.isEmpty() || title.contains("جديد الموقع") || title.contains("أحدث الأفلام") || addedSectionNames.contains(title)) {
                return@forEach
            }

            var parent = head.parent()
            var items = parent?.select("ul[class*='pm-ul-'] > li, div.block-series")?.mapNotNull { it.toSearchResult() }

            if (items.isNullOrEmpty() && parent != null) {
                parent = parent.parent()
                items = parent?.select("ul[class*='pm-ul-'] > li, div.block-series")?.mapNotNull { it.toSearchResult() }
            }

            if (!items.isNullOrEmpty()) {
                homePageList.add(HomePageList(title, items))
                addedSectionNames.add(title)
            }
        }

        if (!addedSectionNames.contains("مسلسلات مميزة")) {
            val sidebarSeries = document.select("div.block-series").mapNotNull { it.toSearchResult() }
            if (sidebarSeries.isNotEmpty()) {
                homePageList.add(HomePageList("مسلسلات مميزة", sidebarSeries))
            }
        }

        return newHomePageResponse(homePageList)
    } }

    private fun Element.toSearchResult(): SearchResponse? { with(playback) {
        val linkElement = this@toSearchResult.selectFirst("a:not(.pm-watch-later-add)") ?: return null
        val href = fixUrl(linkElement.attr("href"))

        val title = this@toSearchResult.selectFirst("h3 a")?.text()?.trim()
            ?: this@toSearchResult.selectFirst("div.title")?.text()?.trim()
            ?: linkElement.attr("title").trim()

        if (title.isEmpty() || href.contains("#")) return null

        val posterUrl = this@toSearchResult.selectFirst("img")?.attr("src")
            ?: this@toSearchResult.selectFirst("div[style*=background-image]")?.attr("style")?.substringAfter("url('")?.substringBefore("')")

        val isTvSeries = href.contains("/episode/") || href.contains("/series/") || title.contains("مسلسل") || this@toSearchResult.selectFirst("span.ep, div.ribbon") != null

        return if (isTvSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = fixUrlNull(posterUrl)
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = fixUrlNull(posterUrl)
            }
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val url = "$mainUrl/search.php?keywords=$query"
        val document = getDocOrSolve(url) ?: return emptyList()
        return document.select("ul#pm-grid li").mapNotNull {
            it.toSearchResult()
        }
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        val document = getDocOrSolve(url) ?: return null

        val title = document.selectFirst("h1[itemprop=name]")?.text()?.trim() ?: return null
        val poster = fixUrlNull(document.selectFirst("div.video-bibplayer-poster")?.attr("style")?.substringAfter("url(")?.substringBefore(")"))
        val description = document.selectFirst("div[itemprop=description] p")?.text()?.trim()
        val isTvSeries = document.select("div.SeasonsBox").isNotEmpty() || title.contains("مسلسل")

        if (isTvSeries) {
            val episodes = ArrayList<Episode>()
            val seasonElements = document.select("div.SeasonsEpisodesMain div.tabcontent")

            if (seasonElements.isNotEmpty()) {
                seasonElements.forEach { seasonElement ->
                    val seasonId = seasonElement.attr("id")
                    val seasonName = document.selectFirst("button[onclick*='$seasonId']")?.text()?.trim()
                    val seasonNum = seasonName?.filter { it.isDigit() }?.toIntOrNull() ?: 1

                    seasonElement.select("ul a").forEach { epElement ->
                        val epHref = fixUrl(epElement.attr("href"))
                        val epName = epElement.text().trim()
                        val epNum = epName.filter { it.isDigit() }.toIntOrNull()

                        episodes.add(
                            newEpisode(epHref) {
                                this.name = epName
                                this.season = seasonNum
                                this.episode = epNum
                                this.posterUrl = poster
                            }
                        )
                    }
                }
            } else {
                episodes.add(newEpisode(url) {
                    this.name = "الحلقة المحددة"
                    this.posterUrl = poster
                })
            }

            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes.reversed()) {
                this.posterUrl = poster
                this.plot = description
            }
        } else {
            return newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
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
