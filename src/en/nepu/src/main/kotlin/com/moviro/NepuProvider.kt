package com.moviro

import com.moviro.lib.remotedomains.FirebaseDomainHelper
import com.moviro.lib.nepu.*

import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder

class Nepu : MainAPI() {
    private val playback = NepuPlayback()
    override var mainUrl = "https://nepu.io"
    override var name = "Nepu"
    override var lang = "en"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.AnimeMovie, TvType.Cartoon
    )

    override val mainPage = mainPageOf(
        "movies|all" to "Latest Movies",
        "shows|all" to "Latest Shows",
        "anime|all" to "Latest Anime",
        "movies|popular" to "Popular Movies",
        "shows|popular" to "Popular Shows",
        "movies|imdb" to "Top Rated Movies",
        "shows|imdb" to "Top Rated Shows",
        "movies|31" to "4K Movies",
        "movies|32" to "3D Movies",
        "shows|3" to "Cartoons",
        "anime|33" to "Subbed Anime Series",
        "anime|37" to "Dubbed Anime Series",
        "anime|35" to "Subbed Anime Movies",
        "anime|36" to "Dubbed Anime Movies"
    )

    private fun filterValue(filter: String): String = when (filter) {
        "all" -> "null"
        "popular" -> """{"sorting":"popular"}"""
        "imdb" -> """{"sorting":"imdb"}"""
        else -> """{"category":"$filter","sorting":"newest"}"""
    }

    private fun listUrl(section: String, filter: String, page: Int): String {
        val encoded = URLEncoder.encode(filterValue(filter), "UTF-8")
        return "$mainUrl/$section?filter=$encoded&page=$page"
    }

    private fun absolute(href: String): String? {
        if (href.isBlank()) return null
        return when {
            href.startsWith("http") -> href
            href.startsWith("/") -> mainUrl + href
            else -> "$mainUrl/$href"
        }
    }

    private fun cardType(href: String, request: MainPageRequest): TvType {
        val isMovie = href.contains("/movie/")
        return when (request.data.substringBefore("|")) {
            "anime" -> if (isMovie) TvType.AnimeMovie else TvType.Anime
            "shows" -> if (request.data.endsWith("|3")) TvType.Cartoon else TvType.TvSeries
            else -> if (isMovie) TvType.Movie else TvType.TvSeries
        }
    }

    private fun parseCards(doc: Document, request: MainPageRequest): List<SearchResponse> {
        return doc.select("div.list-movie").mapNotNull { card ->
            val href = absolute(card.selectFirst("a[href]")?.attr("href") ?: "") ?: return@mapNotNull null
            if (!href.contains("/movie/") && !href.contains("/show/")) return@mapNotNull null
            val title = card.selectFirst(".list-caption a")?.text()?.trim() ?: return@mapNotNull null
            val poster = card.selectFirst(".media-cover")?.attr("data-src")?.ifBlank { null }
            val rating = card.selectFirst(".list-media-attr .imdb span")?.text()
                ?.trim()?.replace(",", ".")?.toDoubleOrNull()
            newMovieSearchResponse(title, href, cardType(href, request)) {
                this.posterUrl = poster
                this.score = rating?.let { Score.from10(it) }
            }
        }.distinctBy { it.url }
    }

    private suspend fun refreshDomain() {
        FirebaseDomainHelper.getDomain("nepu")?.takeIf { it.contains("nepu") }?.let { mainUrl = it.trimEnd('/') }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        refreshDomain()
        val (section, filter) = request.data.split("|", limit = 2)
        val response = try {
            nepuGet(listUrl(section, filter, page))
        } catch (e: Exception) {
            Log.d(NepuPlaybackTAG, "main page $section: ${e.message}")
            throw ErrorLoadingException("Could not reach Nepu. Open provider settings and verify site access.")
        }
        if (response.code != 200) {
            throw ErrorLoadingException("Nepu returned ${response.code}")
        }
        val doc = Jsoup.parse(response.text, mainUrl)
        val items = parseCards(doc, request)
        val hasNext = doc.select("ul.pagination li a").any { link ->
            link.text().trim().equals("Next", ignoreCase = true) &&
                link.parent()?.hasClass("disabled") != true
        }
        return newHomePageResponse(request.name, items, hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim().replace(Regex("\\s+"), "-")
        if (q.isEmpty()) return emptyList()
        refreshDomain()
        val encoded = URLEncoder.encode(q, "UTF-8")
        val response = try {
            nepuGet(
                "$mainUrl/ajax/posts?q=$encoded",
                headers = mapOf(
                    "Accept" to "application/json, text/javascript, */*; q=0.01",
                    "X-Requested-With" to "XMLHttpRequest"
                )
            )
        } catch (e: Exception) {
            Log.d(NepuPlaybackTAG, "search: ${e.message}")
            return emptyList()
        }
        if (response.code != 200) return emptyList()
        val payload = try {
            parseJson<SearchPayload>(response.text)
        } catch (e: Exception) {
            Log.d(NepuPlaybackTAG, "search parse: ${e.message}")
            return emptyList()
        }
        return payload.data.orEmpty().mapNotNull { item ->
            val href = absolute(item.url ?: "") ?: return@mapNotNull null
            if (!href.contains("/movie/") && !href.contains("/show/")) return@mapNotNull null
            val rawName = item.name?.trim() ?: return@mapNotNull null
            val isAnime = rawName.startsWith("[SUB]") || rawName.startsWith("[DUB]")
            val type = when {
                isAnime && href.contains("/movie/") -> TvType.AnimeMovie
                isAnime -> TvType.Anime
                href.contains("/movie/") -> TvType.Movie
                else -> TvType.TvSeries
            }
            newMovieSearchResponse(rawName, href, type) {
                this.posterUrl = item.image?.ifBlank { null }
            }
        }
    }

    private fun attrText(doc: Document, label: String): String? {
        return doc.select(".detail-text .video-attr").firstOrNull { block ->
            block.selectFirst(".attr")?.text()?.trim()?.equals(label, ignoreCase = true) == true
        }?.selectFirst(".text")?.text()?.trim()?.takeIf { it.isNotBlank() }
    }

    override suspend fun load(url: String): LoadResponse {
        refreshDomain()
        val response = try {
            nepuGet(url)
        } catch (e: Exception) {
            Log.d(NepuPlaybackTAG, "load: ${e.message}")
            throw ErrorLoadingException("Could not reach Nepu. Open provider settings and verify site access.")
        }
        if (response.code != 200) {
            throw ErrorLoadingException("Nepu returned ${response.code} for this title")
        }
        val doc = Jsoup.parse(response.text, url)

        val title = doc.selectFirst(".detail-text h1")?.text()?.trim()
            ?: doc.selectFirst("h1")?.text()?.trim()
            ?: "Unknown"
        val poster = doc.selectFirst(".detail-content .cover .media-cover")?.attr("data-src")?.ifBlank { null }
            ?: doc.selectFirst(".detail-content .cover .media-cover")?.attr("src")?.ifBlank { null }
            ?: doc.selectFirst("meta[property='og:image']")?.attr("content")?.ifBlank { null }
        val year = attrText(doc, "Release Date")?.take(4)?.toIntOrNull()
        val rating = attrText(doc, "IMDB")?.replace(",", ".")?.toDoubleOrNull()
        val plot = attrText(doc, "Overview")
        val genres = doc.select(".detail-text .video-attr a[href*='/category/']").eachText()

        val episodes = doc.select(".episodes > div.tab-pane").flatMap { pane ->
            val season = pane.id().filter { it.isDigit() }.toIntOrNull() ?: 1
            pane.select("a[href]").mapNotNull { link ->
                val href = link.absUrl("href").ifBlank { absolute(link.attr("href")) ?: "" }
                if (href.isBlank()) return@mapNotNull null
                val number = link.selectFirst(".episode")?.text()
                    ?.trim()?.substringAfterLast(' ')?.toIntOrNull()
                val name = link.selectFirst(".name")?.text()?.trim()
                newEpisode(href) {
                    this.season = season
                    this.episode = number
                    this.name = name
                    this.posterUrl = poster
                }
            }
        }

        val isAnimeTitle = title.startsWith("[SUB]") || title.startsWith("[DUB]")
        return if (episodes.isNotEmpty()) {
            val type = when {
                isAnimeTitle -> TvType.Anime
                url.contains("/show/") && genres.any { it.equals("Animation", true) } -> TvType.Cartoon
                else -> TvType.TvSeries
            }
            newTvSeriesLoadResponse(title, url, type, episodes) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.score = rating?.let { Score.from10(it) }
                this.tags = genres
            }
        } else {
            newMovieLoadResponse(title, url, if (isAnimeTitle) TvType.AnimeMovie else TvType.Movie, url) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.score = rating?.let { Score.from10(it) }
                this.tags = genres
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@Nepu.mainUrl
            name = this@Nepu.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
