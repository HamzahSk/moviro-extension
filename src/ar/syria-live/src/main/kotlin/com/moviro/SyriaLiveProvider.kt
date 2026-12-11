package com.moviro
import com.moviro.lib.syrialive.SyriaLiveProviderPlayback.CachedStream

import com.moviro.lib.syrialive.*

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class SyriaLiveProvider : MainAPI() {
    private val playback by lazy { SyriaLiveProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var name = "SyriaLive"
    override var mainUrl = "https://getkoora.quest"
    override var lang = "ar"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Live)

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse = with(playback) {  coroutineScope {
        if (page > 1) {
            return@coroutineScope newHomePageResponse(emptyList(), hasNext = false)
        }

        val todayDeferred = async { runCatching { app.get("$mainUrl/matches-today/").document }.getOrNull() }
        val tomorrowDeferred = async { runCatching { app.get("$mainUrl/matches-tomorrow/").document }.getOrNull() }
        val yesterdayDeferred = async { runCatching { app.get("$mainUrl/matches-yesterday/").document }.getOrNull() }

        val todayDoc = todayDeferred.await()
        val tomorrowDoc = tomorrowDeferred.await()
        val yesterdayDoc = yesterdayDeferred.await()

        val lists = mutableListOf<HomePageList>()

        if (todayDoc != null) {
            val todayElements = todayDoc.select("div.AY_Match")

            val liveItems = todayElements.filter { isLiveMatch(it) }.mapNotNull { parseMatchElement(it) }
            val finishedItems = todayElements.filter { isFinishedMatch(it) }.mapNotNull { parseMatchElement(it) }
            val upcomingItems = todayElements.filter { !isLiveMatch(it) && !isFinishedMatch(it) }.mapNotNull { parseMatchElement(it) }
            val allTodayItems = todayElements.mapNotNull { parseMatchElement(it) }
            if (liveItems.isNotEmpty()) {
                lists.add(HomePageList("مباشر 🔴", liveItems))
            }
            if (finishedItems.isNotEmpty()) {
                lists.add(HomePageList("انتهت 🔵", finishedItems))
            }
            if (upcomingItems.isNotEmpty()) {
                lists.add(HomePageList("قادمة ⏳", upcomingItems))
            }

            if (allTodayItems.isNotEmpty()) {
                lists.add(HomePageList("مباريات اليوم", allTodayItems))
            }
        }

        if (tomorrowDoc != null) {
            val tomorrowItems = parseMatches(tomorrowDoc)
            if (tomorrowItems.isNotEmpty()) {
                lists.add(HomePageList("مباريات الغد", tomorrowItems))
            }
        }

        if (yesterdayDoc != null) {
            val yesterdayItems = parseMatches(yesterdayDoc)
            if (yesterdayItems.isNotEmpty()) {
                lists.add(HomePageList("مباريات الأمس", yesterdayItems))
            }
        }

        newHomePageResponse(lists, hasNext = false)
    } }

    private fun isFinishedMatch(el: Element): Boolean { with(playback) {
        val classes = el.classNames().map { it.lowercase() }
        val stat = el.selectFirst(".MT_Stat")?.text()?.trim().orEmpty()
        return classes.any { it in setOf("finished", "ended", "done") } ||
            stat.contains("انتهت") ||
            stat.contains("إنتهت")
    } }

    private fun isLiveMatch(el: Element): Boolean { with(playback) {
        if (isFinishedMatch(el)) return false
        val classes = el.classNames().map { it.lowercase() }
        val stat = el.selectFirst(".MT_Stat")?.text()?.trim().orEmpty()
        val liveKeywords = listOf("جارية", "مباشر", "الآن", "الشوط", "شوط", "استراحة", "بين الشوطين", "إضافي", "ترجيح")
        return classes.any { it in setOf("live", "now", "started", "playing", "inplay") } ||
            liveKeywords.any { stat.contains(it) }
    } }

    private fun parseMatches(document: Document): List<SearchResponse> { with(playback) {
        return document.select("div.AY_Match").mapNotNull { match ->
            parseMatchElement(match)
        }
    } }

    private fun parseMatchElement(el: Element): SearchResponse? { with(playback) {
        val linkEl = el.selectFirst("> a[href]") ?: el.selectFirst("a[href]") ?: return null
        val url = fixUrl(linkEl.attr("href"))
        if (url.isBlank()) return null

        val team1 = el.selectFirst(".TM1 .TM_Name")?.text()?.trim().orEmpty()
        val team2 = el.selectFirst(".TM2 .TM_Name")?.text()?.trim().orEmpty()
        val time = el.selectFirst(".MT_Time")?.text()?.trim().orEmpty()
        val status = el.selectFirst(".MT_Stat")?.text()?.trim().orEmpty()

        val title = buildString {
            if (team1.isNotEmpty() && team2.isNotEmpty()) {
                append("$team1 ضد $team2")
            } else {
                append(linkEl.attr("title").ifBlank { "مباراة" })
            }
            val meta = listOf(time, status).filter { it.isNotEmpty() }
            if (meta.isNotEmpty()) {
                append(" (${meta.joinToString(" - ")})")
            }
        }

        val imgEl = el.selectFirst(".TM1 .TM_Logo img") ?: el.selectFirst(".TM2 .TM_Logo img")
        val posterUrl = extractImageUrl(imgEl)

        return newMovieSearchResponse(
            name = title,
            url = url,
            type = TvType.Live
        ) {
            this.posterUrl = posterUrl
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> = with(playback) {  coroutineScope {
        val q = query.trim()
        if (q.isEmpty()) return@coroutineScope emptyList()

        val pages = listOf(
            "$mainUrl/matches-today/",
            "$mainUrl/matches-yesterday/",
            "$mainUrl/matches-tomorrow/"
        )

        val allMatches = pages.map { pageUrl ->
            async {
                runCatching {
                    val doc = app.get(pageUrl).document
                    doc.select("div.AY_Match").filter { el ->
                        el.text().contains(q, ignoreCase = true)
                    }.mapNotNull { parseMatchElement(it) }
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()

        allMatches.distinctBy { it.url }
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        val document = app.get(url).document

        val title = document.selectFirst("h1.EntryTitle")?.text()?.trim()
            ?: document.selectFirst("title")?.text()?.trim()
            ?: return null

        val posterUrl = extractMatchPageTeamPoster(document)

        val infoRows = document.select("table tr").mapNotNull { row ->
            val cells = row.select("th, td").map { it.text().trim() }.filter { it.isNotEmpty() }
            if (cells.size >= 2) "${cells[0]}: ${cells.drop(1).joinToString(" - ")}" else null
        }
        val plot = infoRows.joinToString("\n").ifBlank {
            document.selectFirst(".match-stream-box h3")?.text()?.trim().orEmpty()
        }

        return newMovieLoadResponse(
            name = title,
            url = url,
            type = TvType.Live,
            dataUrl = url
        ) {
            this.posterUrl = posterUrl
            this.plot = plot
        }
    } }

    private fun extractMatchPageTeamPoster(document: Document): String { with(playback) {
        document.select("div.backMatch div.McTeam div.TmFlag, div.McTeam .TmFlag").forEach { flagEl ->
            val style = flagEl.attr("style")
            val bgMatch = Regex("""url\(['"]?(.*?)['"]?\)""").find(style)
            val bgUrl = bgMatch?.groupValues?.get(1)?.trim().orEmpty()
            if (bgUrl.isNotBlank() && !bgUrl.startsWith("data:image")) {
                return fixUrl(bgUrl)
            }
            val dataBg = flagEl.attr("data-bg").ifBlank { flagEl.attr("data-src") }.trim()
            if (dataBg.isNotBlank() && !dataBg.startsWith("data:image")) {
                return fixUrl(dataBg)
            }
        }

        val imgFallback = extractImageUrl(
            document.selectFirst(".McTeam img, .TM1 .TM_Logo img, .TM2 .TM_Logo img")
        )
        if (imgFallback.isNotBlank()) return imgFallback

        return fixUrl(document.selectFirst("meta[property=og:image]")?.attr("content") ?: "")
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)

    private fun extractImageUrl(img: Element?): String { with(playback) {
        if (img == null) return ""
        val candidates = listOf(
            img.attr("data-src"),
            img.attr("data-lazy-src"),
            img.attr("src")
        )
        val valid = candidates.firstOrNull { it.isNotBlank() && !it.startsWith("data:image") } ?: ""
        return fixUrl(valid)
    } }

}
