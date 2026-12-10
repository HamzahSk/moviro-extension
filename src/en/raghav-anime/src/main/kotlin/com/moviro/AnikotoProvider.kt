package com.moviro

import com.moviro.lib.remotedomains.FirebaseDomainHelper
import com.moviro.lib.raghavanime.*

import android.util.Base64
import com.google.gson.JsonParser
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException

class RaghavAnikoto : MainAPI() {
    private val playback = RaghavAnikotoPlayback()
    override var mainUrl = "https://anikototv.to"
    override var name = "AniKoto Anime"
    override var lang = "en"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    override val mainPage = mainPageOf(
        "$mainUrl/latest-updated" to "Latest Updated",
        "$mainUrl/most-viewed" to "Most Popular",
        "$mainUrl/status/currently-airing" to "Ongoing",
        "$mainUrl/type/movie" to "Movies"
    )

    private val browserHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.5",
    )

    private fun ajaxHeaders(referer: String) = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "X-Requested-With" to "XMLHttpRequest",
        "Accept" to "application/json, text/javascript, */*; q=0.01",
        "Referer" to referer,
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        mainUrl = FirebaseDomainHelper.getDomain("anikoto") ?: mainUrl
        val doc = app.get("${request.data}?page=$page", headers = browserHeaders).document
        val items = doc.select("div.ani.items > div.item").mapNotNull { it.toSearchResult() }
        return newHomePageResponse(request.name, items)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        mainUrl = FirebaseDomainHelper.getDomain("anikoto") ?: mainUrl
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val doc = app.get("$mainUrl/filter?keyword=$encodedQuery", headers = browserHeaders).document
        return doc.select("div.ani.items > div.item").mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse? {
        mainUrl = FirebaseDomainHelper.getDomain("anikoto") ?: mainUrl
        val response = try {
            app.get(url, headers = browserHeaders)
        } catch (e: Exception) {
            return null
        }
        val doc = response.document
        val title = doc.selectFirst("#w-info h1.title, h1[itemprop=name], .title[itemprop=name]")?.text()?.trim()
            ?: doc.selectFirst("h1.title")?.text()?.trim()
            ?: return null
        val poster = doc.selectFirst("#w-info .poster img, img[itemprop=image], .poster img")?.let {
            it.attr("data-src").ifBlank { it.attr("src") }
        }
        val description = doc.selectFirst("#w-info .synopsis .content, #w-info .synopsis, .synopsis .content")?.text()
        val genres = doc.select("#w-info a[href*='/genre/'], .meta a[href*='/genre/']").map { it.text().trim() }
        val isMovie = doc.selectFirst("#w-info a[href*='/type/movie']") != null ||
            doc.selectFirst(".bmeta")?.text()?.contains("Movie", ignoreCase = true) == true

        val animeId = doc.selectFirst("#watch-main")?.attr("data-id")
            ?: doc.selectFirst("[data-id]")?.attr("data-id")
            ?: Regex("""data-id=["'](\d+)["']""").find(doc.html())?.groupValues?.get(1)

        val subEpisodes = mutableListOf<Episode>()
        val dubEpisodes = mutableListOf<Episode>()

        if (animeId != null) {
            try {
                val json = app.get(
                    "$mainUrl/ajax/episode/list/$animeId",
                    referer = url, headers = ajaxHeaders(url)
                ).text
                val html = jsonResultString(json)
                Jsoup.parse(html).select("a[data-ids]").forEach { el ->
                    val serverIds = el.attr("data-ids")
                    val episodeNumber = el.attr("data-num").toIntOrNull()
                    val hasSub = el.attr("data-sub") == "1"
                    val hasDub = el.attr("data-dub") == "1"
                    if (serverIds.isBlank()) return@forEach

                    val dTitleSpan = el.selectFirst(".d-title")
                    val episodeName = dTitleSpan?.text()?.trim()?.ifBlank { null }
                        ?: el.parent()?.attr("title")?.trim()?.ifBlank { null }
                        ?: dTitleSpan?.attr("data-jp")?.trim()?.ifBlank { null }
                        ?: "Episode ${episodeNumber ?: ""}"

                    if (hasSub || !hasDub) {
                        subEpisodes.add(newEpisode("anikoto|$url|$serverIds|sub") {
                            this.episode = episodeNumber
                            this.name = episodeName
                        })
                    }
                    if (hasDub) {
                        dubEpisodes.add(newEpisode("anikoto|$url|$serverIds|dub") {
                            this.episode = episodeNumber
                            this.name = episodeName
                        })
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }

        if (subEpisodes.isEmpty() && dubEpisodes.isEmpty()) {
            doc.select("a[href*='/ep-']").mapIndexed { i, el ->
                subEpisodes.add(newEpisode(fixUrl(el.attr("href"))) {
                    this.episode = i + 1
                    this.name = el.text().ifBlank { "Episode ${i + 1}" }
                })
            }
        }

        val finalType = if (isMovie && dubEpisodes.isNotEmpty()) TvType.Anime else if (isMovie) TvType.AnimeMovie else TvType.Anime
        return newAnimeLoadResponse(title, url, finalType) {
            this.posterUrl = poster?.let { fixUrl(it) }
            this.plot = description
            this.tags = genres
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
            mainUrl = this@RaghavAnikoto.mainUrl
            name = this@RaghavAnikoto.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

    private fun jsonResultString(json: String): String {
        return try {
            val obj = JsonParser.parseString(json).asJsonObject
            if (obj.get("status")?.asInt != 200) ""
            else obj.get("result")?.asString.orEmpty()
        } catch (e: Exception) { "" }
    }

    private fun Element.toSearchResult(): AnimeSearchResponse? {
        val titleElement = selectFirst("a.name.d-title") ?: selectFirst("a[title]") ?: selectFirst("a[href*='/watch/']") ?: return null
        val href = titleElement.attr("href").ifBlank { selectFirst("div.poster a, a")?.attr("href").orEmpty() }
        val title = titleElement.text().trim().ifBlank { titleElement.attr("title").trim() }
        if (href.isBlank() || title.isBlank()) return null
        val poster = selectFirst("div.poster img, img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }
        val type = if (selectFirst(".type, .right")?.text()?.contains("Movie", ignoreCase = true) == true) TvType.AnimeMovie else TvType.Anime
        val metaText = select(".meta, .info, .type, .right").text()
        val hasDub = selectFirst(".dub, i.dub, .fa-microphone") != null || metaText.contains("Dub", ignoreCase = true)
        val hasSub = selectFirst(".sub, i.sub, .fa-closed-captioning") != null || metaText.contains("Sub", ignoreCase = true) || !hasDub
        return newAnimeSearchResponse(title, fixUrl(href), type) {
            this.posterUrl = poster?.let { fixUrl(it) }
            addDubStatus(dubExist = hasDub, subExist = hasSub)
        }
    }
}
