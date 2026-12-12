package com.moviro

import com.moviro.lib.mycima.MyCimaProviderPlayback.Companion.TAG
import com.moviro.lib.mycima.MyCimaProviderPlayback.Companion.redirectUrl
import com.moviro.lib.mycima.MyCimaProviderPlayback.Companion.USER_AGENT
import com.moviro.lib.mycima.MyCimaProviderPlayback.Companion.MOBILE_USER_AGENT
import com.moviro.lib.mycima.MyCimaProviderPlayback.Companion.REQUEST_DELAY
import com.moviro.lib.mycima.MyCimaProviderPlayback.Companion.MAX_AJAX_RETRIES
import com.moviro.lib.mycima.MyCimaProviderPlayback.Companion.streamWishPreferredDomains

import com.moviro.lib.arabichosts.*

import com.moviro.lib.mycima.*

import android.util.Base64
import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

class MyCimaProvider : MainAPI() {
    private val playback by lazy { MyCimaProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var lang = "ar"
    override var mainUrl = "https://mycima.recipes"
    override var name = "MyCima"
    override val usesWebView = false
    override val hasMainPage = true
    override val supportedTypes =
        setOf(TvType.TvSeries, TvType.Movie, TvType.Anime, TvType.AsianDrama)

    private suspend fun smartPost(
        url: String,
        data: Map<String, String>,
        referer: String? = null,
        timeoutSeconds: Long = 20L
    ): Document { with(playback) {
        return try {
            val headers = getHeaders(referer).toMutableMap().apply {
                put("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                put("X-Requested-With", "XMLHttpRequest")
            }

            app.post(
                url,
                data = data,
                headers = headers,
                timeout = timeoutSeconds
            ).document
        } catch (e: Exception) {
            Jsoup.parse("", url)
        }
    } }

    private fun extractNumbers(text: String?): Int? { with(playback) {
        if (text.isNullOrBlank()) return null
        return Regex("""\d+""").find(text)?.value?.toIntOrNull()
    } }

    private fun getPosterFromStyle(element: Element?): String? { with(playback) {
        val style = element?.attr("style")?.ifBlank { null } ?: element?.attr("data-lazy-style")
        return style?.let {
            Regex("""url\((.*?)\)""").find(it)?.groupValues?.get(1)
                ?.trim('\'', '"', ' ')
                ?.ifBlank { null }
        }
    } }

    private fun String.encodeURL(): String { with(playback) {
        return try {
            URLEncoder.encode(this@encodeURL, "UTF-8")
        } catch (e: Exception) {
            this@encodeURL
        }
    } }

    private fun Element.toSearchResult(): SearchResponse? { with(playback) {
        val linkElement = this@toSearchResult.selectFirst("div.Thumb--GridItem a") ?: return null
        val url = linkElement.attr("href")
        if (url.isBlank()) return null

        val posterUrl = getPosterFromStyle(linkElement.selectFirst("span.BG--GridItem"))
        val titleTag = linkElement.selectFirst("strong") ?: return null
        val title = titleTag.ownText().trim().ifBlank { linkElement.attr("title").trim() }
        val year = titleTag.selectFirst("span.year")?.text()?.let { extractNumbers(it) }

        val isMovie = this@toSearchResult.selectFirst("div.Episode--number") == null && !url.contains("/series/")

        return if (isMovie) {
            newMovieSearchResponse(title, url, TvType.Movie) {
                this.posterUrl = posterUrl
                this.year = year
            }
        } else {
            newTvSeriesSearchResponse(title, url, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.year = year
            }
        }
    } }

    override val mainPage = mainPageOf(
        "$mainUrl/" to "احدث الاضافات",
        "$mainUrl/movies/" to "افلام جديدة",
        "$mainUrl/series/" to "مسلسلات جديدة",
        "$mainUrl/category/مسلسلات-عربي/" to "مسلسلات عربي",

    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        return try {
            val activeBase = baseUrl().trimEnd('/')
            val baseRequestUrl = request.data.replace(Regex("^https?://[^/]+"), activeBase)
            val url = if (page > 1) {
                "${baseRequestUrl.removeSuffix("/")}/page/$page/"
            } else {
                baseRequestUrl
            }

            val document = smartGet(url)

            val isBannerRequest = request.name == "احدث الاضافات" && page == 1
            val selector =
                "div.Grid--WecimaPosts div.GridItem, div#MainFiltar div.GridItem, div.Slider--Grid div.GridItem"
            val list = document.select(selector).mapNotNull { it.toSearchResult() }

            val homePageList = HomePageList(
                name = request.name,
                list = list,
                isHorizontalImages = isBannerRequest
            )

            newHomePageResponse(homePageList)
        } catch (e: Exception) {
            val homePageList = HomePageList(
                name = request.name,
                list = emptyList(),
                isHorizontalImages = false
            )
            newHomePageResponse(homePageList)
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val url = "${baseUrl()}/filtering/?keywords=${query.encodeURL()}"
        val document = smartGet(url)
        return document.select("div#MainFiltar div.GridItem").mapNotNull { it.toSearchResult() }
    } }

    private fun parseSeasonNumber(text: String): Int? { with(playback) {
        Regex("(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }

        val normalized = text
            .replace(Regex("[\u064B-\u065F\u0670\u0640]"), "")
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
            "الثلاثون" to 30, "الثلاثين" to 30,
            "التاسع والعشرون" to 29, "التاسع والعشرين" to 29,
            "الثامن والعشرون" to 28, "الثامن والعشرين" to 28,
            "السابع والعشرون" to 27, "السابع والعشرين" to 27,
            "السادس والعشرون" to 26, "السادس والعشرين" to 26,
            "الخامس والعشرون" to 25, "الخامس والعشرين" to 25,
            "الرابع والعشرون" to 24, "الرابع والعشرين" to 24,
            "الثالث والعشرون" to 23, "الثالث والعشرين" to 23,
            "الثاني والعشرون" to 22, "الثاني والعشرين" to 22,
            "الحادي والعشرون" to 21, "الحادي والعشرين" to 21, "الواحد والعشرون" to 21, "الواحد والعشرين" to 21,
            "العشرون" to 20, "العشرين" to 20,
            "التاسع عشر" to 19,
            "الثامن عشر" to 18,
            "السابع عشر" to 17,
            "السادس عشر" to 16,
            "الخامس عشر" to 15,
            "الرابع عشر" to 14,
            "الثالث عشر" to 13,
            "الثاني عشر" to 12,
            "الحادي عشر" to 11, "الواحد عشر" to 11,
            "العاشر" to 10,
            "التاسع" to 9,
            "الثامن" to 8,
            "السابع" to 7,
            "السادس" to 6,
            "الخامس" to 5,
            "الرابع" to 4,
            "الثالث" to 3,
            "الثاني" to 2,
            "الاول" to 1
        )

        return ordinals.firstOrNull { normalized.contains(it.first) }?.second
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        val currentBase = try {
            val u = URL(url)
            "${u.protocol}://${u.host}"
        } catch (_: Exception) {
            baseUrl()
        }
        var document: Document? = null
        for (attempt in 1..15) {
            try {
                val doc = smartGet(url, referer = currentBase, timeoutSeconds = 15L)
                val bodyText = doc.body().text()
                if (!bodyText.contains("Error loading page") &&
                    !bodyText.contains("503 Service") &&
                    !bodyText.contains("Cloudflare") &&
                    doc.selectFirst("h1, singlesection, title") != null) {
                    document = doc
                    break
                }
            } catch (_: Exception) {}
            kotlinx.coroutines.delay(800L)
        }
        val doc = document ?: Jsoup.parse("<html><body></body></html>", url)

        fun extractPostId(d: Document): String? {
            val html = d.html()
            Regex("""Single/Episodes\.php.*?post_id:\s*['"](\d+)['"]""", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.get(1)?.let { return it }
            d.selectFirst("input[name=post_id]")?.attr("value")?.takeIf { it.isNotBlank() }?.let { return it }
            d.selectFirst("[data-post_id]")?.attr("data-post_id")?.takeIf { it.isNotBlank() }?.let { return it }
            d.selectFirst("[data-postid]")?.attr("data-postid")?.takeIf { it.isNotBlank() }?.let { return it }
            d.selectFirst("link[rel=shortlink]")?.attr("href")?.let {
                Regex("p=(\\d+)").find(it)?.groupValues?.get(1)
            }?.let { return it }
            val scriptsText = d.select("script").joinToString(" ") { it.data() }
            Regex("""post_id['"]?\s*[:=]\s*['"]?(\d{3,})['"]?""").find(scriptsText)?.groupValues?.get(1)?.let { return it }
            return null
        }

        val isSeriesPage = url.contains("/series/") || doc.selectFirst(
            "div.SeasonsList ul li a, div.Seasons--Episodes, div.EpisodesList a, singlesection.Series--Section a"
        ) != null
        val seriesTitleFromSection = doc.selectFirst("singlesection.Series--Section h2")?.text()
            ?.replace("حلقات ", "")
            ?.trim()
            ?.ifBlank { null }

        var rawTitle = if (isSeriesPage && !seriesTitleFromSection.isNullOrBlank()) {
            seriesTitleFromSection
        } else {
            doc.selectFirst("div.Title--Content--Single-begin > h1")?.ownText()
                ?.trimEnd('(', ' ', ')')?.trim()
        }

        if (rawTitle.isNullOrBlank()) {
            rawTitle = doc.selectFirst("meta[property='og:title']")?.attr("content")?.trim()
                ?.replace(" - وي سيما WECIMA ماي سيما MYCIMA", "")
                ?.replace(" - ماي سيما", "")
        }
        if (rawTitle.isNullOrBlank()) {
            rawTitle = doc.title().takeIf { !it.contains("Error loading page") && it.isNotBlank() }
        }
        if (rawTitle.isNullOrBlank()) {
            val slug = url.trimEnd('/').substringAfterLast('/')
            rawTitle = try {
                URLDecoder.decode(slug, "UTF-8").replace("-", " ")
            } catch (_: Exception) {
                slug.replace("-", " ")
            }
        }

        val finalTitle = rawTitle.replace(Regex("""\s+"""), " ").trim()

        val poster = getPosterFromStyle(doc.selectFirst("wecima.separated--top"))
            ?: doc.selectFirst("meta[property='og:image']")?.attr("content")?.ifBlank { null }

        val year = doc.selectFirst("div.Title--Content--Single-begin h1 a")?.text()
            ?.trim()?.toIntOrNull()
            ?: extractNumbers(doc.selectFirst("div.Title--Content--Single-begin h1")?.text())
            ?: Regex("""\b(19\d\d|20\d\d)\b""").find(url)?.groupValues?.get(1)?.toIntOrNull()

        val plot = doc.selectFirst("div.StoryMovieContent")?.text()?.trim()?.ifBlank { null }
            ?: doc.selectFirst("div.AsideContext p, div.AsideContext div")?.text()?.trim()?.ifBlank { null }
            ?: doc.selectFirst("div.PostItemContent")?.text()?.trim()?.ifBlank { null }
            ?: doc.selectFirst("meta[property='og:description']")?.attr("content")?.trim()?.ifBlank { null }

        val tags = doc.select("ul.Terms--Content--Single-begin li:has(span:contains(النوع)) p a")
            .map { it.text().trim() }

        val recommendations = doc.select("div.Grid--WecimaPosts div.GridItem")
            .mapNotNull { it.toSearchResult() }

        val seriesUrlFromEpisode = doc
            .selectFirst("singlesection.Series--Section > a, ul.Terms--Content--Single-begin li:contains(المسلسل) a")
            ?.attr("href")

        fun extractEpisodeNumberFromText(text: String?): Int? {
            if (text.isNullOrBlank()) return null
            Regex("""الحلقة\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
            Regex("""\b(\d{1,4})\b""").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
            return null
        }

        fun resolveUrl(base: String, relative: String): String {
            return try {
                URL(URL(base), relative).toString()
            } catch (e: Exception) {
                if (relative.startsWith("http")) relative else currentBase.trimEnd('/') + "/" + relative.trimStart('/')
            }
        }

        fun parseEpisodesFromAnchors(
            anchors: List<Element>,
            seasonLabel: String?,
            seasonNumber: Int?
        ): List<Episode> {
            var counter = 0
            return anchors.mapNotNull { a ->
                val rawHref = a.attr("href").ifBlank { a.attr("data-href") }
                if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.contains("season", ignoreCase = true)) {
                    return@mapNotNull null
                }
                val epHref = resolveUrl(url, rawHref)

                val epTitleRaw = a.selectFirst("episodetitle, .episodetitle")?.text()?.trim()
                    ?: a.attr("title").ifBlank { a.text() }.trim()

                val epNum = extractEpisodeNumberFromText(epTitleRaw) ?: run {
                    counter++
                    counter
                }

                val epName = if (!seasonLabel.isNullOrBlank()) {
                    "$seasonLabel الحلقة $epNum"
                } else {
                    "الحلقة $epNum"
                }

                newEpisode(epHref) {
                    this.name = epName
                    this.season = seasonNumber
                    this.episode = epNum
                    this.posterUrl = poster
                }
            }
        }

        val htmlText = doc.html()
        val ajaxBase = Regex("""var\s+AjaxtURL\s*=\s*"([^"]+)"""")
            .find(htmlText)?.groupValues?.get(1)
            ?: "$currentBase/wp-content/themes/mycima/Ajaxt/"
        val ajaxUrl = "${ajaxBase.trimEnd('/')}/Single/Episodes.php"
        val postId = extractPostId(doc)
        if (isSeriesPage) {
            val allAnchors = doc.select("div.SeasonsList ul li a, .Seasons--Episodes ul li a, div.SeasonsList a")
            val seasonAnchors = allAnchors.filter { a ->
                val text = a.text().trim()
                !text.contains("حلقة") && (text.contains("الموسم") || text.contains("موسم") || a.hasAttr("data-season"))
            }

            val allEpisodes = mutableListOf<Episode>()

            if (seasonAnchors.isEmpty()) {
                val anchors = doc.select("div.EpisodesList a[href], div.Episodes--Seasons--Episodes a[href]")
                allEpisodes.addAll(parseEpisodesFromAnchors(anchors, null, 1))
            } else {
                data class SeasonTask(
                    val id: String,
                    val label: String,
                    val number: Int
                )

                val parsedNums = seasonAnchors.map { parseSeasonNumber(it.text()) }
                val usedNumbers = parsedNums.filterNotNull().toMutableSet()
                var nextMissing = 1
                val resolvedSeasonNums = parsedNums.map { known ->
                    if (known != null) {
                        known
                    } else {
                        while (usedNumbers.contains(nextMissing)) nextMissing++
                        val assigned = nextMissing
                        usedNumbers.add(assigned)
                        nextMissing++
                        assigned
                    }
                }

                val pendingTasks = mutableListOf<SeasonTask>()
                val activeBox = doc.select("div.EpisodesList a[href], div.Episodes--Seasons--Episodes a[href]")

                seasonAnchors.forEachIndexed { idx, seasonEl ->
                    val seasonNumber = resolvedSeasonNums[idx]
                    val rawSeasonText = seasonEl.text().trim()
                    val seasonLabel = rawSeasonText
                        .replace(Regex("\\s*(مترجم|مدبلج).*"), "")
                        .trim()
                        .ifBlank { "الموسم $seasonNumber" }

                    val seasonId = seasonEl.attr("data-season").ifBlank { seasonEl.attr("data-season-id") }
                    val isActiveSeason = seasonEl.parent()?.hasClass("active") == true || seasonEl.hasClass("active")

                    if (isActiveSeason && activeBox.isNotEmpty()) {
                        val inPageEpisodes = parseEpisodesFromAnchors(activeBox, seasonLabel, seasonNumber)
                        if (inPageEpisodes.isNotEmpty()) {
                            allEpisodes.addAll(inPageEpisodes)
                            return@forEachIndexed
                        }
                    }

                    if (seasonId.isNotBlank()) {
                        pendingTasks.add(SeasonTask(seasonId, seasonLabel, seasonNumber))
                    }
                }

                suspend fun fetchStaggered(tasks: List<SeasonTask>): Pair<List<Episode>, List<SeasonTask>> {
                    val failed = mutableListOf<SeasonTask>()
                    val fetched = coroutineScope {
                        tasks.mapIndexed { index, task ->
                            if (index > 0) {
                                kotlinx.coroutines.delay(REQUEST_DELAY)
                            }
                            async(Dispatchers.IO) {
                                try {
                                    if (!postId.isNullOrBlank()) {
                                        val seasonDoc = smartPost(
                                            ajaxUrl,
                                            data = mapOf("season" to task.id, "post_id" to postId),
                                            referer = currentBase,
                                            timeoutSeconds = 12L
                                        )
                                        val anchors = seasonDoc.select("a[href]")
                                        val eps = parseEpisodesFromAnchors(anchors, task.label, task.number)
                                        if (eps.isNotEmpty()) {
                                            return@async Pair(eps, null)
                                        }
                                    }
                                } catch (_: Exception) {}
                                Pair(emptyList<Episode>(), task)
                            }
                        }.awaitAll()
                    }

                    val successEps = mutableListOf<Episode>()
                    fetched.forEach { (eps, failTask) ->
                        if (eps.isNotEmpty()) {
                            successEps.addAll(eps)
                        } else if (failTask != null) {
                            failed.add(failTask)
                        }
                    }
                    return Pair(successEps, failed)
                }

                var (stageEps, failedTasks) = fetchStaggered(pendingTasks)
                allEpisodes.addAll(stageEps)

                var retryCount = 1
                while (failedTasks.isNotEmpty() && retryCount <= MAX_AJAX_RETRIES) {
                    kotlinx.coroutines.delay(800L)
                    val (retryEps, stillFailed) = fetchStaggered(failedTasks)
                    allEpisodes.addAll(retryEps)
                    failedTasks = stillFailed
                    retryCount++
                }
            }

            val distinctEpisodes = allEpisodes.distinctBy { it.data }
                .sortedWith(compareBy({ it.season }, { it.episode }))

            val seriesPageUrl = seriesUrlFromEpisode?.let { resolveUrl(url, it) } ?: url
            return newTvSeriesLoadResponse(finalTitle, seriesPageUrl, TvType.TvSeries, distinctEpisodes) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.recommendations = recommendations
            }
        } else if (!seriesUrlFromEpisode.isNullOrBlank()) {
            return load(resolveUrl(url, seriesUrlFromEpisode))
        } else {
            var movieWatchUrl = url
            val hasServersInPage = doc.selectFirst("ul#watch li[data-watch], ul.List--Download--Wecima--Single li a[href]") != null
            if (!hasServersInPage && !postId.isNullOrBlank()) {
                for (retry in 1..15) {
                    try {
                        val ajaxDoc = smartPost(
                            ajaxUrl,
                            data = mapOf("post_id" to postId),
                            referer = currentBase,
                            timeoutSeconds = 12L
                        )
                        val ajaxWatchLink = ajaxDoc.selectFirst("ul#watch li[data-watch], a[href]")?.attr("href")
                        if (!ajaxWatchLink.isNullOrBlank()) {
                            movieWatchUrl = resolveUrl(url, ajaxWatchLink)
                            break
                        }
                    } catch (_: Exception) {}
                    kotlinx.coroutines.delay(600L)
                }
            }

            return newMovieLoadResponse(finalTitle, url, TvType.Movie, movieWatchUrl) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.recommendations = recommendations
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
