package com.moviro

import com.moviro.lib.elif.*

import android.annotation.SuppressLint
import android.app.Activity
import android.util.Log
import android.webkit.CookieManager
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.nicehttp.NiceResponse
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URL

class ElifNewsProvider : MainAPI() {
    private val playback by lazy { ElifNewsProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://n.elif.news"
    override var name = "Elif"
    override val hasMainPage = true
    override var lang = "ar"
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)

    private val appUserAgent = CloudflareSolver.EXACT_USER_AGENT
    private val solverMutex = Mutex()

    override val mainPage = mainPageOf(
        "$mainUrl/home12" to "الصفحة الرئيسية",
        "$mainUrl/category.php?cat=movies2" to "أفلام",
        "$mainUrl/category.php?cat=turkish-series9-3sk" to "مسلسلات تركية",
        "$mainUrl/category.php?cat=arabic-series12" to "مسلسلات عربية",
        "$mainUrl/category.php?cat=indian-serie" to "مسلسلات هندية",
        "$mainUrl/category.php?cat=anime-series" to "مسلسلات أنمي",
        "$mainUrl/category.php?cat=english-series3" to "مسلسلات أجنبية مترجمة"
    )

    @SuppressLint("DiscouragedPrivateApi", "PrivateApi")
    private fun getCurrentActivity(): Activity? { with(playback) {
        try {
            val activityThreadClass = Class.forName("android.app.ActivityThread")
            val activityThread = activityThreadClass.getMethod("currentActivityThread").invoke(null)
            val activitiesField = activityThreadClass.getDeclaredField("mActivities")
            activitiesField.isAccessible = true
            val activities = activitiesField.get(activityThread) as? Map<*, *> ?: return null
            for (activityRecord in activities.values) {
                val activityRecordClass = activityRecord!!.javaClass
                val pausedField = activityRecordClass.getDeclaredField("paused")
                pausedField.isAccessible = true
                if (!pausedField.getBoolean(activityRecord)) {
                    val activityField = activityRecordClass.getDeclaredField("activity")
                    activityField.isAccessible = true
                    return activityField.get(activityRecord) as Activity
                }
            }
        } catch (e: Exception) {
        }
        return null
    } }

    private fun isCloudflareBlock(code: Int, text: String): Boolean { with(playback) {
        if (code in listOf(403, 404, 409, 503, 429)) return true
        val lowerText = text.lowercase()
        return (lowerText.contains("cloudflare") && lowerText.contains("checking your browser")) ||
                lowerText.contains("just a moment") ||
                lowerText.contains("cf-browser-verification")
    } }

    private val browserHeaders = mapOf(
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8",
        "Accept-Language" to "ar-EG,ar;q=0.9",
        "Sec-Ch-Ua" to "\"Chromium\";v=\"137\", \"Not/A)Brand\";v=\"24\"",
        "Sec-Ch-Ua-Platform" to "\"Android\"",
        "Sec-Fetch-Dest" to "document",
        "Sec-Fetch-Mode" to "navigate",
        "Sec-Fetch-Site" to "none",
        "Upgrade-Insecure-Requests" to "1"
    )

    private fun applyCookiesAndAgent(url: String, originalHeaders: Map<String, String>): Map<String, String> { with(playback) {
        val newHeaders = mutableMapOf<String, String>()
        newHeaders.putAll(browserHeaders)
        newHeaders.putAll(originalHeaders)
        newHeaders["User-Agent"] = appUserAgent
        val isMainDomain = url.contains("elif.news") || url.contains(mainUrl)
        if (isMainDomain) {
            val allCookies = CookieManager.getInstance().getCookie(url)
            if (!allCookies.isNullOrBlank()) {
                newHeaders["Cookie"] = allCookies
            }
        }
        return newHeaders
    } }

    private suspend fun safeGet(url: String, referer: String? = null, headers: Map<String, String> = emptyMap()): NiceResponse { with(playback) {
        var currentHeaders = applyCookiesAndAgent(url, headers)
        var response = app.get(url, referer = referer, headers = currentHeaders, allowRedirects = true)

        if (isCloudflareBlock(response.code, response.text)) {

            solverMutex.withLock {
                currentHeaders = applyCookiesAndAgent(url, headers)
                response = app.get(url, referer = referer, headers = currentHeaders, allowRedirects = true)

                if (isCloudflareBlock(response.code, response.text)) {
                    val activity = getCurrentActivity()
                    if (activity != null) {
                        CloudflareSolver.solve(activity, url)
                        currentHeaders = applyCookiesAndAgent(url, headers)
                        response = app.get(url, referer = referer, headers = currentHeaders, allowRedirects = true)
                    } else {
                    }
                }
            }
        }
        return response
    } }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val document = safeGet(request.data).document
        val homeItems = document.select("ul.pm-ul-browse-videos li, ul#pm-grid li").mapNotNull {
            it.toSearchResult()
        }
        return newHomePageResponse(request.name, homeItems)
    } }

    private fun Element.toSearchResult(): SearchResponse? { with(playback) {
        val titleEl = this@toSearchResult.selectFirst(".caption h3 a") ?: return null
        val title = titleEl.text().trim()
        val href = titleEl.attr("href") ?: return null
        val url = fixUrl(href)
        val thumb = this@toSearchResult.selectFirst(".pm-video-thumb img")?.attr("src") ?: ""
        val isTv = url.contains("series") || title.contains("الحلقة") || title.contains("الموسم")

        return if (isTv) {
            newTvSeriesSearchResponse(title, url, TvType.TvSeries) {
                posterUrl = fixUrl(thumb)
            }
        } else {
            newMovieSearchResponse(title, url, TvType.Movie) {
                posterUrl = fixUrl(thumb)
            }
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val url = "$mainUrl/search.php?keywords=$query"
        val document = safeGet(url).document
        return document.select("ul#pm-grid li").mapNotNull {
            it.toSearchResult()
        }
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        val document = safeGet(url).document
        val title = document.selectFirst("h1[itemprop=name]")?.text()?.trim() ?: return null
        val poster = document.selectFirst("meta[property=\"og:image\"]")?.attr("content") ?: ""
        val description = document.selectFirst("meta[property=\"og:description\"]")?.attr("content")

        val isSeries = document.selectFirst(".serie_eps") != null || document.selectFirst("#Season0") != null

        if (isSeries) {
            val episodes = mutableListOf<Episode>()
            val rawEpisodeElements = document.select("#Season0 a, .tabcontent a")
            val reversedElements = rawEpisodeElements.reversed()

            reversedElements.forEachIndexed { index, element ->
                val epHref = element.attr("href") ?: return@forEachIndexed
                val epTitle = element.attr("title")?.trim() ?: "الحلقة ${index + 1}"

                val episodeObj = newEpisode(fixUrl(epHref)) {
                    this.name = epTitle
                    this.episode = index + 1
                    this.posterUrl = fixUrl(poster)
                }
                episodes.add(episodeObj)
            }

            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = fixUrl(poster)
                this.plot = description
            }
        } else {
            return newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = fixUrl(poster)
                this.plot = description
            }
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCaster: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCaster, subtitleCallback, callback)
}
