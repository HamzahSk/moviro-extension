package com.moviro

import com.moviro.lib.arabichosts.*

import com.moviro.lib.wecima.*

import android.util.Base64
import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import okhttp3.Interceptor
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URL
import java.net.URLDecoder

class WecimaProvider : MainAPI() {
    private val playback by lazy { WecimaProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://wecima.lifestyle"
    override var name = "We Cima"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    @Volatile
    private var resolvedSearchBase: String? = null

    private suspend fun resolveSearchBase(): String { with(playback) {
        resolvedSearchBase?.let { return it }

        val resp = app.get(
            "$mainUrl/search",
            allowRedirects = true,
            interceptor = cloudflareKiller
        )

        val finalUrl = resp.url.substringBefore("/search")
        resolvedSearchBase = finalUrl

        return finalUrl
    } }

    override val mainPage = mainPageOf(
        "$mainUrl/" to "جديد ماي سيما"
    )

    override var sequentialMainPage = true

    private suspend fun httpPost(url: String, data: Map<String, String>, referer: String? = null): String { with(playback) {
        if (currentCfCookie != null) {
            try {
                return app.post(
                    url,
                    data = data,
                    referer = referer ?: mainUrl,
                    headers = getHeaders(isPost = true),
                    interceptor = getInterceptor()
                ).text
            } catch (e: Exception) {
                currentCfCookie = null
            }
        }

        val response = app.post(
            url,
            data = data,
            referer = referer ?: mainUrl,
            headers = getHeaders(isPost = true),
            interceptor = getInterceptor()
        )
        parseCfClearance(response.headers)
        return response.text
    } }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse { with(playback) {
        val baseUrl = mainUrl.trimEnd('/')
        val requestUrl = if (page > 1) "$baseUrl/page/$page/" else "$baseUrl/"

        val document = try {
            httpGet(requestUrl, referer = "$baseUrl/")
        } catch (e: Exception) {
            return newHomePageResponse(emptyList())
        }

        val homePageList = ArrayList<HomePageList>()
        val mainItems = document.select("div#MainFiltar div.GridItem").mapNotNull {
            it.toSearchResult()
        }
        if (mainItems.isNotEmpty()) {
            homePageList.add(HomePageList("جديد ماي سيما", mainItems))
        }
        if (page == 1) {
            val sliderItems = document.select("wecimabegin div.Slides--Main div.GridItem").mapNotNull {
                it.toSearchResult()
            }
            if (sliderItems.isNotEmpty()) {
                homePageList.add(HomePageList("مختارات ماي سيما", sliderItems))
            }

            val trendingTitle = document.selectFirst("wecimaactivities title--wecimaactivities")
                ?.text()?.trim()?.ifBlank { null } ?: "شائع فى ماي سيما"

            val trendingItems = document.select("wecimaactivities inner--wecimaactivities a").mapNotNull { a ->
                val href = fixUrl(a.attr("href")).takeIf { it.startsWith("http") } ?: return@mapNotNull null
                val pEl = a.selectFirst("p") ?: return@mapNotNull null
val title = pEl.ownText().trim().ifBlank { null }
    ?: pEl.text().replace(Regex("\\(\\s*\\d{4}\\s*\\)"), "").trim().ifBlank { null }
    ?: return@mapNotNull null

val year = pEl.selectFirst("span.year")?.text()?.let {
    Regex("(\\d{4})").find(it)?.groupValues?.get(1)?.toIntOrNull()
}
                val styleAttr = a.attr("style")
                val rawPoster = Regex("url\\(['\"]?(.*?)['\"]?\\)").find(styleAttr)?.groupValues?.get(1)?.trim()
                val posterUrl = rawPoster?.takeIf { it.isNotBlank() }?.let { fixUrl(it) }

                val isSeries = title.contains("مسلسل") ||
                    title.contains("الحلقة") ||
                    title.contains("انمي")

                newMovieSearchResponse(title, href, if (isSeries) TvType.TvSeries else TvType.Movie) {
                    this.posterUrl = posterUrl
                    this.year = year
                    this.posterHeaders = imageHeaders()
                }
            }
            if (trendingItems.isNotEmpty()) {
                homePageList.add(HomePageList(trendingTitle, trendingItems))
            }
        }

        val hasNext = document.selectFirst("div.pagination a.next") != null
        return newHomePageResponse(homePageList, hasNext = hasNext)
    } }

    private fun Element.toSearchResult(): SearchResponse? { with(playback) {
        val anchor = this@toSearchResult.selectFirst("a") ?: return null
        val href = fixUrl(anchor.attr("href"))

        val titleElement = this@toSearchResult.selectFirst("h2, strong")
        val year = titleElement?.selectFirst("span.year")?.text()?.let {
            Regex("(\\d{4})").find(it)?.groupValues?.get(1)?.toIntOrNull()
        }
        val title = anchor.attr("title").ifBlank {
            titleElement?.text()
        }?.trim() ?: return null

        val posterSpan = this@toSearchResult.selectFirst("span.BG--GridItem")
        val styleAttr = posterSpan?.attr("data-lazy-style")?.ifBlank { null }
            ?: posterSpan?.attr("style")?.ifBlank { null }

        val rawPosterUrl = posterSpan?.attr("data-src")?.ifBlank { null }
            ?: styleAttr?.let { style ->
                Regex("url\\(['\"]?(.*?)['\"]?\\)").find(style)?.groupValues?.get(1)
            }?.trim()?.ifBlank { null }

        val posterUrl = rawPosterUrl?.let { fixUrl(it) }

        val isSeries = this@toSearchResult.selectFirst(".Episode--number") != null ||
            title.contains("مسلسل") ||
            title.contains("الحلقة")

        val type = if (isSeries) TvType.TvSeries else TvType.Movie

        return newMovieSearchResponse(title, href, type) {
            this.posterUrl = posterUrl
            this.year = year
            this.posterHeaders = imageHeaders()
        }
    } }

    private fun imageHeaders(): Map<String, String> { with(playback) {
        val headers = mutableMapOf(
            "User-Agent" to userAgent,
            "Referer" to "$mainUrl/"
        )
        currentCfCookie?.let { headers["Cookie"] = it }
        return headers
    } }

    private suspend fun httpGetRaw(url: String): com.lagradost.nicehttp.NiceResponse { with(playback) {
        if (currentCfCookie != null) {
            try {
                val response = app.get(
                    url,
                    referer = mainUrl,
                    headers = getHeaders(isPost = false),
                    interceptor = null
                )

                if (response.code == 200) {
                    return response
                }
            } catch (e: Exception) {
                currentCfCookie = null
            }
        }
        val response = app.get(
            url,
            referer = mainUrl,
            headers = getHeaders(isPost = false),
            interceptor = cloudflareKiller
        )
        parseCfClearance(response.headers)
        return response
    } }

    private suspend fun getFreshDomainAndCookies(): String { with(playback) {
        return try {
            val response = httpGetRaw(mainUrl)
            val finalUrl = response.url.trimEnd('/')

            if (finalUrl.isNotEmpty() && finalUrl != mainUrl && finalUrl.startsWith("http")) {
                return finalUrl
            }

            mainUrl
        } catch (e: Exception) {
            mainUrl
        }
    } }

    private suspend fun performSearch(query: String): List<SearchResponse> { with(playback) {
        val activeUrl = getFreshDomainAndCookies()

        if (mainUrl != activeUrl) {
            mainUrl = activeUrl
        }

        val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8")
        val url = "$activeUrl/filtering/?keywords=$encodedQuery&Rated=&genre=&release-years=&category=&quality=&country=&language="

        return try {
            val document = httpGet(url, referer = activeUrl)
            document.select("div#MainFiltar div.GridItem").mapNotNull {
                it.toSearchResult()
            }
        } catch (e: Exception) {
            emptyList()
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val initialResults = performSearch(query)
        if (initialResults.isEmpty() && query.trim() == "مسلسل") {
            return performSearch("game of")
        }
        return initialResults
    } }

    private fun parseSeasonNumber(text: String): Int? { with(playback) {
        Regex("(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }

        val normalized = text
            .replace(Regex("[\u064B-\u065F\u0670\u0640]"), "") // إزالة التشكيل والتطويل
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ٱ', 'ا')
            .replace('ى', 'ي')
            .replace('ؤ', 'و')
            .replace('ئ', 'ي')
            .replace(Regex("\\s+"), " ")
            .trim()

        val ordinals = listOf(
            "الحادي والثلاثون" to 31, "الحادي والثلاثين" to 31, "الواحد والثلاثون" to 31, "الواحد والثلاثين" to 31,
            "الثاني والثلاثون" to 32, "الثاني والثلاثين" to 32,
            "الثالث والثلاثون" to 33, "الثالث والثلاثين" to 33,
            "الرابع والثلاثون" to 34, "الرابع والثلاثين" to 34,
            "الخامس والثلاثون" to 35, "الخامس والثلاثين" to 35,
            "الثلاثون" to 30, "الثلاثين" to 30,
            "الحادي والعشرون" to 21, "الحادي والعشرين" to 21, "الواحد والعشرون" to 21, "الواحد والعشرين" to 21,
            "الثاني والعشرون" to 22, "الثاني والعشرين" to 22,
            "الثالث والعشرون" to 23, "الثالث والعشرين" to 23,
            "الرابع والعشرون" to 24, "الرابع والعشرين" to 24,
            "الخامس والعشرون" to 25, "الخامس والعشرين" to 25,
            "السادس والعشرون" to 26, "السادس والعشرين" to 26,
            "السابع والعشرون" to 27, "السابع والعشرين" to 27,
            "الثامن والعشرون" to 28, "الثامن والعشرين" to 28,
            "التاسع والعشرون" to 29, "التاسع والعشرين" to 29,
            "العشرون" to 20, "العشرين" to 20,
            "الحادي عشر" to 11, "الواحد عشر" to 11,
            "الثاني عشر" to 12,
            "الثالث عشر" to 13,
            "الرابع عشر" to 14,
            "الخامس عشر" to 15,
            "السادس عشر" to 16,
            "السابع عشر" to 17,
            "الثامن عشر" to 18,
            "التاسع عشر" to 19,
            "العاشر" to 10,
            "الاول" to 1,
            "الثاني" to 2,
            "الثالث" to 3,
            "الرابع" to 4,
            "الخامس" to 5,
            "السادس" to 6,
            "السابع" to 7,
            "الثامن" to 8,
            "التاسع" to 9
        )

        return ordinals.firstOrNull { normalized.contains(it.first) }?.second
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        val document = httpGet(url)

        val isSeries = url.contains("/series/") ||
    document.selectFirst("div.Seasons--Episodes, div.SeasonsList, div.EpisodesList a, singlesection.Series--Section a") != null

        if (isSeries) {
            val seriesUrl = document.selectFirst("singlesection.Series--Section > a")?.attr("href")
                ?.let { fixUrl(it) }
                ?: url

            val title = document.selectFirst("singlesection.Series--Section h2")?.text()
                ?.replace("حلقات ", "")
                ?.trim()
                ?: document.selectFirst("div.Title--Content--Single-begin h1")?.text()?.trim()
                ?: "TV Series Title"

            val posterUrl = document.selectFirst("wecima.separated--top")?.attr("style")?.let {
                Regex("--img:url\\((.*?)\\)").find(it)?.groupValues?.get(1)
            }?.ifBlank { null }
                ?: document.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }

            val plot = document.selectFirst("div.StoryMovieContent")?.text()?.trim()

            val year = document.selectFirst("div.Title--Content--Single-begin a[href*='/release-year/']")?.text()
                ?.trim()?.toIntOrNull()
                ?: document.select("ul.Terms--Content--Single-begin li")
                    .find { it.selectFirst("span")?.text()?.contains("السنة") == true }
                    ?.selectFirst("p")?.text()?.trim()?.toIntOrNull()

            val htmlText = document.html()
            val ajaxBase = Regex("""var\s+AjaxtURL\s*=\s*"([^"]+)"""")
                .find(htmlText)?.groupValues?.get(1)
                ?: "$mainUrl/wp-content/themes/mycima/Ajaxt/"

            val postId = Regex("""Single/Episodes\.php.*?post_id:\s*['"](\d+)['"]""", RegexOption.DOT_MATCHES_ALL)
                .find(htmlText)?.groupValues?.get(1)
                ?: document.selectFirst("link[rel=shortlink]")?.attr("href")
                    ?.let { Regex("p=(\\d+)").find(it)?.groupValues?.get(1) }
                ?: ""

            val seasonElements = document.select("div.SeasonsList ul li a")

            fun parseEpisodesFromDoc(
                doc: Document,
                seasonTitle: String,
                seasonNum: Int
            ): List<Episode> {
                return doc.select("a").mapNotNull { epEl ->
                    val epHref = epEl.attr("href").ifBlank { return@mapNotNull null }
                    val epRawName = epEl.selectFirst("episodetitle")?.text()?.trim()
                        ?: epEl.text().trim()
                    val epNum = Regex("(\\d+)").find(epRawName)?.groupValues?.get(1)?.toIntOrNull()

                    val formattedName = if (epNum != null) {
                        "$seasonTitle الحلقة $epNum"
                    } else {
                        "$seasonTitle $epRawName".trim()
                    }

                    newEpisode(fixUrl(epHref)) {
                        this.name = formattedName
                        this.season = seasonNum
                        this.episode = epNum
                        this.posterUrl = posterUrl
                    }
                }
            }

            val episodes: List<Episode> = if (seasonElements.isNotEmpty()) {
                val parsedSeasonNums = seasonElements.map { parseSeasonNumber(it.text()) }
                val usedNumbers = parsedSeasonNums.filterNotNull().toMutableSet()
                var nextMissing = 1
                val resolvedSeasonNums = parsedSeasonNums.map { knownNum ->
                    if (knownNum != null) {
                        knownNum
                    } else {
                        while (usedNumbers.contains(nextMissing)) {
                            nextMissing++
                        }
                        val assigned = nextMissing
                        usedNumbers.add(assigned)
                        nextMissing++
                        assigned
                    }
                }

                seasonElements.mapIndexed { idx, el -> idx to el }.amap { (idx, seasonEl) ->
                    val seasonNum = resolvedSeasonNums[idx]
                    val seasonTitle = seasonEl.text()
                        .replace(Regex("\\s*(مترجم|مدبلج).*"), "")
                        .trim()
                        .ifBlank { "الموسم $seasonNum" }
                    val dataSeason = seasonEl.attr("data-season")

                    try {
                        val seasonHtml = httpPost(
                            "${ajaxBase.trimEnd('/')}/Single/Episodes.php",
                            data = mapOf("season" to dataSeason, "post_id" to postId),
                            referer = url
                        )
                        parseEpisodesFromDoc(Jsoup.parse(seasonHtml), seasonTitle, seasonNum)
                    } catch (e: Exception) {
                        if (seasonEl.parent()?.hasClass("active") == true) {
                            document.selectFirst("div.EpisodesList")?.let { listEl ->
                                parseEpisodesFromDoc(Jsoup.parse(listEl.html()), seasonTitle, seasonNum)
                            } ?: emptyList()
                        } else {
                            emptyList()
                        }
                    }
                }.flatten()
            } else {
                document.selectFirst("div.EpisodesList")?.let { listEl ->
                    parseEpisodesFromDoc(Jsoup.parse(listEl.html()), "الموسم الأول", 1)
                } ?: emptyList()
            }

            val sortedEpisodes = episodes
                .distinctBy { it.data }
                .sortedWith(compareBy({ it.season }, { it.episode }))

            return newTvSeriesLoadResponse(title, seriesUrl, TvType.TvSeries, sortedEpisodes) {
                this.posterUrl = posterUrl
                this.posterHeaders = imageHeaders()
                this.plot = plot
                this.year = year
            }
        } else {
            val title = document.selectFirst("div.Title--Content--Single-begin h1")?.text()?.trim() ?: "Movie Title"
            val posterUrl = document.select("meta[property=og:image]").attr("content").ifBlank {
                document.selectFirst("wecima.separated--top")?.let { element ->
                    val style = element.attr("data-lazy-style").ifBlank { element.attr("style") }
                    Regex("url\\((.*?)\\)").find(style)?.groupValues?.get(1)
                }
            }
            val plot = document.selectFirst("div.StoryMovieContent")?.text()?.trim()
            val year = document.selectFirst("div.Title--Content--Single-begin a[href*='/release-year/']")?.text()
                ?.trim()?.toIntOrNull()
                ?: document.select("ul.Terms--Content--Single-begin li")
                    .find { it.selectFirst("span")?.text()?.contains("السنة") == true }
                    ?.selectFirst("p")?.text()?.trim()?.toIntOrNull()

            return newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = posterUrl
                this.posterHeaders = imageHeaders()
                this.plot = plot
                this.year = year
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
