package com.moviro

import com.moviro.lib.aniwaves.*

import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URLEncoder

class AniWaves : MainAPI() {
    private val playback = AniWavesPlayback()
    override var mainUrl = "https://aniwaves.ru"
    override var name = "AniWaves"
    override var lang = "en"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA
    )

    override val mainPage = mainPageOf(
        "updated" to "Recently Updated",
        "trending" to "Trending",
        "filter?lang=sub" to "Latest Sub",
        "filter?lang=dub" to "Latest Dub",
        "newest" to "New Release",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        mainUrl = FirebaseDomainHelper.getDomain("aniwaves") ?: mainUrl
        val path = request.data
        val url = if (path.startsWith("filter")) {
            "$mainUrl/$path&page=$page"
        } else {
            "$mainUrl/$path/page/$page"
        }

        val doc = app.get(url).document
        val home = doc.select(".ani.items .item").mapNotNull { it.toSearchResponse() }

        val hasNext = doc.select("ul.pagination a.page-link").mapNotNull { link ->
            pagePattern.find(link.attr("href"))?.groupValues?.get(1)?.toIntOrNull()
        }.any { it > page }

        return newHomePageResponse(request.name, home, hasNext = hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        mainUrl = FirebaseDomainHelper.getDomain("aniwaves") ?: mainUrl
        val url = "$mainUrl/filter?keyword=${URLEncoder.encode(query, "UTF-8")}"
        val doc = app.get(url).document
        return doc.select(".ani.items .item").mapNotNull { it.toSearchResponse() }
    }

    private fun Element.toSearchResponse(): SearchResponse? {
        val aTag = selectFirst(".poster a") ?: return null
        val title = selectFirst(".info .name")?.text()
            ?: selectFirst(".poster img")?.attr("alt")?.removeSuffix(" Japanese english subbed")
            ?: return null
        val typeStr = selectFirst(".meta .right")?.text()?.trim() ?: ""
        val tvType = when (typeStr.lowercase()) {
            "movie" -> TvType.AnimeMovie
            "ova", "ona", "special" -> TvType.OVA
            else -> TvType.Anime
        }
        val subEps = selectFirst(".ep-status.sub span")?.text()?.trim()?.toIntOrNull()
        val dubEps = selectFirst(".ep-status.dub span")?.text()?.trim()?.toIntOrNull()

        return newAnimeSearchResponse(title, fixUrl(aTag.attr("href")), tvType) {
            posterUrl = selectFirst(".poster img")?.attr("src") ?: ""
            addDubStatus(
                dubExist = dubEps != null && dubEps > 0,
                subExist = subEps != null && subEps > 0,
                dubEpisodes = dubEps,
                subEpisodes = subEps
            )
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        mainUrl = FirebaseDomainHelper.getDomain("aniwaves") ?: mainUrl
        val doc = app.get(url).document

        val title = doc.selectFirst("h1.title")?.text() ?: return null
        val jpTitle = doc.selectFirst("h1.title")?.attr("data-jp")
        val posterUrl = doc.selectFirst(".poster img")?.attr("src")
        val backgroundUrl = doc.selectFirst(".hotest .image div")?.let {
            Regex("""url\('([^']+)'\)""").find(it.attr("style"))?.groupValues?.get(1)
        }
        val plot = doc.selectFirst(".synopsis .shorting")?.text()
            ?: doc.selectFirst(".synopsis")?.text()
        val year = doc.selectFirst(".bmeta .meta div:contains(Premiered) a")?.text()?.trim()
            ?.let { Regex("""(\d{4})""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        val tags = doc.select(".bmeta .meta div:contains(Genre) a").map { it.text() }
        val typeStr = doc.selectFirst(".bmeta .meta div:contains(Type) span")?.text()?.trim() ?: ""

        val tvType = when (typeStr.lowercase()) {
            "movie" -> TvType.AnimeMovie
            "ova", "ona", "special" -> TvType.OVA
            else -> TvType.Anime
        }

        val status = doc.selectFirst(".bmeta .meta div:contains(Status) span")?.text()?.trim()
        val showStatus = when (status?.lowercase()) {
            "currently airing" -> ShowStatus.Ongoing
            "finished airing" -> ShowStatus.Completed
            else -> null
        }

        val animeId = doc.selectFirst("#watch-main")?.attr("data-id")
            ?: Regex("""-(\d+)$""").find(url)?.groupValues?.get(1)
            ?: return null

        val epResponse = app.get(
            "$mainUrl/ajax/episode/list/$animeId",
            headers = mapOf(
                "X-Requested-With" to "XMLHttpRequest",
                "Referer" to url
            )
        ).parsed<AjaxResponse>()

        val subEpisodes = mutableListOf<Episode>()
        val dubEpisodes = mutableListOf<Episode>()
        val seenEp = mutableSetOf<Int>()

        if (epResponse.status?.toString() == "200" && epResponse.result != null) {
            val epDoc = Jsoup.parse(epResponse.result.orEmpty())

            for (ep in epDoc.select("li a[data-ids]")) {
                val epNum = ep.attr("data-num").toIntOrNull() ?: continue
                if (!seenEp.add(epNum)) continue

                val dataIds = ep.attr("data-ids").ifBlank { "$animeId&eps=$epNum" }
                val epName = ep.parent()?.attr("title")
                    ?.substringAfter("GMT - ", "")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }

                if (ep.attr("data-sub") == "1") {
                    subEpisodes.add(newEpisode("$url|sub|$animeId|$epNum|$dataIds") {
                        this.name = epName
                        this.episode = epNum
                    })
                }
                if (ep.attr("data-dub") == "1") {
                    dubEpisodes.add(newEpisode("$url|dub|$animeId|$epNum|$dataIds") {
                        this.name = epName
                        this.episode = epNum
                    })
                }
            }
        }

        return newAnimeLoadResponse(title, url, tvType) {
            this.posterUrl = posterUrl
            this.backgroundPosterUrl = backgroundUrl
            this.year = year
            this.plot = plot
            this.tags = tags
            this.showStatus = showStatus
            if (jpTitle != null) this.japName = jpTitle
            if (subEpisodes.isNotEmpty()) addEpisodes(DubStatus.Subbed, subEpisodes)
            if (dubEpisodes.isNotEmpty()) addEpisodes(DubStatus.Dubbed, dubEpisodes)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@AniWaves.mainUrl
            name = this@AniWaves.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

    companion object {
        private val pagePattern = Regex("""(?:/page/|[?&]page=)(\d+)""")
    }
}
