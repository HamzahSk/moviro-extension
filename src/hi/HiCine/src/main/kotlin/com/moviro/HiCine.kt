package com.moviro

import com.moviro.lib.hicine.*

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.net.URLEncoder

class HiCine : MainAPI() {
    private val playback = HiCinePlayback()
    override var mainUrl = "https://hicine.biz"
    override var name = "HiCine"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val instantLinkLoading = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.AnimeMovie)
    override var lang = "hi"

    companion object {
        private const val DEFAULT_API = "https://hicine.biz"

        // the firebase entry can point at a host that stopped serving the api
        private val FALLBACK_APIS = listOf("https://hicine.biz", "https://hicine.lol")

        @Volatile
        private var API = DEFAULT_API

        @Volatile
        private var domainChecked = false

        private val SERVER_LABELS = mapOf(
            "fsl" to "FSL",
            "fsl2" to "FSLv2",
            "pixel" to "PixelDrain",
            "ten" to "10Gbps",
            "gdirect" to "G-Direct",
            "server1" to "Server 1",
            "gofile" to "Gofile"
        )

        // same order the site's player uses when it picks a server
        private val OPTION_ORDER = listOf("pixel", "fsl2", "fsl", "server1", "ten", "gdirect")

        private val HOST_ORDER = listOf("vcloud", "gdirect", "vdrive")

        // these only open an html download page, they cannot be played
        private val PAGE_HOSTS = setOf("transferit", "buzzheavier", "vikingfile")

        // the dl endpoint tolerates a few parallel hits, go does not
        private val dlGate = Semaphore(4)

        // go refuses everything when called in a burst and answers a lone call
        // after a pause, exactly like a person pressing download again would
        private val goPace = Mutex()
        private var goNotBefore = 0L
        private var goGapMs = 550L
        private const val GO_GAP_MIN = 450L
        private const val GO_GAP_MAX = 2400L

        // when this many servers in a row stay dead the ip is throttled for now
        private const val DEAD_STREAK_LIMIT = 8
        private const val RESOLVE_BUDGET_MS = 50_000L

        private val variantRegex = Regex(
            """(?i)\b(2160p|1440p|1080p|720p|480p|360p|4k|60fps|imax|10bit|8bit|""" +
                """x264|x265|h\.?264|h\.?265|hevc|av1|dv|hdr10\+|hdr10|hdr|sdr|""" +
                """ddp5\.1|dd5\.1|atmos|ddp|aac)\b"""
        )
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private suspend fun servesApi(base: String): Boolean {
        return try {
            app.get("$base/hapi/home", headers = mapOf("Referer" to "$base/"), timeout = 8L)
                .text.trimStart().startsWith("{")
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun refreshDomain() {
        if (domainChecked) return
        domainChecked = true
        val remote = FirebaseDomainHelper.getDomain("hicine")?.trimEnd('/')
        val candidates = buildList {
            remote?.takeIf { it.startsWith("http") }?.let { add(it) }
            addAll(FALLBACK_APIS)
        }
        for (base in candidates) {
            if (servesApi(base)) {
                API = base
                mainUrl = base
                return
            }
        }
    }

    private suspend fun fetchJson(url: String): String? {
        return try {
            val text = app.get(url, headers = mapOf("Referer" to "$API/"), timeout = 12L).text
            text.takeIf { it.trimStart().startsWith("{") }
        } catch (_: Exception) {
            null
        }
    }

    override val mainPage = mainPageOf(
        "latest" to "Latest Additions",
        "row:Latest in Hollywood" to "Latest in Hollywood",
        "row:Latest in Bollywood" to "Latest in Bollywood",
        "row:Netflix" to "Netflix",
        "row:Prime Video" to "Prime Video",
        "row:JioHotstar" to "JioHotstar",
        "row:Anime" to "Anime",
        "row:K-Drama" to "K-Drama",
        "row:MX Player" to "MX Player"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        refreshDomain()

        if (request.data == "latest") {
            val text = fetchJson("$API/hapi/browse?page=$page") ?: return emptyPage(request.name)
            val parsed = try {
                parseJson<BrowseResponse>(text)
            } catch (_: Exception) {
                null
            } ?: return emptyPage(request.name)
            val cards = parsed.items.orEmpty().mapNotNull(::toCard)
            return newHomePageResponse(request.name, cards, hasNext = parsed.hasMore == true)
        }

        if (page > 1) return emptyPage(request.name)
        val rowName = request.data.removePrefix("row:")
        val text = fetchJson("$API/hapi/home") ?: return emptyPage(request.name)
        val home = try {
            parseJson<HomeResponse>(text)
        } catch (_: Exception) {
            null
        } ?: return emptyPage(request.name)
        val cards = home.rows.orEmpty()
            .firstOrNull { it.title == rowName }
            ?.items.orEmpty()
            .mapNotNull(::toCard)
        return newHomePageResponse(request.name, cards, hasNext = false)
    }

    private fun emptyPage(name: String): HomePageResponse =
        newHomePageResponse(name, emptyList<SearchResponse>(), hasNext = false)

    private fun toCard(item: Card): SearchResponse? {
        val id = item.id?.takeIf { it.isNotBlank() } ?: return null
        val title = item.title?.takeIf { it.isNotBlank() } ?: return null
        val url = "$mainUrl/title/$id"
        return if (item.kind == "series") {
            newTvSeriesSearchResponse(title, url) {
                this.posterUrl = item.poster
                this.year = item.year
            }
        } else {
            newMovieSearchResponse(title, url) {
                this.posterUrl = item.poster
                this.year = item.year
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        if (query.isBlank()) return emptyList()
        refreshDomain()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val text = fetchJson("$API/hapi/search?q=$encoded&page=1") ?: return emptyList()
        val parsed = try {
            parseJson<SearchReply>(text)
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val seen = mutableSetOf<String>()
        return parsed.items.orEmpty()
            .filter { !it.id.isNullOrBlank() && !it.title.isNullOrBlank() }
            .filter { seen.add(it.id!!) }
            .mapNotNull(::toCard)
    }

    override suspend fun load(url: String): LoadResponse? {
        refreshDomain()
        val id = url.substringAfterLast("/").takeIf { it.isNotBlank() } ?: return null
        val text = fetchJson("$API/hapi/t?c=${URLEncoder.encode(id, "UTF-8")}") ?: return null
        val detail = try {
            parseJson<TitleResponse>(text)
        } catch (_: Exception) {
            null
        } ?: return null
        val title = detail.title?.takeIf { it.isNotBlank() } ?: return null
        val groups = detail.groups.orEmpty().filter { !it.k.isNullOrBlank() }
        val poster = detail.meta?.poster
        val plot = detail.meta?.description ?: detail.plot

        val seasons = groups.mapNotNull { it.season }.distinct().sorted()
        if (seasons.isEmpty()) {
            return newMovieLoadResponse(title, url, TvType.Movie, LinkPayload(id).toJson()) {
                this.posterUrl = poster
                this.year = detail.year
                this.plot = plot
            }
        }

        val episodesBySeason = coroutineScope {
            seasons.map { season ->
                async(Dispatchers.IO) {
                    val seasonGroups = groups.filter { it.season == season }
                    var collected: List<GroupItem> = emptyList()
                    for (group in seasonGroups) {
                        val items = fetchGroup(group.k ?: continue)
                        if (items.isNotEmpty()) {
                            collected = items
                            break
                        }
                    }
                    collected.filter { it.ep != null }.map { season to it }
                }
            }.flatMap { it.await() }
        }
        if (episodesBySeason.isEmpty()) return null

        val built = episodesBySeason.map { (season, item) ->
            newEpisode(LinkPayload(id, season, item.ep).toJson()) {
                this.season = season
                this.episode = item.ep
                this.name = "Episode ${item.ep}"
            }
        }
        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, built) {
            this.posterUrl = poster
            this.year = detail.year
            this.plot = plot
        }
    }

    private suspend fun fetchGroup(k: String): List<GroupItem> {
        val text = fetchJson("$API/hapi/g?k=${URLEncoder.encode(k, "UTF-8")}") ?: return emptyList()
        return try {
            parseJson<GroupResponse>(text).items.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@HiCine.mainUrl
            name = this@HiCine.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
