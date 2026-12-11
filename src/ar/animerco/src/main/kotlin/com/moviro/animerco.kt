package com.moviro
import com.moviro.lib.animerco.animercoPlayback.PlayerAjaxResponse

import com.moviro.lib.animerco.animercoPlayback.Share4maxInertiaResponse

import com.moviro.lib.animerco.animercoPlayback.Share4maxInitialPage

import com.moviro.lib.animerco.animercoPlayback.Share4maxMirror

import com.moviro.lib.animerco.animercoPlayback.Share4maxProps

import com.moviro.lib.animerco.animercoPlayback.Share4maxQuality

import com.moviro.lib.animerco.animercoPlayback.Share4maxStreamsData

import com.moviro.lib.animerco.*

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.mvvm.suspendSafeApiCall
import org.jsoup.nodes.Element
import kotlinx.coroutines.launch
import android.util.Log
import android.util.Base64
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.moviro.animerco
import kotlin.collections.set
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import java.net.URI

class animerco : MainAPI() {
    private val playback by lazy { animercoPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://gat.animerco.org"
    override var name = "Animerco"
    override val hasMainPage = true
    override var lang = "ar"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse { with(playback) {
        val document = app.get(mainUrl, interceptor = interceptor).document
        val homePageList = ArrayList<HomePageList>()

        fun toSearchResponse(element: Element): AnimeSearchResponse? {
            val link = element.selectFirst("a")?.attr("href") ?: return null
            val title = element.selectFirst("div.info a h3")?.text() ?: return null
            val poster = element.selectFirst("a.image")?.attr("data-src")
            val year = element.selectFirst("span.anime-aired")?.text()?.toIntOrNull()

            return newAnimeSearchResponse(title, link) {
                this.posterUrl = poster
                this.year = year
            }
        }

        document.select("div.featured-slider div.anime-card").mapNotNull {
            toSearchResponse(it)
        }.let { if (it.isNotEmpty()) homePageList.add(HomePageList("أنميات مميزة", it)) }

        val latestEpisodes =
            document.select("div.media-section:contains(آخر الحلقات المضافة) div.episode-card")
                .mapNotNull {
                    val animeTitle =
                        it.selectFirst("div.info a h3")?.text() ?: return@mapNotNull null
                    val link = it.selectFirst("a.image")?.attr("href") ?: return@mapNotNull null
                    val poster = it.selectFirst("a.image")?.attr("data-src")
                    val episodeTitle = it.selectFirst("a.episode span")?.text()
                    val finalTitle = "$animeTitle - $episodeTitle"

                    newAnimeSearchResponse(finalTitle, link) {
                        this.posterUrl = poster
                        this.type = TvType.Anime
                    }
                }
        if (latestEpisodes.isNotEmpty()) {
            homePageList.add(
                HomePageList(
                    "آخر الحلقات المضافة",
                    latestEpisodes
                )
            )
        }

        document.select("div.media-section:contains(آخر الأنميات المضافة) div.anime-card")
            .mapNotNull {
                toSearchResponse(it)
            }
            .let { if (it.isNotEmpty()) homePageList.add(HomePageList("آخر الأنميات المضافة", it)) }

        document.select("div.media-section:contains(آخر الأفلام المضافة) div.anime-card")
            .mapNotNull {
                toSearchResponse(it)
            }.let { if (it.isNotEmpty()) homePageList.add(HomePageList("آخر الأفلام المضافة", it)) }

        return newHomePageResponse(homePageList)
    } }

    data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
    data class DownloadMeta(val server: String, val quality: String, val language: String)
    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val results = mutableListOf<SearchResponse>()
        val seenHrefs = mutableSetOf<String>()

        val encoded = try {
            java.net.URLEncoder.encode(query, "UTF-8")
        } catch (e: Exception) {
            query // fallback unlikely
        }
        for (page in 1..3) {
            val url = if (page == 1) "$mainUrl/?s=$encoded" else "$mainUrl/page/$page/?s=$encoded"
            try {
                val resp = app.get(url, interceptor = interceptor)
                val doc = resp.document

                val cards = doc.select("div.search-card")
                if (cards.isEmpty()) {
                    break
                }

                cards.forEach { item ->
                    val linkTag = item.selectFirst("a.image")
                    val infoTag = item.selectFirst("div.info")
                    if (linkTag == null || infoTag == null) return@forEach

                    val href = linkTag.attr("href")
                    if (href.isBlank() || seenHrefs.contains(href)) return@forEach

                    val poster = linkTag.attr("data-src").ifBlank { null }
                    val title = infoTag.selectFirst("h3")?.text()?.trim() ?: return@forEach

                    val sr = newAnimeSearchResponse(title, href) {
                        this.posterUrl = poster
                    }
                    results.add(sr)
                    seenHrefs.add(href)
                }
            } catch (e: Exception) {
                continue
            }
        }

        return results
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        fun normalizeUrl(u: String?): String? {
            if (u.isNullOrBlank()) return null
            return when {
                u.startsWith("//") -> "https:$u"
                u.startsWith("http://") -> u.replaceFirst("http://", "https://")
                u.startsWith("http") -> u
                u.startsWith("/") -> mainUrl.trimEnd('/') + u
                else -> if (u.startsWith("www.")) "https:$u" else mainUrl.trimEnd('/') + "/" + u.trimStart('/')
            }
        }

        suspend fun fetchEpisodesFromDoc(doc: org.jsoup.nodes.Document): List<Episode> {
            val episodes = mutableListOf<Episode>()
            doc.select("ul.episodes-lists#filter li").forEach { el ->
                val link = el.selectFirst("a.title") ?: return@forEach
                val epUrlRaw = link.attr("href") ?: return@forEach
                val epUrl = normalizeUrl(epUrlRaw) ?: return@forEach
                val epTitle = link.selectFirst("h3")?.text()?.trim() ?: link.text().trim()
                val poster = el.selectFirst("a.image")?.attr("data-src")
                val epNumber = el.attr("data-number").toIntOrNull()
                    ?: Regex("""\d+""").find(epTitle)?.value?.toIntOrNull()
                episodes.add(
                    newEpisode(epUrl) {
                        name = epTitle
                        posterUrl = poster
                        episode = epNumber ?: 1
                    }
                )
            }
            return episodes.sortedBy { it.episode ?: Int.MAX_VALUE }
        }

        try {
            val doc = app.get(url, interceptor = interceptor).document

            val title = doc.selectFirst("div.media-title h1")?.text()?.trim().orEmpty()
            val poster = doc.selectFirst("div.anime-card div.image")?.attr("data-src")
            val plot = doc.selectFirst("div.media-story div.content p")?.text()
            val tags = doc.select("div.genres a").map { it.text() }
            val year = doc.select("ul.media-info li:contains(بداية العرض) a").text().toIntOrNull()
            val scoreValue = doc.selectFirst("div.votes span.score")?.text()?.toDoubleOrNull()
            val typeText = doc.select("div.media-info li:contains(النوع) span").text()
            val isMovieByText = typeText.contains("Movie", ignoreCase = true) || typeText.contains("film", ignoreCase = true)
            val isMovieByUrl = url.contains("/movies/", ignoreCase = true) || url.contains("/movie/", ignoreCase = true)
            val isMovie = isMovieByText || isMovieByUrl

            if (isMovie) {
                val singleEpisode = newEpisode(url) {
                    name = title.ifBlank { "Movie" }
                    posterUrl = poster
                    episode = 1
                    season = 1
                }
                return newTvSeriesLoadResponse(title, url, TvType.AnimeMovie, listOf(singleEpisode)) {
                    this.posterUrl = poster
                    this.plot = plot
                    this.tags = tags
                    this.year = year
                    this.score = Score.from10(scoreValue)
                }
            }
            val seasonNodes = doc.select("div.media-seasons ul.episodes-lists li")
            if (seasonNodes.isEmpty()) {
                val candidateSelectors = listOf(
                    "a.btn.seasons",
                    "a.seasons",
                    "a:contains(المواسم)",
                    "div.page-controls a.btn.seasons",
                    "div.page-controls a.seasons",
                    "a[href*='/animes/']",
                    "a[href*='/anime/']",
                    "a[href*='season']",
                    "div.breadcrumb a",
                    "a[title*='المواسم']"
                )

                var parentHref: String? = null
                for (sel in candidateSelectors) {
                    val el = try { doc.selectFirst(sel) } catch (e: Exception) { null }
                    if (el != null) {
                        val h = el.attr("href")
                        if (!h.isNullOrBlank()) {
                            parentHref = h
                            break
                        }
                    }
                }

                val parentUrl = normalizeUrl(parentHref)
                if (!parentUrl.isNullOrBlank() && parentUrl != url) {
                    return load(parentUrl)
                }
                val epTitle = doc.selectFirst("div.media-title h1")?.text()?.trim() ?: title
                val epNumber = doc.selectFirst("meta[itemprop=episodeNumber]")?.attr("content")?.toIntOrNull()
                    ?: doc.selectFirst("span.episode-number")?.text()?.filter { it.isDigit() }?.toIntOrNull()

                val singleEpisode = newEpisode(url) {
                    name = epTitle
                    posterUrl = poster
                    episode = epNumber ?: 1
                    season = 1
                }

                return newTvSeriesLoadResponse(title, url, TvType.Anime, listOf(singleEpisode)) {
                    this.posterUrl = poster
                    this.plot = plot
                    this.tags = tags
                    this.year = year
                    this.score = Score.from10(scoreValue)
                }
            }
            val episodes = mutableListOf<Episode>()
            seasonNodes.forEach { season ->
                val seasonUrlRaw = season.selectFirst("a.title")?.attr("href") ?: return@forEach
                val seasonUrl = normalizeUrl(seasonUrlRaw) ?: return@forEach

                val seasonDoc = try {
                    app.get(seasonUrl, interceptor = interceptor).document
                } catch (e: Exception) {
                    return@forEach
                }

                val seasonName = seasonDoc.selectFirst("div.media-title h1")?.text()?.trim()
                val seasonNum = seasonName?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() }

                val eps = fetchEpisodesFromDoc(seasonDoc)
                eps.forEach { it.season = seasonNum ?: 1 }
                episodes.addAll(eps)
            }

            return newTvSeriesLoadResponse(title, url, TvType.Anime, episodes.sortedBy { it.episode ?: 0 }) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.year = year
                this.score = Score.from10(scoreValue)
            }
        } catch (e: Exception) {
            return null
        }
    } }

    private fun ensureHttpsRaw(u: String?): String? {
        if (u.isNullOrBlank()) return null
        val s = u.trim()
        return when {
            s.startsWith("//") -> "https:$s"
            s.startsWith("http://", ignoreCase = true) -> s.replaceFirst("http://", "https://", ignoreCase = true)
            s.startsWith("https://", ignoreCase = true) -> s
            else -> "https://$s"
        }
    }

    data class MegaboxEntry(
        val type: String = "megabox",
        val server: String,
        val driver: String? = null,
        val url: String,
        val source: String
    )

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)

}
