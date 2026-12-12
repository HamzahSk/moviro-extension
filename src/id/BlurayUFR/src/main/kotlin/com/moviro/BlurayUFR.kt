package com.moviro

import com.moviro.lib.hydrax.HydraxResolver

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.JsonAsString
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Element

class BlurayUFR : MainAPI() {
    override var mainUrl = "https://blurayufr.site"
    override var name = "BlurayUFR"
    override val hasMainPage = true
    override var lang = "id"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
        "Referer" to "$mainUrl/"
    )

    override val mainPage = mainPageOf(
        "$mainUrl" to "Film Terbaru",
        "$mainUrl/genre/box-office" to "Box Office",
        "$mainUrl/best-rating" to "Best Rating",
        "$mainUrl/tv" to "TV Series"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = request.data.trimEnd('/')
        val url = if (page <= 1) {
            "$base/"
        } else {
            "$base/page/$page/"
        }

        val doc = app.get(url, headers = headers).document
        val items = doc.select("article.item-infinite, article.item").mapNotNull { toSearchResponse(it) }
        return newHomePageResponse(request.name, items)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$mainUrl/?s=$encoded"
        val doc = app.get(url, headers = headers).document
        return doc.select("article.item-infinite, article.item").mapNotNull { toSearchResponse(it) }
    }

    private fun cleanPoster(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return url.replace(Regex("""-\d+x\d+(?=\.(?:jpg|jpeg|png|webp))""", RegexOption.IGNORE_CASE), "")
    }

    private fun cleanTitle(rawTitle: String): String {
        return rawTitle
            .replace(Regex("""^Permalink to:\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*Sub(?:title)?\s*Indo(?:nesia)?.*$""", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    private fun toSearchResponse(element: Element): SearchResponse? {
        val linkEl = element.selectFirst("h2.entry-title a, .content-thumbnail a, a[href]") ?: return null
        val href = fixUrlNull(linkEl.attr("href")) ?: return null

        val rawTitle = element.selectFirst("h2.entry-title a, h2.entry-title")?.text()?.trim()
            ?.ifBlank { null }
            ?: linkEl.attr("title").trim()
        val title = cleanTitle(rawTitle)
        if (title.isBlank()) return null

        val poster = element.selectFirst(".content-thumbnail img, img")?.let { img ->
            val src = img.attr("src").ifBlank { img.attr("data-src") }
            cleanPoster(fixUrlNull(src))
        }

        val score = element.selectFirst(".gmr-rating-item")?.text()?.trim()?.toDoubleOrNull()
        val year = Regex("""\((\d{4})\)""").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val qualityText = element.selectFirst(".gmr-quality-item a, .gmr-quality-item")?.text()?.trim()

        val isSeries = href.contains("/tv/") || href.contains("/eps/") || element.selectFirst(".gmr-numbeps") != null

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
                if (!qualityText.isNullOrBlank()) {
                    addQuality(qualityText)
                }
            }
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, headers = headers).document

        val rawTitle = doc.selectFirst("h1.entry-title, h1")?.text()?.trim() ?: "BlurayUFR"
        val title = cleanTitle(rawTitle)

        val poster = doc.selectFirst("figure.pull-left img, .gmr-movie-data img")?.let { img ->
            cleanPoster(fixUrlNull(img.attr("src").ifBlank { img.attr("data-src") }))
        } ?: doc.selectFirst("meta[property='og:image']")?.attr("content")?.let { cleanPoster(it) }

        val plot = doc.select(".entry-content p")
            .map { it.text().trim() }
            .firstOrNull { it.isNotBlank() && !it.startsWith("Download ", ignoreCase = true) }
            ?: doc.selectFirst("meta[property='og:description']")?.attr("content")?.trim()

        val score = doc.selectFirst("[itemprop='ratingValue']")?.text()?.trim()?.toDoubleOrNull()

        val year = doc.selectFirst(".gmr-moviedata time, .gmr-moviedata a[href*='/year/']")?.text()?.let {
            Regex("""(\d{4})""").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull()
        } ?: Regex("""\((\d{4})\)""").find(rawTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val tags = doc.select(".gmr-moviedata a[href*='/genre/']")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val recommendations = doc.select("article.item, .gmr-related-post article")
            .mapNotNull { toSearchResponse(it) }

        val episodeElements = doc.select(".gmr-listseries a[href*='/eps/']")
        val isSeries = url.contains("/tv/") || url.contains("/eps/") || episodeElements.isNotEmpty()

        return if (isSeries) {
            val episodes = episodeElements.mapIndexedNotNull { index, epEl ->
                val epUrl = fixUrlNull(epEl.attr("href")) ?: return@mapIndexedNotNull null
                val epName = epEl.text().trim().ifBlank { "Episode ${index + 1}" }

                val sMatch = Regex("""S(\d+)\s*Eps?\s*(\d+)""", RegexOption.IGNORE_CASE).find(epName)
                val eMatch = Regex("""Eps(?:isode)?\s*(\d+)""", RegexOption.IGNORE_CASE).find(epName)
                val urlMatch = Regex("""season-(\d+)-episode-(\d+)""", RegexOption.IGNORE_CASE).find(epUrl)

                val seasonNum = sMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: urlMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: 1
                val epNum = sMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
                    ?: eMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: urlMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
                    ?: (index + 1)

                newEpisode(epUrl) {
                    this.name = epName
                    this.season = seasonNum
                    this.episode = epNum
                }
            }.ifEmpty {
                listOf(
                    newEpisode(url) {
                        this.name = "Episode 1"
                        this.season = 1
                        this.episode = 1
                    }
                )
            }

            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
                score?.let { this.score = Score.from10(it) }
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
                score?.let { this.score = Score.from10(it) }
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = app.get(data, headers = headers).document

        val iframeUrls = mutableSetOf<String>()

        doc.select(".gmr-embed-responsive iframe, iframe[src*='abyss'], iframe[src*='hydrax']").forEach { iframe ->
            val src = iframe.attr("src").ifBlank { iframe.attr("data-src") }
            fixUrlNull(src)?.let { iframeUrls.add(it) }
        }

        val tabLinks = doc.select(".muvipro-player-tabs a[href*='player=']")
            .mapNotNull { fixUrlNull(it.attr("href")) }
            .distinct()

        for (tabUrl in tabLinks) {
            if (tabUrl == data) continue
            try {
                val tabDoc = app.get(tabUrl, headers = headers).document
                tabDoc.select(".gmr-embed-responsive iframe, iframe[src*='abyss'], iframe[src*='hydrax']").forEach { iframe ->
                    val src = iframe.attr("src").ifBlank { iframe.attr("data-src") }
                    fixUrlNull(src)?.let { iframeUrls.add(it) }
                }
            } catch (_: Exception) {
            }
        }

        var foundAny = false
        for (embedUrl in iframeUrls) {
            if (embedUrl.contains("abyssplayer") || embedUrl.contains("hydrax") || embedUrl.contains("abysscdn")) {
                if (HydraxResolver.resolve(embedUrl, data, subtitleCallback, callback)) {
                    foundAny = true
                }
            } else {
                if (loadExtractor(embedUrl, data, subtitleCallback, callback)) {
                    foundAny = true
                }
            }
        }

        return foundAny
    }
}
