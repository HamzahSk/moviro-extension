package com.moviro

import com.moviro.lib.damitv.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.fasterxml.jackson.annotation.JsonProperty
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import kotlin.concurrent.thread
import kotlin.math.abs

class DamiTVProvider : MainAPI() {
    private val playback = DamiTVProviderPlayback()
    override var mainUrl = "https://damitv.st"
    override var name = "DamiTV"
    override var lang = "en"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Live)

    private val dnsCache = ConcurrentHashMap<String, List<InetAddress>>()

    private val customDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (hostname == "1.1.1.1") {
                return listOf(InetAddress.getByName("1.1.1.1"))
            }
            dnsCache[hostname]?.let { return it }
            val resolved = resolveDnsDoH(hostname)
            if (resolved.isNotEmpty()) {
                dnsCache[hostname] = resolved
                return resolved
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private val dnsClient by lazy {
        app.baseClient.newBuilder()
            .dns(customDns)
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    private fun resolveDnsDoH(hostname: String): List<InetAddress> {
        try {
            val request = Request.Builder()
                .url("https://1.1.1.1/dns-query?name=$hostname&type=A")
                .header("Accept", "application/dns-json")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            dohClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val responseText = response.body?.string() ?: ""
                    val ipRegex = """\"data\"\s*:\s*\"([0-9.]+)\"""".toRegex()
                    val ips = ipRegex.findAll(responseText).map { it.groupValues[1] }.toList()
                    if (ips.isNotEmpty()) {
                        return ips.map { InetAddress.getByName(it) }
                    }
                }
            }
        } catch (_: Exception) {}
        return emptyList()
    }

    private suspend fun apiGet(url: String, headers: Map<String, String>): String {
        val reqBuilder = Request.Builder().url(url)
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        dnsClient.newCall(reqBuilder.build()).execute().use { response ->
            return response.body?.string() ?: ""
        }
    }

    private val apiHeaders: Map<String, String>
        get() = mapOf(
            "User-Agent" to CHROME_UA,
            "Accept" to "application/json, text/plain, */*",
            "Referer" to "$mainUrl/",
            "Origin" to mainUrl
        )

    // the segment cdn answers any referer with a forbidden, so these mirror the site's own player
    private fun formatMatchDate(timestamp: Long?): String {
        if (timestamp == null) return "soon"
        return try {
            val date = java.util.Date(timestamp)
            val sdf = java.text.SimpleDateFormat("dd MMM, HH:mm", java.util.Locale.US)
            sdf.timeZone = java.util.TimeZone.getDefault()
            sdf.format(date)
        } catch (_: Exception) {
            "soon"
        }
    }

    // one retry absorbs the transient failures damitv is known for
    private fun absoluteImageUrl(poster: String?): String {
        if (poster.isNullOrBlank()) return ""
        return if (poster.startsWith("http")) poster else "$mainUrl$poster"
    }

    private fun matchPoster(match: DamiMatch): String {
        return absoluteImageUrl(
            match.poster ?: match.ppvPoster ?: match.teams?.home?.badge ?: match.teams?.away?.badge
        )
    }

    private fun matchToSearchResponse(match: DamiMatch): SearchResponse {
        val posterUrl = matchPoster(match)
        val loadData = EventLoadData(
            title = match.title,
            url = match.id,
            posterUrl = posterUrl,
            category = match.category,
            status = match.status,
            date = match.date,
            league = match.league,
            teams = match.teams,
            ppvId = match.ppvId,
            tvChannels = match.tvChannels
        )
        return newLiveSearchResponse(match.title, loadData.toJson(), TvType.Live) {
            this.posterUrl = posterUrl
        }
    }

    private fun matchToUpcomingSearchResponse(match: DamiMatch): SearchResponse {
        val dateStr = formatMatchDate(match.date)
        val title = "${match.title} [Upcoming - Starts: $dateStr]"
        val posterUrl = matchPoster(match)
        val loadData = EventLoadData(
            title = match.title,
            url = match.id,
            posterUrl = posterUrl,
            category = match.category,
            status = match.status,
            date = match.date,
            league = match.league,
            teams = match.teams,
            ppvId = match.ppvId,
            tvChannels = match.tvChannels
        )
        return newLiveSearchResponse(title, loadData.toJson(), TvType.Live) {
            this.posterUrl = posterUrl
        }
    }

    private fun channelToSearchResponse(item: TvListItem): SearchResponse {
        val loadData = ChannelLoadData(
            channelId = item.id,
            channelName = item.name,
            channelPoster = absoluteImageUrl(item.image),
            channelCountry = item.country
        )
        return newLiveSearchResponse(item.name, loadData.toJson(), TvType.Live) {
            this.posterUrl = loadData.channelPoster
        }
    }

    private fun isChannelCategory(category: String?): Boolean {
        val cat = category?.lowercase() ?: return false
        return cat == "24/7-streams" || cat == "live-tv" || cat == "channels" || cat.contains("stream")
    }

    private suspend fun refreshDomain() {
        FirebaseDomainHelper.getDomain("damitv")?.takeIf { it.contains("damitv") }?.let { mainUrl = it.trimEnd('/') }
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        refreshDomain()
        val lists = mutableListOf<HomePageList>()

        try {
            val tvText = apiGet("$mainUrl/papi/tv-list", apiHeaders)
            val tvList = parseJson<TvListResponse>(tvText)
            if (tvList.channels.isNotEmpty()) {
                val items = tvList.channels.map { channelToSearchResponse(it) }
                lists.add(HomePageList("Live Sports Channels", items, isHorizontalImages = true))
            }
        } catch (_: Exception) {}

        try {
            val allText = apiGet("$mainUrl/papi/matches/all", apiHeaders)
            val allMatches = parseJson<List<DamiMatch>>(allText)

            val popular = try {
                val popularText = apiGet("$mainUrl/papi/matches/all/popular", apiHeaders)
                parseJson<List<DamiMatch>>(popularText).ifEmpty {
                    allMatches.filter { it.popular == true }
                }
            } catch (_: Exception) {
                allMatches.filter { it.popular == true }
            }
            if (popular.isNotEmpty()) {
                lists.add(HomePageList("Popular Now", popular.map { matchToSearchResponse(it) }, isHorizontalImages = true))
            }

            val liveMatches = allMatches.filter { it.status?.lowercase() == "live" && !isChannelCategory(it.category) }
            if (liveMatches.isNotEmpty()) {
                lists.add(HomePageList("Live Sports Events", liveMatches.map { matchToSearchResponse(it) }, isHorizontalImages = true))
            }

            val upcomingMatches = allMatches.filter { it.status?.lowercase() == "upcoming" && !isChannelCategory(it.category) }
            if (upcomingMatches.isNotEmpty()) {
                lists.add(HomePageList("Upcoming Matches (Live soon)", upcomingMatches.map { matchToUpcomingSearchResponse(it) }, isHorizontalImages = true))
            }

            val channels = allMatches.filter { isChannelCategory(it.category) }
            if (channels.isNotEmpty()) {
                lists.add(HomePageList("24/7 Channels & Live TV", channels.map { matchToSearchResponse(it) }, isHorizontalImages = true))
            }
        } catch (_: Exception) {}

        return newHomePageResponse(lists, hasNext = false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        refreshDomain()
        val results = mutableListOf<SearchResponse>()
        try {
            val text = apiGet("$mainUrl/papi/matches/all", apiHeaders)
            val allMatches = parseJson<List<DamiMatch>>(text)
            results.addAll(allMatches.filter { match ->
                match.title.contains(query, ignoreCase = true) ||
                (match.league?.contains(query, ignoreCase = true) ?: false) ||
                (match.category?.contains(query, ignoreCase = true) ?: false) ||
                (match.teams?.home?.name?.contains(query, ignoreCase = true) ?: false) ||
                (match.teams?.away?.name?.contains(query, ignoreCase = true) ?: false)
            }.map { match ->
                if (match.status == "upcoming") {
                    matchToUpcomingSearchResponse(match)
                } else {
                    matchToSearchResponse(match)
                }
            })
        } catch (_: Exception) {}

        try {
            val tvText = apiGet("$mainUrl/papi/tv-list", apiHeaders)
            val tvList = parseJson<TvListResponse>(tvText)
            results.addAll(tvList.channels.filter { ch ->
                ch.name.contains(query, ignoreCase = true) ||
                (ch.country?.contains(query, ignoreCase = true) ?: false)
            }.map { channelToSearchResponse(it) })
        } catch (_: Exception) {}
        return results
    }

    // the msrc answer is a player page path whose url query param carries the playlist path
    private fun playlistPathFromPlayerUrl(playerUrl: String): String? {
        return try {
            val query = playerUrl.substringAfter('?', "")
            for (pair in query.split('&')) {
                val kv = pair.split('=', limit = 2)
                if (kv.size == 2 && kv[0] == "url") {
                    val path = java.net.URLDecoder.decode(kv[1], "UTF-8")
                    if (path.startsWith("/")) return path
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    // the channel host only answers hex ids, slug style ids belong to the ppv playlists
    private fun isChannelPlaylistPath(path: String): Boolean {
        val id = path.removePrefix("/c/").removeSuffix(".m3u8")
        return id.length in 8..12 && id.all { it.isDigit() || it in 'a'..'f' }
    }

    private suspend fun buildMatchStreams(event: EventLoadData): List<StreamInfo> {
        val streams = mutableListOf<StreamInfo>()
        val seenPaths = mutableSetOf<String>()
        val isUpcoming = event.status?.lowercase() == "upcoming"
        val dateStr = formatMatchDate(event.date)

        if (!event.ppvId.isNullOrBlank()) {
            val mainName = if (isUpcoming) "Main Stream (Live soon: $dateStr)" else "Main Stream"
            streams.add(StreamInfo(name = mainName, url = "ppv://${event.ppvId}"))
        }

        try {
            val stamp = System.currentTimeMillis()
            val text = apiGet("$mainUrl/papi/msrc-for?id=${java.net.URLEncoder.encode(event.url, "UTF-8")}&t=$stamp", apiHeaders)
            val sources = parseJson<List<MsrcSource>>(text)
            sources.forEach { src ->
                val path = playlistPathFromPlayerUrl(src.url) ?: return@forEach
                if (!path.startsWith("/c/") || !isChannelPlaylistPath(path)) return@forEach
                if (seenPaths.add(path)) {
                    streams.add(StreamInfo(name = src.label ?: "Server ${seenPaths.size}", url = "chan://$path"))
                }
            }
        } catch (_: Exception) {}

        // channel entries without an id have no playable path on the site
        event.tvChannels?.forEach { ch ->
            val id = ch.id
            if (id.isNullOrBlank() || ch.name.isNullOrBlank()) return@forEach
            if (!isChannelPlaylistPath("/c/$id.m3u8")) return@forEach
            val path = "/c/$id.m3u8"
            if (seenPaths.add(path)) {
                val chName = if (isUpcoming) "${ch.name} (Upcoming)" else ch.name.orEmpty()
                streams.add(StreamInfo(name = chName, url = "chan://$path"))
            }
        }

        if (streams.isEmpty()) {
            val mainName = if (isUpcoming) "Main Stream (Live soon: $dateStr)" else "Main Stream"
            streams.add(StreamInfo(name = mainName, url = "ppv://${event.url}"))
        }
        return streams
    }

    override suspend fun load(url: String): LoadResponse {
        try {
            val channelData = parseJson<ChannelLoadData>(url)
            if (!channelData.channelId.isNullOrBlank()) {
                val title = channelData.channelName ?: channelData.channelId.orEmpty()
                val streams = listOf(StreamInfo(name = "Live", url = "chan:///c/${channelData.channelId}.m3u8"))
                val streamData = StreamLoadData(title, streams)
                val plot = buildString {
                    append("Live sports channel")
                    channelData.channelCountry?.takeIf { it.isNotBlank() }?.let { append(" ($it)") }
                }
                return newLiveStreamLoadResponse(title, url, streamData.toJson()) {
                    this.posterUrl = channelData.channelPoster
                    this.plot = plot
                }
            }
        } catch (_: Exception) {}

        val eventData = parseJson<EventLoadData>(url)
        val title = eventData.title
        val isUpcoming = eventData.status?.lowercase() == "upcoming"
        val dateStr = formatMatchDate(eventData.date)

        val streams = buildMatchStreams(eventData)
        val streamData = StreamLoadData(title, streams)

        val plot = buildString {
            eventData.league?.takeIf { it.isNotBlank() }?.let { append("League: $it\n") }
            eventData.teams?.let { t ->
                t.home?.name?.takeIf { it.isNotBlank() }?.let { append("Home: $it\n") }
                t.away?.name?.takeIf { it.isNotBlank() }?.let { append("Away: $it\n") }
            }
            eventData.status?.takeIf { it.isNotBlank() }?.let {
                append("Status: ${it.replaceFirstChar { c -> c.uppercase() }}\n")
            }
            if (eventData.date != null) append("Starts: $dateStr")
        }.trim()

        return newLiveStreamLoadResponse(title, url, streamData.toJson()) {
            this.posterUrl = eventData.posterUrl
            this.plot = plot
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@DamiTVProvider.mainUrl
            name = this@DamiTVProvider.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

    override fun getVideoInterceptor(extractorLink: ExtractorLink): Interceptor? {
        if (ManifestProxy.isRunning()) return null
        return Interceptor { chain ->
            val request = chain.request()
            val host = request.url.host
            val builder = request.newBuilder()
            builder.header("User-Agent", CHROME_UA)
            builder.header("Accept", "*/*")
            builder.header("Accept-Language", "en-US,en;q=0.9")
            builder.removeHeader("Referer")
            builder.removeHeader("Origin")
            builder.removeHeader("Sec-Fetch-Site")
            builder.removeHeader("Sec-Fetch-Mode")
            builder.removeHeader("Sec-Fetch-Dest")
            if (host == "damitv.st" || host.endsWith(".damitv.st") ||
                host == "ondemand.st" || host.endsWith(".ondemand.st")
            ) {
                builder.header("Referer", SITE_REFERER)
            } else {
                builder.header("Origin", "null")
                builder.header("Sec-Fetch-Site", "cross-site")
                builder.header("Sec-Fetch-Mode", "cors")
                builder.header("Sec-Fetch-Dest", "empty")
            }
            chain.proceed(builder.build())
        }
    }

    companion object {
        private const val CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Safari/537.36"

        // the player host kept its own domain through the site renames, it never follows mainUrl
        private const val PLAY_BASE = "https://play.damitv.st"

        private const val SITE_REFERER = "https://damitv.st/"

        private const val SITE = "https://damitv.st"
    }
}
