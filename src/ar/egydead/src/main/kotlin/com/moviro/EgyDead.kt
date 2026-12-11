package com.moviro

import com.moviro.lib.arabichosts.*

import com.moviro.lib.egydead.*

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.Episode as CS3Episode
import org.jsoup.nodes.Element
import org.jsoup.nodes.Document
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.ArrayDeque
import java.net.URL
import java.net.URLDecoder

class EgyDead(val context: Context) : MainAPI() {
    private val playback by lazy { EgyDeadPlayback({ mainUrl }, { name }, context, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://egydead.life/"
    override var name = "ايجي ديد"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries
    )

    private val imageHeaders: Map<String, String>
        get() {
            val headers = mutableMapOf(
                "User-Agent" to playback.userAgent,
                "Referer" to "$mainUrl/"
            )
            playback.savedCookies?.let { headers["Cookie"] = it }
            return headers
        }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val baseUrl = "${mainUrl.trimEnd('/')}/h2"
        val requestUrl = if (page > 1) "$baseUrl/page/$page/" else "$baseUrl/"

        val document = try {
            httpGet(requestUrl)
        } catch (e: Exception) {
            return newHomePageResponse(emptyList())
        }

        val homePageList = ArrayList<HomePageList>()

        val pinnedSection = document.selectFirst("div.pin-posts-list")
        if (pinnedSection != null) {
            val sectionTitle = pinnedSection.selectFirst("h1.TitleMaster em")?.text()?.trim() ?: "المميز"
            val items = pinnedSection.select("li.movieItem").mapNotNull {
                it.toSearchResponse("PINNED")
            }
            if (items.isNotEmpty()) {
                homePageList.add(HomePageList(sectionTitle, items, isHorizontalImages = true))
            }
        }

        val mainSections = document.select("section.main-section")
        mainSections.forEachIndexed { index, section ->
            val sectionTitle = section.selectFirst("h1.TitleMaster em")?.text()?.trim() ?: "قسم ${index + 1}"
            val items = section.select("li.movieItem").mapNotNull {
                it.toSearchResponse("SECTION-$index")
            }
            if (items.isNotEmpty()) {
                homePageList.add(HomePageList(sectionTitle, items))
            }
        }

        return newHomePageResponse(homePageList.filter { it.list.isNotEmpty() })
    } }

    private fun Element.toSearchResponse(parentTag: String): SearchResponse? { with(playback) {
        try {
            val linkEl = this@toSearchResponse.selectFirst("a") ?: return null
            val href = linkEl.attr("href")
            val fullUrl = fixUrlNull(href) ?: return null
            val title = this@toSearchResponse.selectFirst("h1.BottomTitle")?.text()?.trim() ?: return null
            val posterUrl = this@toSearchResponse.selectFirst("img")?.attr("src")

            return newMovieSearchResponse(title, fullUrl) {
                this.posterUrl = posterUrl
                this.posterHeaders = imageHeaders
            }
        } catch (e: Exception) {
            return null
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val url = "$mainUrl?s=$query"
        val document = httpGet(url)
        return document.select("ul.posts-list li.movieItem").mapNotNull {
            it.toSearchResponse("SEARCH")
        }
    } }

    private val seasonNumRegex = Regex("""(?ix)(?:الموسم[\s:\-_.]*0*(\d+))|(?:S(?:eason)?[\s:\-_.]*0*(\d+))""")
    private val episodeNumRegex = Regex("""(?ix)(?:حلقة[\s:\-_.]*0*(\d+))|(?:Episode[\s:\-_.]*0*(\d+))|(?:EP[\s:\-_.]*0*(\d+))|(?:\d+[xX]0*(\d+))|(?:S(?:eason)?[\s:\-_.]*\d+[\s\-_.,]*E(?:p(?:isode)?)?[\s:\-_.]*0*(\d+))""")

    private fun getSeasonNum(title: String?): Int { with(playback) {
        if (title == null) return 9999
        val match = seasonNumRegex.find(title) ?: return 9999
        return match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toIntOrNull() ?: 9999
    } }

    private fun getEpisodeNum(title: String?): Int { with(playback) {
        if (title == null) return 9999
        val match = episodeNumRegex.find(title) ?: return 9999
        return match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toIntOrNull() ?: 9999
    } }

    private suspend fun batchFetch(urls: List<String>, concurrency: Int = 8): Map<String, Document?> { with(playback) {
        val sem = Semaphore(concurrency)
        val out = mutableMapOf<String, Document?>()
        coroutineScope {
            val jobs = urls.map { u ->
                async {
                    sem.withPermit {
                        try {
                            out[u] = httpGet(u)
                        } catch (e: Exception) {
                            out[u] = null
                        }
                    }
                }
            }
            jobs.awaitAll()
        }
        return out
    } }
    private fun extractEpisodesFromSeasonDoc(seasonUrl: String, doc: Document): List<CS3Episode> { with(playback) {
        val episodes = mutableListOf<CS3Episode>()
        val epsContainer = doc.selectFirst("div.EpsList")
            ?: doc.selectFirst("div.episodes-list")
            ?: return emptyList()

        val items = epsContainer.select("li, a.ep-link, div.ep-item")
        for (el in items) {
            val a: Element = if (el.tagName() == "a") el else el.selectFirst("a") ?: continue
            val rawTitle = (a.attr("title").takeIf { it.isNotBlank() } ?: a.text()).trim()
            val href = normalizeUrl(a.attr("href"), seasonUrl) ?: continue

            if (href.contains("/season/")) continue
            val epThumb = el.selectFirst("img")?.let { img ->
                img.attr("data-src").takeIf { it.isNotBlank() }
                    ?: img.attr("src").takeIf { it.isNotBlank() }
            }?.let { normalizeUrl(it, seasonUrl) }

            val epNum = getEpisodeNum(rawTitle)
            episodes.add(newEpisode(href) {
                this.name = rawTitle
                this.episode = if (epNum != 9999) epNum else null
                this.data = href
                this.posterUrl = epThumb
            })
        }
        return episodes.sortedBy { it.episode ?: 9999 }
    } }

    private fun parseRecommendations(doc: Document, base: String): List<SearchResponse> { with(playback) {
        val out = mutableListOf<SearchResponse>()
        val nodes = doc.select(".related-posts li.movieItem, .related-posts a, .related-posts li")
        for (li in nodes) {
            val a = li.selectFirst("a") ?: continue
            val href = normalizeUrl(a.attr("href"), base) ?: continue
            val title = a.selectFirst("h1, span, .title")?.text() ?: a.attr("title").takeIf { it.isNotBlank() } ?: a.text()
            val poster = a.selectFirst("img")?.attr("src")
            val sr = when {
                href.contains("/film/") -> newMovieSearchResponse(title, href) {
                    this.posterUrl = poster
                    this.posterHeaders = imageHeaders
                }
                href.contains("/season/") || href.contains("/series/") || href.contains("/show/") || href.contains("/serie/") -> newTvSeriesSearchResponse(title, href) {
                    this.posterUrl = poster
                    this.posterHeaders = imageHeaders
                }
                else -> null
            }
            sr?.let { out.add(it) }
        }
        return out
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        val initialDoc = try {
            httpGet(url)
        } catch (e: Exception) {
            return null
        }

        var workingUrl = url
        var workingDoc = initialDoc
        val isEpisodeUrl = url.contains("/episode/")
        if (isEpisodeUrl) {
            val breadcrumbLinks = initialDoc.select("div.breadcrumbs-single a, div.breadcrumbs a, ul#breadcrumbs a")
            var parentSeasonOrSeriesUrl = breadcrumbLinks.lastOrNull { a ->
                val href = a.attr("href")
                href.contains("/season/") || href.contains("/serie/") || href.contains("/series/")
            }?.attr("href")

            if (parentSeasonOrSeriesUrl == null) {
                parentSeasonOrSeriesUrl = initialDoc.selectFirst("div.seasons-list a, a[href*='/season/'], a[href*='/serie/'], a[href*='/series/']")?.attr("href")
            }

            if (!parentSeasonOrSeriesUrl.isNullOrBlank()) {
                val resolvedParent = normalizeUrl(parentSeasonOrSeriesUrl, url)
                if (resolvedParent != null) {
                    try {
                        val parentDoc = httpGet(resolvedParent)
                        workingUrl = resolvedParent
                        workingDoc = parentDoc
                    } catch (e: Exception) {}
                }
            }
        }
        val rawPoster = workingDoc.selectFirst("meta[property=og:image]")?.attr("content")
            ?: initialDoc.selectFirst("meta[property=og:image]")?.attr("content")
            ?: workingDoc.selectFirst("div.single-thumbnail img")?.attr("src")

        val seriesPoster = rawPoster?.let { normalizeUrl(it, workingUrl) }

        val plot = workingDoc.selectFirst("div.singleStory")?.text()?.trim()
            ?: workingDoc.selectFirst("div.extra-content p")?.text()?.trim()
            ?: initialDoc.selectFirst("div.singleStory")?.text()?.trim()

        val year = workingDoc.select("div.LeftBox li:has(span:contains(السنه)) a").text().toIntOrNull()
            ?: initialDoc.select("div.LeftBox li:has(span:contains(السنه)) a").text().toIntOrNull()

        val tags = workingDoc.select("div.LeftBox li:has(span:contains(النوع)) a").map { it.text() }

        val rawTitle = workingDoc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?: initialDoc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?: "EgyDead"

        val cleanTitle = rawTitle.replace(Regex("""(?i)\s*(الموسم|الحلقة|season|episode)\s+.*"""), "").trim()

        val allEpisodes = mutableListOf<CS3Episode>()
        val episodeNav = workingDoc.selectFirst("section.dead-changes-episode-nav")
            ?: initialDoc.selectFirst("section.dead-changes-episode-nav")

        if (episodeNav != null) {
            val groups = episodeNav.select("div.dead-changes-episode-group")
            groups.reversed().forEachIndexed { index, group ->
                val groupTitle = group.selectFirst("h3")?.text()?.trim() ?: "الموسم ${index + 1}"
                val seasonNumber = getSeasonNum(groupTitle).takeIf { it != 9999 } ?: (index + 1)

                val elements = group.select("div.dead-changes-episode-links form, div.dead-changes-episode-links a")
                elements.forEachIndexed { epIdx, element ->
                    val epUrl = if (element.tagName() == "form") element.attr("action") else element.attr("href")
                    val normalizedEpUrl = normalizeUrl(epUrl, workingUrl) ?: return@forEachIndexed

                    val btn = element.selectFirst("button")
                    val epTitle = btn?.attr("title").takeIf { !it.isNullOrBlank() }
                        ?: btn?.text()
                        ?: element.text()
                        ?: "الحلقة ${epIdx + 1}"

                    val episodeNumber = getEpisodeNum(epTitle).takeIf { it != 9999 } ?: (epIdx + 1)

                    allEpisodes.add(newEpisode(normalizedEpUrl) {
                        this.name = epTitle.trim()
                        this.season = seasonNumber
                        this.episode = episodeNumber
                        this.data = normalizedEpUrl
                        this.posterUrl = seriesPoster
                    })
                }
            }
        }
        if (allEpisodes.isEmpty()) {
            val seasonAnchors = workingDoc.select("div.seasons-list li.movieItem a, div.seasons-list a")
            val candidateSeasonUrls = seasonAnchors.mapNotNull { normalizeUrl(it.attr("href"), workingUrl) }.distinct()

            if (candidateSeasonUrls.isNotEmpty()) {
                val fetched = batchFetch(candidateSeasonUrls.reversed(), concurrency = 8)
                for ((idx, sUrl) in candidateSeasonUrls.reversed().withIndex()) {
                    val doc = fetched[sUrl] ?: continue
                    val seasonTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
                    val seasonNumber = getSeasonNum(seasonTitle).takeIf { it != 9999 } ?: (idx + 1)
                    val rawImg = doc.selectFirst("meta[property=og:image]")?.attr("content")
                    val seasonImage = rawImg?.let { normalizeUrl(it, sUrl) } ?: seriesPoster

                    val eps = extractEpisodesFromSeasonDoc(sUrl, doc)
                    eps.forEach { ep ->
                        ep.season = seasonNumber
                        if (ep.posterUrl.isNullOrBlank()) ep.posterUrl = seasonImage ?: seriesPoster
                    }
                    allEpisodes.addAll(eps)
                }
            } else {
                val fallbackEps = extractEpisodesFromSeasonDoc(workingUrl, workingDoc)
                fallbackEps.forEach { ep ->
                    if (ep.posterUrl.isNullOrBlank()) ep.posterUrl = seriesPoster
                }
                allEpisodes.addAll(fallbackEps)
            }
        }
        if (allEpisodes.isEmpty() && isEpisodeUrl) {
            val epNum = getEpisodeNum(rawTitle).takeIf { it != 9999 } ?: 1
            allEpisodes.add(newEpisode(url) {
                this.name = rawTitle
                this.season = 1
                this.episode = epNum
                this.data = url
                this.posterUrl = seriesPoster
            })
        }
        allEpisodes.forEach { ep ->
            if (ep.posterUrl.isNullOrBlank()) {
                ep.posterUrl = seriesPoster
            }
        }
        return if (allEpisodes.isNotEmpty()) {
            newTvSeriesLoadResponse(cleanTitle, workingUrl, TvType.TvSeries, allEpisodes.distinctBy { it.data }) {
                this.posterUrl = seriesPoster
                this.posterHeaders = imageHeaders
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = parseRecommendations(workingDoc, workingUrl)
            }
        } else {
            newMovieLoadResponse(cleanTitle, url, TvType.Movie, url) {
                this.posterUrl = seriesPoster
                this.posterHeaders = imageHeaders
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = parseRecommendations(initialDoc, url)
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
