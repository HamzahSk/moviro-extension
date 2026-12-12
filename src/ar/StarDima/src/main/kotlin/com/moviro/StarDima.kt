@file:Suppress("DEPRECATION", "DEPRECATION_ERROR", "NewApi")

package com.moviro

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

import com.moviro.lib.stardima.StarDimaPlayback

class StarDima : MainAPI() {
    override var mainUrl = "https://www.stardima.com"

    override var name = "StarDima"

    override val hasMainPage = true

    override var lang = "ar"

    override val supportedTypes = setOf(TvType.Anime, TvType.TvSeries, TvType.Movie)

    private fun ajaxHdrs(referer: String = "$mainUrl/") = playback.hdrs(referer) + mapOf(
        "X-Requested-With" to "XMLHttpRequest",
        "Accept"           to "application/json, */*; q=0.01"
    )

    override val mainPage = mainPageOf(
        ""           to "الرئيسية",
        "newrelases" to "المضاف حديثاً",
        "mosalsalat" to "مسلسلات",
        "aflam"      to "أفلام"
    )

    private fun isMovie(url: String)  = url.contains("/movie/")

    private fun isTvShow(url: String) = url.contains("/tvshow/")

    private fun normalizeContentUrl(rawUrl: String): String {
        var url = rawUrl.substringBefore("#").substringBefore("?").trim().trimEnd('/')
        // Search pages often expose episode/play links; normalize back to the parent show/movie page.
        if ((url.contains("/tvshow/") || url.contains("/movie/")) && url.contains("/play/")) {
            url = url.substringBefore("/play/").trimEnd('/')
        }
        return url
    }

    /** Safe og:title, never returns login/modal text */

    private fun pageTitle(doc: Document): String {
        val og = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
        if (!og.isNullOrBlank()
            && !og.contains("تسجيل")
            && !og.contains("ستارديما | STARDIMA")) return og
        return doc.title().trim()
            .substringBefore(" - ستارديما")
            .substringBefore(" | ستارديما")
            .substringBefore(" - STARDIMA")
            .substringBefore(" | STARDIMA")
            .trim()
            .ifBlank { "StarDima" }
    }

    // ─── parseCards ───────────────────────────────────────────────────────────

    /**
     * Extracts show/movie cards from any stardima page.
     * Strategy: find every anchor whose href is a /tvshow/ or /movie/ URL,
     * then try multiple strategies to get the title.
     */

