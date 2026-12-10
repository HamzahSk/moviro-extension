package com.moviro

import com.moviro.lib.embedded.EmbeddedExtractors

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.getAndUnpack
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Document
import java.net.URLDecoder

class Anichin : MainAPI() {
    override var mainUrl = "https://anichin.moe"
    override var name = "Anichin"
    override val hasMainPage = true
    override var lang = "id"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.TvSeries)

    // Images on anichin.moe are hotlink-protected (403 without a Referer from the site).
    private val imageHeaders get() = mapOf("Referer" to "$mainUrl/")

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Popular Today",
        "$mainUrl/" to "Latest Release",
    )

    private fun parseItems(doc: Document, selector: String): List<SearchResponse> {
        return doc.select(selector).mapNotNull { item ->
            val a = item.selectFirst(".bsx > a") ?: return@mapNotNull null
            val href = fixUrl(a.attr("href"))
            val poster = item.selectFirst(".limit img")?.let { img ->
                img.attr("data-src").ifBlank { null } ?: img.attr("src").ifBlank { null }
            }?.let { fixUrl(it) }

            val type = item.selectFirst(".typez")?.text()?.trim()
            val tvType = when (type) {
                "Movie" -> TvType.AnimeMovie
                else -> TvType.Anime
            }

            val title = item.selectFirst(".tt")?.ownText()?.trim()?.ifBlank { null }
                ?: item.selectFirst(".tt h2")?.text()?.trim()?.ifBlank { null }
                ?: return@mapNotNull null

            val epText = item.selectFirst(".bt .epx")?.text()?.trim()
            val epNum = Regex("""(\d+)""").find(epText ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()

            newAnimeSearchResponse(title, href, tvType) {
                this.posterUrl = poster
                this.posterHeaders = imageHeaders
                addSub(epNum)
            }
        }.distinctBy { it.url }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.name == "Popular Today") {
            val doc = app.get(mainUrl).document
            val items = parseItems(doc, ".releases.hothome + .listupd article.bs, .popularslider article.bs")
            return newHomePageResponse(request.name, items)
        }

        val doc = app.get(if (page > 1) "$mainUrl/page/$page/" else mainUrl).document
        val items = parseItems(doc, ".releases.latesthome + .listupd article.bs, .listupd.normal article.bs")
        return newHomePageResponse(request.name, items)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val doc = app.get("$mainUrl/?s=$query").document
        return parseItems(doc, "div.listupd article.bs")
    }

    override suspend fun load(url: String): LoadResponse {
        val fullUrl = fixUrl(url)
        val doc = app.get(fullUrl).document

        val breadcrumbSeries = doc.selectFirst(".ts-breadcrumb [itemprop=itemListElement]:nth-child(2) a [itemprop=name]")?.text()?.trim()
            ?: doc.selectFirst(".ts-breadcrumb [itemprop=itemListElement]:nth-child(2) a")?.text()?.trim()

        val title = breadcrumbSeries
            ?: doc.selectFirst("h1.entry-title")?.text()?.trim()
            ?: doc.selectFirst(".infolimit h2")?.text()?.trim()
            ?: throw ErrorLoadingException("Title not found")

        val poster = doc.selectFirst(".thumb img, .thumbook img")?.let { img ->
            img.attr("data-src").ifBlank { null } ?: img.attr("src").ifBlank { null }
        }?.let { fixUrl(it) } ?: doc.selectFirst("meta[property=og:image]")?.attr("content")?.let { fixUrl(it) }

        val synopsis = doc.select(".desc p, .entry-content p, .synp p").text().trim().ifBlank { null }
        val tags = doc.select(".genxed a, a[href*=/genres/]").mapNotNull { it.text().trim().ifBlank { null } }.distinct()

        val statusText = doc.selectFirst(".spe span:contains(Status)")?.text()?.trim()
        val status = when {
            statusText?.contains("Ongoing", ignoreCase = true) == true -> ShowStatus.Ongoing
            statusText?.contains("Completed", ignoreCase = true) == true -> ShowStatus.Completed
            else -> null
        }

        val year = Regex("""\b(20\d{2}|19\d{2})\b""").find(
            doc.select(".spe span:contains(Tanggal rilis), .spe span:contains(Released)").text()
        )?.groupValues?.getOrNull(1)?.toIntOrNull()

        val eplisterElements = doc.select(".eplister ul li a")
        val episodelistElements = doc.select(".episodelist ul li a")

        val episodes = if (eplisterElements.isNotEmpty()) {
            eplisterElements.mapNotNull { a ->
                val epHref = fixUrl(a.attr("href"))
                val epTitle = a.selectFirst(".epl-title")?.text()?.trim()?.ifBlank { null }
                val numText = a.selectFirst(".epl-num")?.text()?.trim() ?: ""
                val epNum = Regex("""\d+""").find(numText)?.value?.toIntOrNull()
                newEpisode(epHref) {
                    this.name = epTitle ?: (if (epNum != null) "Episode $epNum" else numText.ifBlank { "Episode" })
                    this.episode = epNum
                }
            }
        } else if (episodelistElements.isNotEmpty()) {
            episodelistElements.mapNotNull { a ->
                val epHref = fixUrl(a.attr("href"))
                val epThumb = a.selectFirst(".thumbnel img")?.let { img ->
                    img.attr("data-src").ifBlank { null } ?: img.attr("src").ifBlank { null }
                }?.let { fixUrl(it) }
                val epTitle = a.selectFirst(".playinfo h3")?.text()?.trim()?.ifBlank { null }
                val epInfo = a.selectFirst(".playinfo span")?.text()?.trim() ?: ""
                val epNum = Regex("""(?:Eps?|Episode)\s*(\d+)""", RegexOption.IGNORE_CASE).find(epInfo)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: Regex("""(?:Eps?|Episode)\s*(\d+)""", RegexOption.IGNORE_CASE).find(epTitle ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()
                newEpisode(epHref) {
                    this.name = epTitle ?: "Episode ${epNum ?: ""}"
                    this.episode = epNum
                    this.posterUrl = epThumb
                }
            }
        } else {
            // Fallback to series page from breadcrumbs if applicable
            val seriesHref = doc.selectFirst(".ts-breadcrumb [itemprop=itemListElement]:nth-child(2) a")?.attr("href")?.let { fixUrl(it) }
            if (seriesHref != null && seriesHref != fullUrl) {
                val seriesDoc = app.get(seriesHref).document
                seriesDoc.select(".eplister ul li a").mapNotNull { a ->
                    val epHref = fixUrl(a.attr("href"))
                    val epTitle = a.selectFirst(".epl-title")?.text()?.trim()?.ifBlank { null }
                    val numText = a.selectFirst(".epl-num")?.text()?.trim() ?: ""
                    val epNum = Regex("""\d+""").find(numText)?.value?.toIntOrNull()
                    newEpisode(epHref) {
                        this.name = epTitle ?: (if (epNum != null) "Episode $epNum" else numText.ifBlank { "Episode" })
                        this.episode = epNum
                    }
                }
            } else {
                emptyList()
            }
        }

        val sortedEpisodes = if (episodes.any { it.episode != null }) {
            episodes.sortedWith(compareBy(nullsLast()) { it.episode })
        } else {
            episodes.reversed()
        }

        val typeText = doc.selectFirst(".typez, .spe span:contains(Tipe), .spe span:contains(Type)")?.text()?.trim()
        val isMovie = typeText?.contains("Movie", ignoreCase = true) == true
        val tvType = if (isMovie) TvType.AnimeMovie else TvType.Anime

        if (sortedEpisodes.isNotEmpty()) {
            return newAnimeLoadResponse(title, fullUrl, tvType) {
                engName = title
                posterUrl = poster
                posterHeaders = imageHeaders
                addEpisodes(DubStatus.Subbed, sortedEpisodes)
                showStatus = status
                this.year = year
                plot = synopsis
                this.tags = tags
            }
        }

        return newMovieLoadResponse(title, fullUrl, TvType.AnimeMovie, fullUrl) {
            this.posterUrl = poster
            this.posterHeaders = imageHeaders
            this.plot = synopsis
            this.tags = tags
        }
    }

    // For hosts without an extractor (Streamruby and its changing domains): look for an
    // m3u8 in the embed page, unpacking eval(p,a,c,k,e,d) scripts when present.

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = app.get(fixUrl(data)).document

        doc.select("#embed_holder iframe[src], .player-embed iframe[src], #pembed iframe[src]").forEach { iframe ->
            val src = iframe.attr("src").trim().ifBlank { return@forEach }
            EmbeddedExtractors.resolve(src, "", data, subtitleCallback, callback)
        }

        doc.select("select.mirror option").forEach { option ->
            val encoded = option.attr("value").trim().ifBlank { return@forEach }
            if (encoded.length < 10) return@forEach

            if (encoded.startsWith("http://") || encoded.startsWith("https://")) {
                EmbeddedExtractors.resolve(encoded, "", data, subtitleCallback, callback)
                return@forEach
            }

            try {
                val decoded = String(android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)).trim()
                val iframeSrc = Regex("""<iframe[^>]+src=["']?([^"'>\s]+)""", RegexOption.IGNORE_CASE)
                    .find(decoded)?.groupValues?.getOrNull(1)?.trim()
                    ?: Regex("""https?://[^\s"'<>]+""").find(decoded)?.value

                if (!iframeSrc.isNullOrBlank()) {
                    EmbeddedExtractors.resolve(iframeSrc, "", data, subtitleCallback, callback)
                }
            } catch (_: Exception) { }
        }

        return true
    }
}

