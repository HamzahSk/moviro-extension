package com.moviro
import com.moviro.lib.anime4up.Anime4upPlayback.MirrorInfo

import com.moviro.lib.anime4up.Anime4upPlayback.Share4maxInertiaResponse

import com.moviro.lib.anime4up.Anime4upPlayback.Share4maxInitialPage

import com.moviro.lib.anime4up.Anime4upPlayback.Share4maxMirror

import com.moviro.lib.anime4up.Anime4upPlayback.Share4maxProps

import com.moviro.lib.anime4up.Anime4upPlayback.Share4maxQuality

import com.moviro.lib.anime4up.Anime4upPlayback.Share4maxStreamsData

import com.moviro.lib.arabichosts.*

import com.moviro.lib.anime4up.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.nodes.Element
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URI

class Anime4up : MainAPI() {
    private val playback by lazy { Anime4upPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://w1.anime4up.rest"
    override var name = "Anime4Up"
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)
    override var lang = "ar"
    override val hasMainPage = true

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val doc = safeGet(mainUrl).document
        val homePageList = ArrayList<HomePageList>()

        fun getImageUrl(element: Element): String? {
            val img = element.selectFirst("img")
            if (img != null) {
                val src = img.attr("data-image").ifBlank { img.attr("data-src") }.ifBlank { img.attr("src") }
                if (src.isNotBlank()) return src
            }

            val imageContainer = element.selectFirst(".image")
            if (imageContainer != null) {
                val dataSrc = imageContainer.attr("data-src")
                if (dataSrc.isNotBlank()) return dataSrc

                val style = imageContainer.attr("style")
                if (style.contains("url")) {
                    return style.substringAfter("url(").substringBefore(")")
                        .replace("\"", "")
                        .replace("'", "")
                        .replace("&quot;", "")
                }
            }
            return null
        }

        doc.select(".main-widget").forEach { widget ->
            val sectionName = widget.selectFirst(".main-didget-head h3")?.text() ?: "القسم"

            val items = widget.select(".themexblock, .anime-card-container").mapNotNull { element ->
                val title = element.selectFirst("h3")?.text() ?: return@mapNotNull null
                val link = element.selectFirst("a")?.attr("href") ?: return@mapNotNull null

                newAnimeSearchResponse(title, link) {
                    this.posterUrl = getImageUrl(element)
                    this.posterHeaders = buildHeaders()
                }
            }

            if (items.isNotEmpty()) {
                homePageList.add(HomePageList(sectionName, items))
            }
        }

        return newHomePageResponse(homePageList)
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val url = "$mainUrl/?s=$query"
        val doc = safeGet(url).document

        return doc.select("div.anime-grid div.anime-card-themex").mapNotNull { element ->
            val titleElement = element.selectFirst(".anime-card-title h3 a") ?: return@mapNotNull null
            val title = titleElement.text()
            val href = titleElement.attr("href")

            val img = element.selectFirst("img")
            val posterUrl = img?.attr("data-image")?.ifBlank { img.attr("src") }

            val typeText = element.selectFirst(".anime-card-type")?.text() ?: ""
            val type = if (typeText.contains("Movie", true)) TvType.AnimeMovie else TvType.Anime

            newAnimeSearchResponse(title, href, type) {
                this.posterUrl = posterUrl
                this.posterHeaders = buildHeaders()
            }
        }
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        var animeUrl = url
        var animeDoc = safeGet(url).document

        if (url.contains("/episode/")) {
            val parentAnimeLink = animeDoc.selectFirst(".anime-page-link a")?.attr("href")
            if (!parentAnimeLink.isNullOrBlank()) {
                animeUrl = parentAnimeLink
                animeDoc = safeGet(animeUrl).document
            }
        }

        val title = animeDoc.selectFirst("h1.anime-details-title")?.text() ?: "Unknown"
        val poster = animeDoc.selectFirst(".anime-thumbnail img")?.let {
            it.attr("data-image").ifBlank { it.attr("data-src") }.ifBlank { it.attr("src") }
        }
        val plot = animeDoc.selectFirst("p.anime-story")?.text()
        val tags = animeDoc.select("ul.anime-genres li a").map { it.text() }
        val year = animeDoc.select(".anime-info").firstOrNull {
            it.text().contains("بداية العرض")
        }?.text()?.filter { it.isDigit() }?.toIntOrNull()

        val typeText = animeDoc.select(".anime-info").text()
        val type = if (typeText.contains("Movie", true) || typeText.contains("فيلم")) TvType.AnimeMovie else TvType.Anime

        val episodes = mutableListOf<Episode>()

        val firstEpLink = animeDoc.selectFirst(".anime-external-links a.anime-first-ep")?.attr("href")
            ?: animeDoc.selectFirst("#episodesList .themexblock a")?.attr("href")

        if (!firstEpLink.isNullOrBlank()) {
            val epDoc = safeGet(firstEpLink).document
            val sidebarEpisodes = epDoc.select("ul.all-episodes-list li a")

            if (sidebarEpisodes.isNotEmpty()) {
                sidebarEpisodes.forEach { element ->
                    val epUrl = element.attr("href")
                    val epName = element.text().trim()
                    val epNum = epName.replace(Regex("[^0-9]"), "").toIntOrNull()
                    episodes.add(newEpisode(epUrl) {
                        name = epName
                        posterUrl = poster
                        episode = epNum
                    })
                }
            }
        }

        if (episodes.isEmpty()) {
            animeDoc.select("#episodesList .themexblock").forEach { element ->
                val epUrl = element.selectFirst("a")?.attr("href") ?: return@forEach
                val epName = element.selectFirst(".badge.light-soft span")?.text() ?: "Episode"
                val epNum = epName.replace(Regex("[^0-9]"), "").toIntOrNull()
                episodes.add(newEpisode(epUrl) {
                    name = epName
                    posterUrl = poster
                    episode = epNum
                })
            }
        }

        val finalEpisodes = episodes.distinctBy { it.data }.sortedBy { it.episode ?: 0 }

        return newTvSeriesLoadResponse(title, animeUrl, type, finalEpisodes) {
            this.posterUrl = poster
            this.posterHeaders = buildHeaders()
            this.plot = plot
            this.tags = tags
            this.year = year
        }
    } }

    /**
     * دالة مخصصة لاستخراج السيرفرات الداخلية (VnxPlayer / Anime4up-S1 / S4 / m3u8) والترجمة.
     */

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)
}