    private fun parseCards(doc: Document): List<SearchResponse> {
        val results = mutableListOf<SearchResponse>()
        val seen    = mutableSetOf<String>()

        for (a in doc.select("a[href]")) {
            val href = normalizeContentUrl(a.attr("abs:href"))
            if (href.isBlank() || !href.startsWith(mainUrl)) continue
            if (!isTvShow(href) && !isMovie(href)) continue
            if (!seen.add(href))                    continue

            var title : String? = null
            var poster: String? = null

            // 1. title attribute on the link itself
            val attrTitle = a.attr("title").trim()
            if (attrTitle.isNotBlank()) title = attrTitle

            // 2. Inside the anchor: img alt → poster
            val imgInside = a.selectFirst("img")
            if (imgInside != null) {
                if (title == null) {
                    val alt = imgInside.attr("alt").trim()
                    if (alt.isNotBlank()) title = alt
                }
                if (poster == null) {
                    poster = imgInside.attr("abs:src").ifBlank { null }
                        ?: imgInside.attr("abs:data-src").ifBlank { null }
                        ?: imgInside.attr("data-src").ifBlank { null }
                }
            }

            // 3. Walk up the DOM (up to 8 levels) searching for title/name elements
            if (title == null || poster == null) {
                var el: Element? = a.parent()
                var depth = 0
                while (el != null && depth < 8) {
                    // Title selectors in priority order
                    if (title == null) {
                        title = el.selectFirst(
                            ".st-title, .title, .name, [class*=title], [class*=name], h2, h3, h4"
                        )?.text()?.trim()?.ifBlank { null }
                    }
                    // Poster: any img we haven't grabbed yet
                    if (poster == null) {
                        val img = el.selectFirst("img[src], img[data-src]")
                        if (img != null) {
                            poster = img.attr("abs:src").ifBlank { null }
                                ?: img.attr("abs:data-src").ifBlank { null }
                                ?: img.attr("data-src").ifBlank { null }
                        }
                    }
                    if (title != null && poster != null) break
                    el = el.parent()
                    depth++
                }
            }

            // 4. Previous siblings
            if (title == null) {
                var sib = a.previousElementSibling()
                while (sib != null) {
                    val tag = sib.tagName()
                    if (tag in listOf("h2", "h3", "h4") && sib.text().isNotBlank()) {
                        title = sib.text().trim(); break
                    }
                    val t = sib.selectFirst(".st-title, .title, .name, [class*=title]")
                        ?.text()?.trim()?.ifBlank { null }
                    if (t != null) { title = t; break }
                    sib = sib.previousElementSibling()
                }
            }

            // 5. Fallback: link own text (if not a "watch" button)
            if (title == null) {
                val txt = a.text().trim()
                if (txt.isNotBlank() && !txt.contains("شاهد") && !txt.contains("Watch")) title = txt
            }

            val cleanTitle = title?.replace(Regex("\\s+"), " ")?.trim()
            if (cleanTitle.isNullOrBlank()) continue

            val type = when {
                isMovie(href)  -> TvType.Movie
                isTvShow(href) -> TvType.TvSeries
                else           -> TvType.Anime
            }
            results.add(newAnimeSearchResponse(cleanTitle, href, type) {
                posterUrl = poster
            })
        }
        return results
    }

