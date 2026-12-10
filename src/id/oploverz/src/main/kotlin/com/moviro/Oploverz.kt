package com.moviro

import com.moviro.lib.extrahosts.ExtraHosts

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.addMalId
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.net.URLEncoder
import java.util.Base64

class Oploverz : MainAPI() {
    override var mainUrl = "https://oploverz.ch"
    override var name = "Oploverz"
    override val hasMainPage = true
    override var lang = "id"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    companion object {
        fun getStatus(t: String?): ShowStatus {
            return when {
                t?.contains("Completed", true) == true || t?.contains("Tamat", true) == true -> ShowStatus.Completed
                t?.contains("Ongoing", true) == true -> ShowStatus.Ongoing
                else -> ShowStatus.Completed
            }
        }

        private const val TAG = "Oploverz"

        // Series pages list 12 episodes per page; long series (One Piece) have a few dozen.
        private const val MAX_EPISODE_PAGES = 60


    }

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Rekomendasi",
        "$mainUrl/series/?status=ongoing&order=update&page=" to "Anime Ongoing",
        "$mainUrl/page/" to "Update Terbaru"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page <= 1) {
            if (request.data.endsWith("page=")) "${request.data}1" else request.data
        } else {
            if (request.data.endsWith("page=")) "${request.data}$page" else "${request.data}$page/"
        }
        val document = app.get(url).document

        val home = if (request.name == "Rekomendasi") {
            val recElements = document.select("div.series-gen article.bs, div.series-gen div.bsx")
            recElements.mapNotNull { el ->
                val a = el.selectFirst("a[href]") ?: return@mapNotNull null
                val href = a.attr("href").ifBlank { null } ?: return@mapNotNull null
                val title = el.selectFirst("div.tt.tts h2, div.tt.tts, div.tt")?.ownText()?.trim()
                    ?: el.selectFirst("h2")?.text()?.trim()
                    ?: a.attr("title").ifBlank { null } ?: return@mapNotNull null
                val cleanTitle = title.replace(Regex("\\s*Episode\\s*\\d+.*", RegexOption.IGNORE_CASE), "").trim()
                val poster = el.selectFirst("img")?.attr("src")?.ifBlank { null }
                val animeUrl = episodeUrlToAnimeUrl(href)
                newAnimeSearchResponse(cleanTitle, animeUrl, TvType.Anime) {
                    this.posterUrl = poster
                }
            }.distinctBy { it.url }
        } else {
            document.select("div.bsx").mapNotNull { el ->
                val a = el.selectFirst("a[href]") ?: return@mapNotNull null
                val href = a.attr("href").ifBlank { null } ?: return@mapNotNull null
                val title = el.selectFirst("div.tt")?.ownText()?.trim()
                    ?: el.selectFirst("h2")?.text()?.trim()
                    ?: a.attr("title").ifBlank { null } ?: return@mapNotNull null
                val poster = el.selectFirst("img")?.attr("src")?.ifBlank { null }
                val epText = el.selectFirst("span.epx")?.text()?.trim() ?: ""
                val epNum = Regex("(\\d+)").find(epText)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val animeUrl = if (epNum != null) episodeUrlToAnimeUrl(href) else href
                newAnimeSearchResponse(title, animeUrl, TvType.Anime) {
                    this.posterUrl = poster
                    addSub(epNum)
                }
            }.distinctBy { it.url }
        }
        return newHomePageResponse(request.name, home)
    }

    private fun episodeUrlToAnimeUrl(episodeUrl: String): String {
        val slug = episodeUrl.trimEnd('/').substringAfterLast("/")
        val animeSlug = slug.replace(Regex("-episode-\\d+.*", RegexOption.IGNORE_CASE), "")
        return "$mainUrl/series/$animeSlug/"
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = URLEncoder.encode(query, "UTF-8")
        val document = app.get("$mainUrl/?s=$q").document
        return document.select("div.bsx").mapNotNull { el ->
            val a = el.selectFirst("a[href]") ?: return@mapNotNull null
            val href = a.attr("href").ifBlank { null } ?: return@mapNotNull null
            // div.tt holds the title as its own text and the same title again in an h2.
            val title = el.selectFirst("div.tt")?.ownText()?.trim()?.ifBlank { null }
                ?: el.selectFirst("h2")?.text()?.trim()?.ifBlank { null }
                ?: a.attr("title").ifBlank { null } ?: return@mapNotNull null
            val poster = el.selectFirst("img")?.attr("src")?.ifBlank { null }
            newAnimeSearchResponse(title, href, TvType.Anime) { this.posterUrl = poster }
        }.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        var finalUrl = url
        var document = app.get(finalUrl).document

        if (!finalUrl.contains("/series/")) {
            val seriesHref = document.selectFirst("div.nvs.nvsc a[href], a[aria-label='All Episodes'], a[href*='/series/']")?.attr("href")
                ?: episodeUrlToAnimeUrl(finalUrl)
            if (seriesHref.isNotBlank()) {
                finalUrl = fixUrl(seriesHref)
                document = app.get(finalUrl).document
            }
        }

        val title = document.selectFirst("h1.entry-title, h1")?.text()?.trim()
            ?.replace(Regex("\\s*Subtitle\\s*Indonesia.*", RegexOption.IGNORE_CASE), "")
            ?.trim() ?: throw ErrorLoadingException("Title not found")

        // The site logo also lives under wp-content/uploads, so do not pick the first upload image.
        val poster = (document.selectFirst("div.thumb img")
            ?: document.selectFirst("div.bigcontent img, div.infox img, img.wp-post-image"))
            ?.attr("src")?.ifBlank { null }
        val description = document.selectFirst("div.entry-content > p, div.synp p")?.text()?.trim()
        val genres = document.select("a[href*=genres]").map { it.text() }.filter { it.isNotBlank() }
        val statusText = document.selectFirst("div.spe span:contains(Status)")
            ?.text()?.replace("Status:", "")?.trim()
        val status = getStatus(statusText)
        val year = document.selectFirst("div.spe span:contains(Released)")
            ?.text()?.let { Regex("\\b(20\\d{2})\\b").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }

        // The episode list shows 12 per page (?ep_page=N, newest first), and the page links sit in
        // the same <ul>; read every page and skip the page links.
        val lastPage = document.select("div.eplister a.page-numbers[href*=ep_page]")
            .mapNotNull { Regex("""ep_page=(\d+)""").find(it.attr("href"))?.groupValues?.get(1)?.toIntOrNull() }
            .maxOrNull() ?: 1
        val seriesUrl = finalUrl.substringBefore("?")
        val morePages = (2..minOf(lastPage, MAX_EPISODE_PAGES)).toList().amap { page ->
            runCatching { app.get("$seriesUrl?ep_page=$page").document }.getOrNull()
        }
        val episodes = (listOf(document) + morePages.filterNotNull())
            .flatMap { parseEpisodes(it) }
            .distinctBy { it.data }
            .reversed()
        Log.d(TAG, "load $seriesUrl: ${episodes.size} episodes from $lastPage page(s)")

        val tracker = APIHolder.getTracker(listOf(title), TrackerType.getTypes(TvType.Anime), year, true)
        return newAnimeLoadResponse(title, finalUrl, TvType.Anime) {
            engName = title
            posterUrl = tracker?.image ?: poster
            backgroundPosterUrl = tracker?.cover ?: poster
            this.year = year
            addEpisodes(DubStatus.Subbed, episodes)
            showStatus = status
            plot = description
            this.tags = genres
            addMalId(tracker?.malId)
            addAniListId(tracker?.aniId?.toIntOrNull())
        }
    }

    private fun parseEpisodes(document: Document): List<Episode> =
        document.select("div.eplister ul li, ul#episodelist li").mapNotNull { li ->
            // Page links (1, 2, ...) share the list; real episodes have an epl-num.
            val num = li.selectFirst("div.epl-num") ?: return@mapNotNull null
            val a = li.selectFirst("a") ?: return@mapNotNull null
            val href = a.attr("href").ifBlank { null } ?: return@mapNotNull null
            val epNum = num.text().trim().toIntOrNull()
            val epTitle = li.selectFirst("div.epl-title")?.text()?.trim() ?: a.text().trim()
            newEpisode(href) { this.name = epTitle; this.episode = epNum }
        }

    override suspend fun loadLinks(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        val document = app.get(data).document

        // The server buttons (data-url and base64 data-embed), the player iframe and the mirror
        // options usually point at the same few embeds; collect them once.
        val embeds = linkedSetOf<String>()
        document.select("button.dsu-server").forEach { btn ->
            fixEmbedUrl(btn.attr("data-url"))?.let(embeds::add)
            btn.attr("data-embed").ifBlank { null }?.let { iframeSrc(decodeBase64(it)) }?.let(embeds::add)
        }
        document.select("div#pembed iframe, div.player-embed iframe, div.video-content iframe").forEach { iframe ->
            fixEmbedUrl(iframe.attr("src"))?.let(embeds::add)
        }
        document.select("select.mirror option").forEach { option ->
            option.attr("value").ifBlank { null }?.let { iframeSrc(decodeBase64(it)) }?.let(embeds::add)
        }

        val downloads = document.select("a[href*=gofile.io], a.dsu-download[href]")
            .mapNotNull { fixEmbedUrl(it.attr("href")) }
            .distinct()
        Log.d(TAG, "loadLinks $data: embeds ${embeds.map(::hostOf)}, downloads ${downloads.map(::hostOf)}")

        var total = 0
        suspend fun collect(url: String, block: suspend ((ExtractorLink) -> Unit) -> Unit) {
            var count = 0
            block { link ->
                count++
                callback(link)
            }
            total += count
            Log.d(TAG, "${hostOf(url)}: $count link(s)")
        }
        embeds.forEach { url -> collect(url) { cb -> ExtraHosts.resolve(url, data, subtitleCallback, cb) } }
        // Gofile & direct download links
        downloads.forEach { url -> collect(url) { cb -> loadExtractor(url, data, subtitleCallback, cb) } }

        return total > 0
    }

    private fun hostOf(url: String) = Regex("""^https?://([^/?#]+)""").find(url)?.groupValues?.get(1) ?: url

    private fun decodeBase64(value: String): String? =
        try { String(Base64.getDecoder().decode(value.trim())) } catch (_: Exception) { null }

    private fun iframeSrc(html: String?): String? =
        html?.let { Regex("""src\s*=\s*["']([^"']+)["']""").find(it)?.groupValues?.getOrNull(1) }
            ?.let { fixEmbedUrl(it) }

    private fun fixEmbedUrl(url: String?): String? {
        val u = url?.trim().orEmpty()
        return when {
            u.startsWith("http") -> u
            u.startsWith("//") -> "https:$u"
            else -> null
        }
    }

}
