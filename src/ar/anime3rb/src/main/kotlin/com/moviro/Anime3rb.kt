package com.moviro

import com.moviro.lib.anime3rb.Anime3rbPlayback.Companion.savedCookies
import com.moviro.lib.anime3rb.Anime3rbPlayback.Companion.USER_AGENT
import com.moviro.lib.anime3rb.Anime3rbPlayback.Companion.NON_DIGITS
import com.moviro.lib.anime3rb.Anime3rbPlayback.Companion.TITLE_EP_REGEX

import com.moviro.lib.anime3rb.*

import android.content.Context
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

class Anime3rb(val context: Context) : MainAPI() {
    private val playback by lazy { Anime3rbPlayback({ mainUrl }, { name }, context, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://anime3rb.com"
    override var name = "Anime3rb"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    override val mainPage = mainPageOf(
        "$mainUrl/" to "الرئيسية"
    )

    private fun toAbsoluteUrl(url: String): String { with(playback) {
        return when {
            url.startsWith("http") -> url
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> "$mainUrl$url"
            else -> "$mainUrl/$url"
        }
    } }

    private fun cleanTitleText(text: String): String { with(playback) {
        return text.replace("\\n", " ")
            .replace("\n", " ")
            .replace(Regex("بترجمة.*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    } }
    private suspend fun getDocumentSmart(url: String): Document? { with(playback) {
        return try {
            val response = app.get(url, headers = mapOf("User-Agent" to USER_AGENT))
            if (response.code in 200..399) {
                val setCookie = response.headers["set-cookie"]
                if (!setCookie.isNullOrBlank()) savedCookies = setCookie
                response.document
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
    } }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? { with(playback) {
        val doc = getDocumentSmart(request.data) ?: return null
        val homeSets = mutableListOf<HomePageList>()

        val pinnedHeader = doc.selectFirst("h2:contains(الأنميات المثبتة)")
        val pinnedList = pinnedHeader?.parent()?.parent()?.parent()?.select(".glide__slide:not(.glide__slide--clone) a.video-card")?.mapNotNull {
            toSearchResult(it)
        }
        if (!pinnedList.isNullOrEmpty()) {
            homeSets.add(HomePageList("الأنميات المثبتة", pinnedList))
        }

        val latestList = doc.select("#videos a.video-card").mapNotNull {
            toSearchResult(it)
        }
        if (latestList.isNotEmpty()) {
            homeSets.add(HomePageList("أحدث الحلقات", latestList))
        }

        val addedHeader = doc.selectFirst("h3:contains(آخر الأنميات المضافة)")
        val addedList = addedHeader?.parent()?.parent()?.parent()?.select(".glide__slide:not(.glide__slide--clone) a.video-card")?.mapNotNull {
            toSearchResult(it)
        }
        if (!addedList.isNullOrEmpty()) {
            homeSets.add(HomePageList("آخر الأنميات المضافة", addedList))
        }

        return newHomePageResponse(homeSets, false)
    } }

    private fun toSearchResult(element: Element): SearchResponse? { with(playback) {
        try {
            val rawTitle = element.select("h3.title-name").text()
            val title = cleanTitleText(rawTitle)
            val href = toAbsoluteUrl(element.attr("href"))
            val posterUrl = element.select("img").attr("src")
            val episodeText = cleanTitleText(element.select("p.number").text())
            val episodeNum = episodeText.filter { it.isDigit() }.toIntOrNull()

            return newAnimeSearchResponse(title, href, TvType.Anime) {
                this.posterUrl = posterUrl
                addDubStatus(false, episodeNum)
            }
        } catch (e: Exception) {
            return null
        }
    } }
    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
    val mainDoc = getDocumentSmart(mainUrl) ?: return emptyList()

    val scriptTag = mainDoc.selectFirst("script[data-csrf]") ?: return emptyList()
    val csrfToken = scriptTag.attr("data-csrf")
    val updateUriAttr = scriptTag.attr("data-update-uri")
    val updateUrl = if (updateUriAttr.isNotBlank()) {
        toAbsoluteUrl(updateUriAttr)
    } else {
        "$mainUrl/livewire/update" // fallback احتياطي
    }

    val form = mainDoc.selectFirst("form[wire:id]")
    val snapshotRaw = form?.attr("wire:snapshot") ?: return emptyList()
    val snapshotStr = org.jsoup.parser.Parser.unescapeEntities(snapshotRaw, true)

    val headers = mutableMapOf(
        "User-Agent" to USER_AGENT,
        "Accept" to "*/*",
        "X-Livewire" to "1",
        "Sec-Fetch-Site" to "same-origin",
        "Content-Type" to "application/json",
        "Origin" to mainUrl,
        "Referer" to "$mainUrl/"
    )
    if (savedCookies.isNotBlank()) {
        headers["Cookie"] = savedCookies
    }

    val payload = mapOf(
        "_token" to csrfToken,
        "components" to listOf(
            mapOf(
                "snapshot" to snapshotStr,
                "updates" to mapOf("query" to query),
                "calls" to emptyList<Any>()
            )
        )
    )

    val postRes = app.post(updateUrl, headers = headers, json = payload)
    if (postRes.code != 200) return emptyList()

    val responseJson = AppUtils.parseJson<Map<String, Any>>(postRes.text)
    val components = responseJson["components"] as? List<Map<String, Any>> ?: return emptyList()
    val effects = components.firstOrNull()?.get("effects") as? Map<String, Any> ?: return emptyList()
    val htmlContent = effects["html"] as? String ?: return emptyList()

    val soupResults = Jsoup.parse(htmlContent)

    return soupResults.select("a.simple-title-card").mapNotNull { item ->
        val rawTitle = item.selectFirst("h4")?.text()?.trim() ?: return@mapNotNull null
        val title = cleanTitleText(rawTitle)
        val link = item.attr("href")
        val absoluteLink = toAbsoluteUrl(link)
        val img = item.selectFirst("img")
        val image = img?.attr("src")
        val ratingTag = item.selectFirst(".badge")
        val rating = ratingTag?.text()?.trim() ?: "N/A"

        val type = if (rating.contains("Movie") || rating.contains("Film") || title.contains("فيلم")) {
            TvType.AnimeMovie
        } else {
            TvType.Anime
        }

        newAnimeSearchResponse(title, absoluteLink, type) {
            this.posterUrl = image
        }
    }
    } }
    override suspend fun load(url: String): LoadResponse? { with(playback) {
        val doc = getDocumentSmart(url) ?: return null

        val title = TITLE_EP_REGEX.replace(doc.selectFirst("h1")?.text() ?: "", "").trim()
        val poster = doc.selectFirst("img[alt*='بوستر']")?.attr("src") ?: ""
        val desc = doc.selectFirst("p.synopsis")?.text() ?: doc.selectFirst("meta[name='description']")?.attr("content") ?: ""

        val episodes = doc.select(".video-list a").reversed().mapNotNull { element ->
            val href = toAbsoluteUrl(element.attr("href"))
            val videoData = element.selectFirst(".video-data")
            val epText = videoData?.child(0)?.text() ?: ""
            val epName = videoData?.child(1)?.text() ?: ""
            val epNum = epText.replace(NON_DIGITS, "").toIntOrNull()
            val imgAttr = element.selectFirst("img")?.attr("src") ?: ""

            newEpisode(href) {
                this.name = epName.ifBlank { epText }
                this.episode = epNum
                this.posterUrl = imgAttr
            }
        }

        return newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
            this.posterUrl = poster
            this.plot = desc
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)
}
