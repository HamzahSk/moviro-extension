package com.moviro

import com.moviro.lib.hydrax.HydraxResolver

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.JsonAsString
import org.json.JSONObject
import org.jsoup.nodes.Element

class LK21 : MainAPI() {
    override var mainUrl = "https://tv13.lk21official.cc/"
    override var name = "LK21"
    override val hasMainPage = true
    override var lang = "id"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Movie)

    private val movieUrl = "https://tv13.lk21official.cc"
    private val seriesUrl = "https://tv1.nontondrama.vip"

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
        "Referer" to "$seriesUrl/"
    )

    override val mainPage = mainPageOf(
        "$movieUrl/latest" to "Film Terbaru",
        "$movieUrl/populer" to "Film Populer",
        "$movieUrl/top-movie-today" to "Top Movies / Box Office",
        "$movieUrl/rating" to "Film Rating Tertinggi",
        "$movieUrl/genre/action" to "Action",
        "$movieUrl/genre/adventure" to "Adventure",
        "$movieUrl/genre/animation" to "Animation",
        "$movieUrl/genre/comedy" to "Comedy",
        "$movieUrl/genre/crime" to "Crime",
        "$movieUrl/genre/drama" to "Drama",
        "$movieUrl/genre/fantasy" to "Fantasy",
        "$movieUrl/genre/horror" to "Horror",
        "$movieUrl/genre/mystery" to "Mystery",
        "$movieUrl/genre/romance" to "Romance",
        "$movieUrl/genre/sci-fi" to "Sci-Fi",
        "$movieUrl/genre/thriller" to "Thriller",
        "$movieUrl/genre/war" to "War",
        "$seriesUrl/latest" to "Series Terbaru",
        "$seriesUrl/populer" to "Series Populer",
        "$seriesUrl/series/ongoing" to "Series Ongoing",
        "$seriesUrl/series/complete" to "Series Komplit",
        "$seriesUrl/series/asian" to "Drama Asia",
        "$seriesUrl/series/west" to "West Series"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = request.data.trimEnd('/')
        val url = if (page <= 1) {
            "$base/"
        } else {
            val path = base.substringBefore('?')
            val query = base.substringAfter('?', "")
            "${path.trimEnd('/')}/page/$page/" + if (query.isNotBlank()) "?$query" else ""
        }

        val isMovieReq = request.data.contains("lk21official")
        val reqHeaders = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
            "Referer" to if (isMovieReq) "$movieUrl/" else "$seriesUrl/"
        )

        val doc = app.get(url, headers = reqHeaders).document
        val cards = catalogCards(doc)
        val items = cards.mapNotNull { toSearchResponse(it, isMovieReq) }
            .distinctBy { it.url }
        val hasNext = items.isNotEmpty() && hasNextPage(doc)
        return newHomePageResponse(request.name, items, hasNext = hasNext)
    }

    /** Prefer semantic article cards, but accept common card wrappers used by site redesigns. */
    private fun catalogCards(doc: org.jsoup.nodes.Document): List<Element> {
        val articles = doc.select("article[itemscope], article")
        if (articles.isNotEmpty()) return articles.toList()
        return doc.select(".movie-item, .film-item, .poster-item, .item")
            .filter { it.selectFirst("a[href]") != null }
    }

    private fun hasNextPage(doc: org.jsoup.nodes.Document): Boolean {
        val nextLinks = doc.select(
            "a[rel=next], .pagination a.next, .pagination .next a, " +
                "nav.pagination a.next, .page-numbers.next, a.next.page-numbers, " +
                ".pagination a:contains(Next), .pagination a:contains(Older), " +
                ".pagination a:contains(›), .pagination a:contains(»), " +
                "nav a[aria-label*=Next], nav a[title*=Next]"
        )
        return nextLinks.any { link ->
            val href = link.attr("href").trim()
            val disabled = link.hasClass("disabled") ||
                link.parent()?.hasClass("disabled") == true ||
                link.parent()?.hasClass("current") == true
            href.isNotBlank() && !href.startsWith("#") && !disabled
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$seriesUrl/search?s=${query.trim().replace(" ", "+")}"
        val doc = app.get(searchUrl, headers = defaultHeaders).document
        val body = doc.selectFirst("body")
        val apiBase = body?.attr("data-search_url")?.ifBlank { null } ?: "https://gudangvape.com/"
        val thumbBase = body?.attr("data-thumbnail_url")?.ifBlank { null } ?: "https://poster.assetsy.de/wp-content/uploads/"

        val encodedQuery = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val apiUrl = "${apiBase.trimEnd('/')}/search.php?s=$encodedQuery&page=1"

        val apiRes = try {
            app.get(
                apiUrl,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
                    "Referer" to "$seriesUrl/",
                    "Origin" to seriesUrl
                )
            ).text
        } catch (_: Exception) {
            null
        }

        if (!apiRes.isNullOrBlank()) {
            val json = try { JSONObject(apiRes) } catch (_: Exception) { null }
            val data = json?.optJSONArray("data")
            if (data != null && data.length() > 0) {
                val results = mutableListOf<SearchResponse>()
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val slug = item.optString("slug").trim().removePrefix("/")
                    if (slug.isBlank()) continue

                    val typeStr = item.optString("type").lowercase()
                    val isSeries = typeStr == "series"
                    val href = if (isSeries) "$seriesUrl/$slug" else "$movieUrl/$slug"

                    val rawTitle = item.optString("title").ifBlank { slug }
                    val title = rawTitle.replace(Regex("""\(\d{4}\).*$"""), "").trim().ifBlank { rawTitle }
                    val posterPath = item.optString("poster")
                    val posterUrl = if (posterPath.isNotBlank()) {
                        if (posterPath.startsWith("http")) posterPath else "${thumbBase.trimEnd('/')}/$posterPath"
                    } else null
                    val year = item.optInt("year").takeIf { it > 0 }
                    val rating = item.optDouble("rating").takeIf { !it.isNaN() && it > 0.0 }

                    if (isSeries) {
                        results.add(newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                            this.posterUrl = posterUrl
                            this.year = year
                            rating?.let { this.score = Score.from10(it) }
                        })
                    } else {
                        results.add(newMovieSearchResponse(title, href, TvType.Movie) {
                            this.posterUrl = posterUrl
                            this.year = year
                            rating?.let { this.score = Score.from10(it) }
                        })
                    }
                }
                if (results.isNotEmpty()) {
                    return results
                }
            }
        }

        return catalogCards(doc).mapNotNull { toSearchResponse(it) }.distinctBy { it.url }
    }

    private fun toSearchResponse(element: Element, forceMovie: Boolean? = null): SearchResponse? {
        val link = element.selectFirst("figure a[itemprop=url], a[itemprop=url], figure a, a") ?: return null
        val rawHref = link.attr("href").trim()
        if (rawHref.isBlank() || rawHref.startsWith("#")) return null

        val isSeries = when (forceMovie) {
            true -> false
            false -> true
            null -> element.selectFirst("span.episode") != null || rawHref.contains("nontondrama") || (!rawHref.contains("lk21official") && element.selectFirst(".duration:contains(S.)") != null)
        }

        val base = if (isSeries) seriesUrl else movieUrl
        val href = if (rawHref.startsWith("http")) rawHref else "$base/${rawHref.removePrefix("/")}"

        val title = element.selectFirst("h3.poster-title, [itemprop=name], h3")?.text()?.trim()
            ?: link.attr("title")
                .replace(Regex("^(?:Nonton movie|Nonton|Streaming)\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*streaming gratis$", RegexOption.IGNORE_CASE), "")
                .trim()
        if (title.isBlank()) return null

        val poster = element.selectFirst("picture source[srcset]")?.attr("srcset")
            ?.substringBefore(',')?.trim()?.substringBefore(' ')
            ?: element.selectFirst("img[itemprop=image], img")?.let { img ->
                img.attr("src").ifBlank {
                    img.attr("data-src").ifBlank {
                        img.attr("data-lazy-src").ifBlank { img.attr("data-original") }
                    }
                }
            }
        val score = element.selectFirst("span[itemprop=ratingValue]")?.text()?.toDoubleOrNull()
        val year = element.selectFirst("span.year, [itemprop=datePublished]")?.text()?.trim()?.toIntOrNull()

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.year = year
                score?.let { this.score = Score.from10(it) }
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = poster
                this.year = year
                score?.let { this.score = Score.from10(it) }
            }
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val isMovieUrl = url.contains("lk21official")
        val reqHeaders = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
            "Referer" to if (isMovieUrl) "$movieUrl/" else "$seriesUrl/"
        )

        val doc = app.get(url, headers = reqHeaders).document

        val historyJson = try {
            doc.selectFirst("script#watch-history-data")?.data()?.let { JSONObject(it) }
        } catch (_: Exception) {
            null
        }

        val rawTitle = historyJson?.optString("title")?.ifBlank { null }
            ?: doc.selectFirst("h1.entry-title, h1")?.text()?.trim()
            ?: "LK21"

        val title = rawTitle
            .replace(Regex("^(?:Lk21\\s*|Nonton\\s*)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*Sub Indo.*$", RegexOption.IGNORE_CASE), "")
            .trim()

        val poster = historyJson?.optString("poster")?.ifBlank { null }
            ?: doc.selectFirst("meta[property='og:image']")?.attr("content")
            ?: doc.selectFirst("figure.poster img, picture img, figure img, .poster img")?.let { img ->
                img.attr("src").ifBlank {
                    img.attr("data-src").ifBlank { img.attr("data-lazy-src").ifBlank { img.attr("data-original") } }
                }
            }
        val backdrop = historyJson?.optString("backdrop")?.ifBlank { null }
            ?: doc.selectFirst("meta[property='og:image:secure_url'], meta[property='og:image']")
                ?.attr("content")?.ifBlank { null }
            ?: doc.selectFirst(".backdrop img, .cover img, [data-backdrop]")?.let { image ->
                image.attr("data-backdrop").ifBlank { image.attr("src").ifBlank { image.attr("data-src") } }
            }

        val plot = historyJson?.optString("overview")?.ifBlank { null }
            ?: historyJson?.optString("description")?.ifBlank { null }
            ?: doc.selectFirst("div.synopsis, [itemprop=description]")?.text()?.trim()?.ifBlank { null }
            ?: doc.selectFirst("meta[property='og:description']")?.attr("content")?.ifBlank { null }

        val releaseText = findDetailValue(doc, "Release", "Released", "Release Date", "Tanggal Rilis")
        val year = historyJson?.optInt("year")?.takeIf { it > 0 }
            ?: doc.selectFirst("span.year")?.text()?.trim()?.toIntOrNull()
            ?: Regex("""(\d{4})""").find(releaseText.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
            ?: doc.selectFirst("div.detail p:contains(Release)")?.text()?.let {
                Regex("""(\d{4})""").find(it)?.groupValues?.get(1)?.toIntOrNull()
            }

        val tags = doc.select("main a[href*='/genre/'], .meta-info a[href*='/genre/'], a[rel=tag]")
            .map { it.text().trim() }.filter { it.isNotBlank() }.distinct()
        val score = historyJson?.optDouble("rating")?.takeIf { !it.isNaN() && it > 0.0 }
            ?: doc.selectFirst("[itemprop=ratingValue]")?.text()?.toDoubleOrNull()
        val durationText = findDetailValue(doc, "Duration", "Runtime", "Durasi", "Length")
            ?: doc.selectFirst("time[itemprop=duration], [itemprop=duration], .duration, .runtime")?.let {
                it.attr("datetime").ifBlank { it.attr("content").ifBlank { it.text().trim() } }
            }
        val duration = parseDurationMinutes(durationText)
        val country = findDetailValue(doc, "Country", "Countries", "Negara")
        val director = findDetailValue(doc, "Director", "Sutradara")
        val language = findDetailValue(doc, "Language", "Audio", "Bahasa")
        val quality = findDetailValue(doc, "Quality", "Kualitas")
        val status = findDetailValue(doc, "Status", "Status Series")
        val castText = findDetailValue(doc, "Cast", "Casts", "Stars", "Pemeran", "Aktor")
        val actors = extractActors(doc, castText)
        val metadataLines = buildList {
            releaseText?.let { add("Rilis: $it") }
            duration?.let { add("Durasi: $it menit") } ?: durationText?.let { add("Durasi: $it") }
            country?.let { add("Negara: $it") }
            language?.let { add("Bahasa: $it") }
            quality?.let { add("Kualitas: $it") }
            director?.let { add("Sutradara: $it") }
            castText?.let { add("Pemeran: $it") }
            if (tags.isNotEmpty()) add("Genre: ${tags.joinToString(", ")}")
            score?.let { add("Rating: $it/10") }
        }.distinct()
        val detailedPlot = listOfNotNull(
            plot?.takeIf { it.isNotBlank() },
            metadataLines.takeIf { it.isNotEmpty() }?.joinToString("\n")
        ).joinToString("\n\n").ifBlank { null }
        val recommendations = getRecommendations(doc, isMovieUrl, url)

        val seasonDataStr = doc.selectFirst("script#season-data")?.data()
        val episodes = mutableListOf<Episode>()

        if (!seasonDataStr.isNullOrBlank()) {
            try {
                val seasonsJson = JSONObject(seasonDataStr)
                val seasonKeys = seasonsJson.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: 0 }
                for (sKey in seasonKeys) {
                    val sNum = sKey.toIntOrNull() ?: 1
                    val epArray = seasonsJson.optJSONArray(sKey) ?: continue
                    for (i in 0 until epArray.length()) {
                        val epObj = epArray.optJSONObject(i) ?: continue
                        val epNum = epObj.optInt("episode_no", i + 1)
                        val epSlug = epObj.optString("slug")
                        if (epSlug.isBlank()) continue
                        val epTitle = epObj.optString("title").ifBlank { "S${sNum}E$epNum" }
                        val epUrl = if (epSlug.startsWith("http")) epSlug else "$seriesUrl/$epSlug"
                        episodes.add(newEpisode(epUrl) {
                            this.name = epTitle
                            this.season = sNum
                            this.episode = epNum
                        })
                    }
                }
            } catch (_: Exception) {}
        }

        return if (episodes.isNotEmpty()) {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = detailedPlot
                this.year = year
                this.tags = tags
                this.actors = actors
                status?.let {
                    this.showStatus = when {
                        it.contains("complete", ignoreCase = true) ||
                            it.contains("ended", ignoreCase = true) ||
                            it.contains("selesai", ignoreCase = true) -> ShowStatus.Completed
                        it.contains("ongoing", ignoreCase = true) ||
                            it.contains("airing", ignoreCase = true) -> ShowStatus.Ongoing
                        else -> null
                    }
                }
                this.recommendations = recommendations
                score?.let { this.score = Score.from10(it) }
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = detailedPlot
                this.year = year
                this.tags = tags
                this.actors = actors
                this.duration = duration
                this.recommendations = recommendations
                score?.let { this.score = Score.from10(it) }
            }
        }
    }

    private fun findDetailValue(doc: org.jsoup.nodes.Document, vararg labels: String): String? {
        val labelPattern = labels.joinToString("|") { Regex.escape(it) }
        val rowPattern = Regex("""^\s*(?:$labelPattern)\s*[:：-]\s*(.+)$""", RegexOption.IGNORE_CASE)
        val rows = doc.select(
            ".detail p, .detail li, .details p, .details li, .meta-info p, .meta-info li, " +
                ".movie-info p, .movie-info li, .info p, .info li, dl > div, table tr"
        )
        for (row in rows) {
            val text = row.text().replace(Regex("\\s+"), " ").trim()
            val value = rowPattern.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    private fun parseDurationMinutes(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val value = raw.trim()
        val iso = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?""", RegexOption.IGNORE_CASE).matchEntire(value)
        if (iso != null) {
            val hours = iso.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
            val minutes = iso.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
            return (hours * 60 + minutes).takeIf { it > 0 }
        }
        val parts = Regex("""(?:(\d+)\s*(?:h|hr|hour)s?)?\s*(?:(\d+)\s*(?:m|min|minute)s?)?""", RegexOption.IGNORE_CASE)
            .matchEntire(value) ?: return null
        val hours = parts.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
        val minutes = parts.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
        val total = hours * 60 + minutes
        if (total > 0) return total
        return Regex("""^\s*(\d{2,3})\s*$""").find(value)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun extractActors(doc: org.jsoup.nodes.Document, castText: String?): List<ActorData> {
        val fromMarkup = doc.select(
            "[itemprop=actor], .cast a, .casts a, .actors a, .movie-cast a, a[href*='/actor/'], a[href*='/cast/']"
        ).mapNotNull { element ->
            val name = element.selectFirst("[itemprop=name]")?.text()?.trim()
                ?: element.text().trim().ifBlank { element.attr("title").trim() }
            if (name.isBlank()) return@mapNotNull null
            val image = element.selectFirst("img")?.let { img ->
                img.attr("src").ifBlank { img.attr("data-src") }.ifBlank { img.attr("data-lazy-src") }
            }?.ifBlank { null }?.let { fixUrlNull(it) }
            name to ActorData(Actor(name, image))
        }
        if (fromMarkup.isNotEmpty()) return fromMarkup.distinctBy { it.first }.take(20).map { it.second }
        return castText.orEmpty().split(',', '،', '|').map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(20)
            .map { ActorData(Actor(it)) }
    }

    private fun getRecommendations(
        doc: org.jsoup.nodes.Document,
        isMovie: Boolean,
        currentUrl: String
    ): List<SearchResponse> {
        val sections = doc.select(
            ".related, .related-posts, .related-movies, .related-films, .recommendations, " +
                ".similar, #related, #recommendations, .you-may-like, " +
                "[class*=related], [id*=related], [class*=recommend], [id*=recommend], [class*=similar]"
        )
        val cards = sections.flatMap { section ->
            val cardElements = section.select("article, .movie-item, .film-item, .poster-item, .item")
            when {
                cardElements.isNotEmpty() -> cardElements.toList()
                section.tagName() == "a" && section.hasAttr("href") -> listOf(section)
                else -> section.select("a[href]").toList()
            }
        }
        return cards.mapNotNull { toSearchResponse(it, isMovie) }
            .filter { it.url.trimEnd('/') != currentUrl.trimEnd('/') }
            .distinctBy { it.url }
            .take(20)
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val isMovieData = data.contains("lk21official")
        val reqHeaders = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
            "Referer" to if (isMovieData) "$movieUrl/" else "$seriesUrl/"
        )

        val doc = app.get(data, headers = reqHeaders).document

        val playerElements = doc.select("#player-list li a")
        val playerList = if (playerElements.isNotEmpty()) {
            playerElements.mapNotNull { a ->
                val playerUrl = a.attr("data-url").ifBlank { a.attr("href") }
                if (playerUrl.isNotBlank()) {
                    val name = a.attr("data-server").ifBlank { a.text().trim() }.ifBlank { "Server" }
                    Pair(name, playerUrl)
                } else null
            }
        } else {
            val iframeSrc = doc.selectFirst("iframe#main-player")?.attr("src")
                ?: doc.selectFirst("iframe[src*='videonode']")?.attr("src")
            if (!iframeSrc.isNullOrBlank()) {
                listOf(Pair("Main", iframeSrc))
            } else emptyList()
        }

        // Prioritize Hydrax servers first
        val sortedPlayerList = playerList.sortedByDescending { (name, url) ->
            name.contains("hydrax", ignoreCase = true) || url.contains("hydrax", ignoreCase = true)
        }

        var foundAny = false

        for ((serverName, playerUrl) in sortedPlayerList) {
            try {
                val match = Regex("""/iframe3/([^/]+)/([^/?&]+)""").find(playerUrl)
                if (match != null) {
                    val host = match.groupValues[1]
                    val id = match.groupValues[2]

                    val postRes = app.post(
                        "https://videonode.de/api.php",
                        headers = mapOf(
                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
                            "Content-Type" to "application/x-www-form-urlencoded",
                            "Referer" to playerUrl,
                            "Origin" to "https://videonode.de"
                        ),
                        data = mapOf("host" to host, "id" to id)
                    ).text

                    val embedUrl = try { JSONObject(postRes).optString("embedUrl") } catch (e: Exception) { null }
                    if (!embedUrl.isNullOrBlank()) {
                        if (host.equals("hydrax", ignoreCase = true) || embedUrl.contains("abyssplayer") || embedUrl.contains("playhydrax")) {
                            val hydraxFound = HydraxResolver.resolve(embedUrl, playerUrl, subtitleCallback, callback)
                            if (hydraxFound) {
                                foundAny = true
                            }
                        } else if (embedUrl.contains("playcdn.de")) {
                            val slug = embedUrl.substringAfterLast("/").substringBefore("?")
                            val verifyRes = app.get(
                                "https://playcdn.de/verify/$slug",
                                headers = mapOf(
                                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
                                    "Referer" to embedUrl,
                                    "X-Requested-With" to "XMLHttpRequest"
                                )
                            ).text

                            val fileUrl = try { JSONObject(verifyRes).optString("fileUrl") } catch (e: Exception) { null }
                            if (!fileUrl.isNullOrBlank()) {
                                try {
                                    val m3u8Links = com.lagradost.cloudstream3.utils.M3u8Helper.generateM3u8(
                                        this.name,
                                        fileUrl,
                                        "https://playcdn.de/"
                                    )
                                    if (m3u8Links.isNotEmpty()) {
                                        m3u8Links.forEach { callback(it) }
                                    } else {
                                        callback(
                                            newExtractorLink(
                                                this.name,
                                                "$name ($serverName)",
                                                fileUrl,
                                                type = ExtractorLinkType.M3U8
                                            ) {
                                                this.referer = "https://playcdn.de/"
                                            }
                                        )
                                    }
                                } catch (e: Exception) {
                                    callback(
                                        newExtractorLink(
                                            this.name,
                                            "$name ($serverName)",
                                            fileUrl,
                                            type = ExtractorLinkType.M3U8
                                        ) {
                                            this.referer = "https://playcdn.de/"
                                        }
                                    )
                                }
                                foundAny = true
                            }
                        } else {
                            loadExtractor(embedUrl, playerUrl, subtitleCallback, callback)
                            foundAny = true
                        }
                    }
                } else {
                    loadExtractor(playerUrl, data, subtitleCallback, callback)
                    foundAny = true
                }
            } catch (e: Exception) {
                // Abaikan server bermasalah, lanjutkan ke server berikutnya
            }
        }

        return foundAny
    }
}