    // ─── main/search ──────────────────────────────────────────────────────────

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val key = request.data
        val url = when {
            key.isBlank() -> mainUrl
            page == 1     -> "$mainUrl/$key"
            else          -> "$mainUrl/$key?page=$page"
        }
        val doc = try {
            app.get(url, headers = playback.hdrs()).document
        } catch (t: Throwable) {

            return newHomePageResponse(request.name, emptyList())
        }
        val items  = parseCards(doc)
        val hasMore = key.isNotBlank() && items.isNotEmpty() && page < 50
        return newHomePageResponse(request.name, items, hasNext = hasMore)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim().ifBlank { return emptyList() }
        return try {
            // Site currently uses ?query=... ; keep ?q=... fallback for older deployments.
            val primary = app.get(
                "$mainUrl/search",
                params  = mapOf("query" to q),
                headers = playback.hdrs()
            ).document
            val first = parseCards(primary)
            if (first.isNotEmpty()) return first

            val fallback = app.get(
                "$mainUrl/search",
                params  = mapOf("q" to q),
                headers = playback.hdrs()
            ).document
            parseCards(fallback)
        } catch (t: Throwable) {

            emptyList()
        }
    }

    // ─── Season ID extraction ─────────────────────────────────────────────────

    /**
     * Returns ALL season IDs found on a player page, in order.
     * Confirmed live selectors (2026-03):
     *   - ul#episodes-list-container[data-initial-season-id]  → primary season
     *   - a.season-item[data-season-id]                       → other seasons
     * Generic fallbacks retained for resilience.
     */

    private fun extractAllSeasonIds(doc: Document): List<String> {
        val ids  = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        // 1. CONFIRMED: ul#episodes-list-container data-initial-season-id
        doc.selectFirst("ul#episodes-list-container[data-initial-season-id]")
            ?.attr("data-initial-season-id")?.trim()
            ?.takeIf { it.isNotBlank() && seen.add(it) }
            ?.let { ids.add(it) }

        // 2. CONFIRMED: a.season-item[data-season-id]
        for (el in doc.select("a.season-item[data-season-id]")) {
            val sid = el.attr("data-season-id").trim()
            if (sid.isNotBlank() && seen.add(sid)) ids.add(sid)
        }

        // 3. Generic fallback: any [data-initial-season-id]
        doc.selectFirst("[data-initial-season-id]")
            ?.attr("data-initial-season-id")?.trim()
            ?.takeIf { it.isNotBlank() && seen.add(it) }
            ?.let { ids.add(it) }

        // 4. Generic fallback: any [data-season-id]
        for (el in doc.select("[data-season-id]")) {
            val sid = el.attr("data-season-id").trim()
            if (sid.isNotBlank() && seen.add(sid)) ids.add(sid)
        }

        // 5. Scan entire HTML for /series/season/{id} patterns
        val htmlText = doc.html()
        val seasonUrlPattern = Regex("""/series/season/(\d+)""")
        for (m in seasonUrlPattern.findAll(htmlText)) {
            val sid = m.groupValues[1]
            if (seen.add(sid)) ids.add(sid)
        }

        // 6. JS variable patterns
        val jsPatterns = listOf(
            Regex("""['"_]?season[_\-]?[Ii]d['"]?\s*[:=]\s*['"]?(\d+)"""),
            Regex("""currentSeason\s*[:=]\s*['"]?(\d+)"""),
            Regex("""activeSeason\s*[:=]\s*['"]?(\d+)""")
        )
        for (script in doc.select("script")) {
            val src = script.html()
            for (pat in jsPatterns) {
                for (m in pat.findAll(src)) {
                    val sid = m.groupValues[1]
                    if (sid.isNotBlank() && sid.length <= 10 && seen.add(sid)) ids.add(sid)
                }
            }
        }

        return ids
    }

    // ─── fetch episodes from /series/season/{id} API ──────────────────────────

    private suspend fun fetchSeasonEpisodes(seasonId: String, showPoster: String?): List<Episode> {
        return try {
            val text = app.get(
                "$mainUrl/series/season/$seasonId",
                headers = ajaxHdrs("$mainUrl/")
            ).text

            if (!text.trimStart().startsWith("{") && !text.trimStart().startsWith("["))
                return emptyList()

            val json = org.json.JSONObject(text)
            val arr  = json.optJSONArray("episodes") ?: return emptyList()
            data class RawEpisode(val watchUrl: String, val title: String, val parsedNum: Int?, val idx: Int)
            val numRegex = Regex("""(\d{1,4})\s*$""")

            val raw = (0 until arr.length()).mapNotNull { i ->
                val ep = arr.getJSONObject(i)
                val watchUrl = ep.optString("watch_url", "").trim()
                if (watchUrl.isBlank()) return@mapNotNull null
                val title = ep.optString("title", "الحلقة ${i + 1}").trim().ifBlank { "الحلقة ${i + 1}" }
                val titleNum = numRegex.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val apiNum = ep.optInt("episode_number", -1).takeIf { it > 0 }
                RawEpisode(watchUrl, title, titleNum ?: apiNum, i)
            }.sortedWith(compareBy<RawEpisode>({ it.parsedNum ?: Int.MAX_VALUE }, { it.idx }))

            raw.mapIndexed { index, ep ->
                val displayNum = index + 1
                newEpisode(ep.watchUrl) {
                    name      = ep.title
                    episode   = displayNum // keep unique/continuous numbering to avoid Cloudstream collapsing
                    season    = 1  // override per-season below when needed
                    posterUrl = showPoster
                }
            }
        } catch (t: Throwable) {

            emptyList()
        }
    }

    // ─── HTML fallback for episodes ───────────────────────────────────────────

    private fun extractEpisodesFromHtml(doc: Document, poster: String?): List<Episode> {
        val episodes = mutableListOf<Episode>()
        val seen     = mutableSetOf<String>()
        var counter  = 1

        val links = doc.select("a[href*=/play/], a[href*=/episode/]").distinct()
        for (a in links) {
            val href = a.attr("abs:href").trim()
            if (href.isBlank() || !seen.add(href)) continue
            if (href.contains("modal") || href.contains("login") || href.contains("signup")) continue

            val rawText = a.text().trim()
            val epName = if (rawText.isNotBlank()
                && !rawText.contains("تشغيل")
                && !rawText.contains("play", ignoreCase = true)
                && rawText.length > 2) rawText else "الحلقة $counter"

            val epPoster = a.selectFirst("img")?.attr("abs:src")?.ifBlank { null }
                ?: a.selectFirst("img")?.attr("data-src")?.ifBlank { null }

            episodes.add(newEpisode(href) {
                name      = epName
                episode   = counter
                posterUrl = epPoster ?: poster
            })
            counter++
        }
        return episodes
    }

    // ─── load ─────────────────────────────────────────────────────────────────

    override suspend fun load(url: String): LoadResponse? {
        return try {
            val doc    = app.get(url, headers = playback.hdrs()).document
            val title  = pageTitle(doc)
            val plot   = doc.selectFirst("meta[property=og:description], meta[name=description]")
                ?.attr("content")?.trim()
            val poster = doc.selectFirst("meta[property=og:image]")
                ?.attr("content")?.ifBlank { null }

            when {
                isMovie(url) -> {
                    val playLink = doc.select("a[href*=/play/]").firstOrNull()
                        ?.attr("abs:href") ?: url
                    newMovieLoadResponse(title, url, TvType.Movie, playLink) {
                        this.posterUrl = poster
                        this.plot      = plot
                    }
                }
                isTvShow(url) -> {
                    val allEpisodes = mutableListOf<Episode>()

                    // CONFIRMED FIX: Season IDs only exist on the PLAYER page, not the show home page.
                    // Strategy: find the first /play/ link from the show page, fetch that player page,
                    // then extract season IDs from it using confirmed selectors.
                    val firstPlayUrl = doc.select("a[href*=/play/]").firstOrNull()
                        ?.attr("abs:href")?.trim()

                    val playerDoc = if (!firstPlayUrl.isNullOrBlank()) {
                        try {
                            app.get(firstPlayUrl, headers = playback.hdrs()).document
                        } catch (e: Throwable) {

                            doc
                        }
                    } else doc

                    val seasonIds = extractAllSeasonIds(playerDoc)

                    if (seasonIds.isNotEmpty()) {
                        for ((idx, sid) in seasonIds.withIndex()) {
                            val eps = fetchSeasonEpisodes(sid, poster)

                            for (ep in eps) {
                                allEpisodes.add(newEpisode(ep.data) {
                                    name      = ep.name
                                    episode   = ep.episode
                                    season    = idx + 1
                                    posterUrl = ep.posterUrl
                                })
                            }
                        }
                    }

                    // HTML fallback: scrape episode links from the player page
                    if (allEpisodes.isEmpty()) {

                        allEpisodes.addAll(extractEpisodesFromHtml(playerDoc, poster))
                    }

                    // Last resort: at least add the one play link we found
                    if (allEpisodes.isEmpty() && !firstPlayUrl.isNullOrBlank()) {

                        allEpisodes.add(newEpisode(firstPlayUrl) {
                            name      = "الحلقة 1"
                            episode   = 1
                            season    = 1
                            posterUrl = poster
                        })
                    }

                    if (allEpisodes.isEmpty()) {

                        return null
                    }

                    newTvSeriesLoadResponse(title, url, TvType.TvSeries, allEpisodes) {
                        this.posterUrl = poster
                        this.plot      = plot
                    }
                }
                else -> null
            }
        } catch (t: Throwable) {

            null
        }
    }

    // ─── loadLinks ────────────────────────────────────────────────────────────

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.resolve(data, isCasting, subtitleCallback, callback)

    private val playback by lazy { StarDimaPlayback({ mainUrl }, { name }) }

}
