@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package com.moviro

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import org.jsoup.nodes.Element
import java.net.URLEncoder

import com.moviro.lib.qfilm.QFilmPlayback

class QFilm : MainAPI() {
    override var mainUrl = "https://a.qfilm.tv"

    override var name = "QFilm"

    override val hasMainPage = true

    override var lang = "ar"

    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)

    override val mainPage = mainPageOf(
        "$mainUrl/index.php" to "الصفحة الرئيسية",
        "$mainUrl/category.php?cat=2026-movies" to "أفلام 2026",
        "$mainUrl/category.php?cat=arabic-movies" to "أفلام عربي",
        "$mainUrl/category.php?cat=indian-movies" to "أفلام هندي",
        "$mainUrl/category.php?cat=foreign-movies" to "أفلام أجنبي",
        "$mainUrl/category.php?cat=arabic-series" to "مسلسلات عربي",
        "$mainUrl/category.php?cat=foreign-series" to "مسلسلات أجنبية",
    )

    private fun parseCard(el: Element): SearchResponse? {
        val linkEl = el.selectFirst("a[href*=watch.php]") ?: return null
        val href = linkEl.attr("href").let {
            if (it.startsWith("http")) it else "$mainUrl$it"
        }
        val title = linkEl.attr("title")
            .ifBlank { el.selectFirst("h3.caption")?.text() }
            ?.ifBlank { return null }
            ?: return null
        val poster = el.selectFirst("img[data-echo]")?.attr("data-echo")
            ?: el.selectFirst("img")?.attr("src")
        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = poster
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data == "$mainUrl/index.php") {
            if (page > 1) return newHomePageResponse(request.name, emptyList())
            val doc = app.get(
                "$mainUrl/index.php",
                referer = "$mainUrl/",
                headers = playback.buildHeaders(),
                interceptor = playback.cfInterceptor
            ).document
            val allSections = mutableListOf<HomePageList>()
            for (row in doc.select("div.row:has(div.pm-section-head)")) {
                val catName = row.selectFirst("div.pm-section-head h3 a")?.text()
                    ?: row.selectFirst("div.pm-section-head h3")?.text()
                    ?: continue
                val items = row.select("li:has(div.thumbnail)").mapNotNull { parseCard(it) }
                if (items.isNotEmpty()) allSections.add(HomePageList(catName, items, true))
            }
            if (allSections.isEmpty()) {
                val items = doc.select("li:has(div.thumbnail)").mapNotNull { parseCard(it) }
                allSections.add(HomePageList("جديد الموقع", items))
            }
            return newHomePageResponse(allSections)
        }
        val url = "${request.data}&page=$page"
        val doc = app.get(url, referer = "$mainUrl/", headers = playback.buildHeaders(), interceptor = playback.cfInterceptor).document
        val items = doc.select("li:has(div.thumbnail), div.thumbnail").mapNotNull { parseCard(it) }
        val hasNext = doc.selectFirst("a[rel=next], .pagination li:last-child a") != null
        return newHomePageResponse(request.name, items, hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val url = "$mainUrl/search.php?keywords=${URLEncoder.encode(query, "UTF-8")}"
        val doc = app.get(url, referer = "$mainUrl/", headers = playback.buildHeaders(), interceptor = playback.cfInterceptor).document
        return doc.select("li:has(div.thumbnail), div.thumbnail").mapNotNull { parseCard(it) }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, referer = "$mainUrl/", headers = playback.buildHeaders(), interceptor = playback.cfInterceptor).document
        val title = doc.selectFirst("h1")?.text()?.trim()
            ?: doc.selectFirst("title")?.text()
                ?.replace("- كيو فيلم", "")
                ?.replace("مشاهدة فيلم", "")
                ?.trim()
            ?: "Unknown"
        val poster = doc.selectFirst("meta[itemprop=image]")?.attr("content")
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
        val plot = doc.selectFirst("meta[name=description]")?.attr("content")?.trim()
        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.resolve(data, isCasting, subtitleCallback, callback)

    private val playback by lazy { QFilmPlayback({ mainUrl }, { name }) }

}
