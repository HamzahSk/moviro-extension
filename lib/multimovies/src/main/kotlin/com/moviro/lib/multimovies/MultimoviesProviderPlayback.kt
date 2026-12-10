package com.moviro.lib.multimovies

import com.lagradost.api.Log
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

const val MultimoviesProviderPlaybackTAG = "Multimovies"

// one homepage fetch decides the live domain
const val DOMAIN_CHECK_TTL_MS = 5L * 60 * 1000




    data class WatchServer(val id: String, val name: String, val url: String)


    data class TitleIds(val tmdbId: String?, val imdbId: String?)


class MultimoviesProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val headers = mapOf(
        "User-Agent" to MMNet.UA,
        "Accept-Language" to "en-US,en;q=0.9",
    )

    // live domain, then firebase, then history; garden last
    val domainFallbacks = listOf(
        "https://m1.multimovies.courses",
        "https://multimovies.garden",
    )

    // hosts the site lived on before, watchlist entries still carry them
    val legacyHosts = setOf(
        "multimovies.garden", "www.multimovies.garden",
        "multimovies.wtf", "www.multimovies.wtf",
        "multimovies.courses", "www.multimovies.courses",
    )

    var validatedDomain: String? = null

    @Volatile var domainCheckAt = 0L

    // probe on catalog pages, not just detail
    suspend fun refreshDomain(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - domainCheckAt < DOMAIN_CHECK_TTL_MS) return
        domainCheckAt = now
        try {
            val remote = FirebaseDomainHelper.getDomain("multimovies")
                ?.takeIf { it.startsWith("http") }
                ?.removeSuffix("/")
            val candidates = buildList {
                if (remote != null) add(remote)
                domainFallbacks.filter { it != remote }.forEach { add(it) }
            }
            for (candidate in candidates) {
                val ok = try {
                    val resp = mmGet("$candidate/", headers = headers)
                    resp.isSuccessful && resp.text.contains("poster-card")
                } catch (e: Exception) {
                    Log.d(MultimoviesProviderPlaybackTAG, "domain check $candidate: ${e.message}")
                    false
                }
                if (ok) {
                    validatedDomain = candidate
                    if (candidate != mainUrl) {
                        mainUrl = candidate
                        MMSite.baseUrl = candidate
                    }
                    return
                }
            }
        } catch (e: Exception) {
            Log.e(MultimoviesProviderPlaybackTAG, "refreshDomain: ${e.message}")
            validatedDomain = null
        }
    }

    // saved entries replay their path on the live domain
    fun normalizeUrl(url: String): String = try {
        val uri = URI(url)
        val host = (uri.host ?: "").lowercase()
        val live = MMNet.hostOf(mainUrl)
        if (host != live && (host in legacyHosts || host.endsWith(".multimovies.courses"))) {
            val path = uri.rawPath.orEmpty().ifBlank { "/" }
            val query = uri.rawQuery?.let { "?$it" } ?: ""
            mainUrl.trimEnd('/') + path + query
        } else {
            url
        }
    } catch (e: Exception) {
        url
    }

    fun parseWatchConfig(html: String): List<WatchServer> {
        val root = try {
            JSONObject(extractBracedObject(html, "const watchConfig = "))
        } catch (e: Exception) {
            Log.e(MultimoviesProviderPlaybackTAG, "watchConfig: ${e.message}")
            return emptyList()
        }
        val servers = root.optJSONArray("initialServers") ?: return emptyList()
        val out = mutableListOf<WatchServer>()
        for (i in 0 until servers.length()) {
            val s = servers.optJSONObject(i) ?: continue
            val url = s.optString("url")
            if (url.isBlank()) continue
            out.add(WatchServer(s.optString("id"), s.optString("name"), url))
        }
        return out
    }

    // the site mixes crlf and lf
    fun extractBracedObject(html: String, marker: String): String {
        val start = html.indexOf(marker)
        if (start < 0) return ""
        val braceStart = html.indexOf('{', start)
        if (braceStart < 0) return ""
        var depth = 0
        var inString = false
        var escaped = false
        for (i in braceStart until html.length) {
            val ch = html[i]
            if (escaped) {
                escaped = false
                continue
            }
            when {
                ch == '\\' && inString -> escaped = true
                ch == '"' -> inString = !inString
                ch == '{' && !inString -> depth++
                ch == '}' && !inString -> {
                    depth--
                    if (depth == 0) return html.substring(braceStart, i + 1)
                }
            }
        }
        return ""
    }

    fun parsePills(doc: Document): Triple<Int?, Int?, Double?> {
        val text = doc.select(".cinejoy-meta-pill").eachText().joinToString(" ")
        val year = Regex("\\b((?:19|20)\\d{2})\\b").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val duration = Regex("(\\d+)h\\s*(\\d+)m").find(text)?.let {
            it.groupValues[1].toIntOrNull()?.times(60)?.plus(it.groupValues[2].toIntOrNull() ?: 0)
        } ?: Regex("(\\d+)m").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val score = Regex("★\\s*([\\d.]+)").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
        return Triple(year, duration, score)
    }

    fun extractIds(servers: List<WatchServer>): TitleIds {
        var tmdb: String? = null
        var imdb: String? = null
        for (server in servers) {
            if (tmdb == null) {
                tmdb = Regex("(?:movie\\?id=|watch/movie/|watch/tv/|embed/tmdb/tv\\?id=|/tv/)(\\d+)")
                    .find(server.url)?.groupValues?.get(1)
            }
            if (imdb == null) {
                imdb = Regex("(tt\\d{6,})").find(server.url)?.groupValues?.get(1)
            }
        }
        return TitleIds(tmdb, imdb)
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        refreshDomain()
        var any = false
        try {
            val html = mmGet(normalizeUrl(data), headers = headers).text
            val servers = parseWatchConfig(html)
            if (servers.isEmpty()) return false

            val ids = extractIds(servers)
            val isTv = data.contains("/series/")
            val season = Regex("/season/(\\d+)/episode/").find(data)?.groupValues?.get(1)?.toIntOrNull()
            val episode = Regex("/season/\\d+/episode/(\\d+)").find(data)?.groupValues?.get(1)?.toIntOrNull()
            val doc = Jsoup.parse(html)
            val title = doc.selectFirst("h1")?.text()?.trim().orEmpty()
            val year = parsePills(doc).first?.toString()

            val seenLinks = ConcurrentHashMap.newKeySet<String>()
            val seenSubs = ConcurrentHashMap.newKeySet<String>()
            val linkCb: (ExtractorLink) -> Unit = { link ->
                if (seenLinks.add(link.url)) callback(link)
            }
            val subCb: (SubtitleFile) -> Unit = { sub ->
                if (seenSubs.add(sub.url)) subtitleCallback(sub)
            }

            // the sources are independent services, fetch them side by side
            val jobs = coroutineScope {
                servers.map { server ->
                    async(Dispatchers.IO) {
                        try {
                            resolveServer(server, ids, isTv, season, episode, title, year, subCb, linkCb)
                        } catch (e: Exception) {
                            Log.e(MultimoviesProviderPlaybackTAG, "loadLinks ${server.name}: ${e.message}")
                            false
                        }
                    }
                }
            }
            for (job in jobs) any = job.await() || any
        } catch (e: Exception) {
            Log.e(MultimoviesProviderPlaybackTAG, "loadLinks: ${e.message}")
            return any
        }
        return any
    }

    suspend fun resolveServer(
        server: WatchServer,
        ids: TitleIds,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
        title: String,
        year: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val host = MMNet.hostOf(server.url)
        return when {
            host.contains("modiplay.xyz") ->
                MMCineverse.resolve(server.url, server.name, callback)

            host.contains("iqsmartgames.com") ->
                MMIqsmart.resolve(server.url, server.name, callback)

            host.contains("filesforever.link") ->
                MMIqsmart.resolveFilesforever(server.url, server.name, callback)

            host.contains("vidrift.net") ->
                MMVidrift.resolve(server.url, server.name, callback)

            host.contains("vidout.pages.dev") -> {
                val tmdb = ids.tmdbId ?: return false
                MMVidout.resolve(tmdb, isTv, season, episode, server.name, subtitleCallback, callback)
            }

            host.contains("vidsync.pro") -> {
                val tmdb = ids.tmdbId
                val url = if (tmdb != null) server.url.replace("{tmdbId}", tmdb) else server.url
                MMVidsync.resolve(url, server.name, callback)
            }

            host.contains("bingr.one") -> {
                val tmdb = ids.tmdbId ?: return false
                MMBingr.resolve(isTv, tmdb, title, year, season, episode, server.name, subtitleCallback, callback)
            }

            host.contains("filmu.in") -> {
                val tmdb = ids.tmdbId ?: return false
                MMFilmu.resolve(isTv, tmdb, season, episode, server.name, subtitleCallback, callback)
            }

            host.contains("vidbolt.xyz") -> {
                val tmdb = ids.tmdbId ?: return false
                MMVidbolt.resolve(isTv, tmdb, ids.imdbId, title, year, season, episode, server.name, callback)
            }

            else -> {
                val html = MMNet.get(server.url, referer = MMSite.referer)
                if (html != null) {
                    val urls = Regex("https?://[^\"'\\s\\\\]+\\.m3u8[^\"'\\s\\\\]*")
                        .findAll(html)
                        .map { MMNet.deEsc(it.groupValues.first()) }
                        .toSet()
                    for (u in urls) {
                        callback(newExtractorLink(server.name, server.name, u, type = ExtractorLinkType.M3U8))
                    }
                    urls.isNotEmpty()
                } else false
            }
        }
    }

}
