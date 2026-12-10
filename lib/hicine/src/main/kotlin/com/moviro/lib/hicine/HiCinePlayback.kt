package com.moviro.lib.hicine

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




    data class Card(
        val id: String? = null,
        val title: String? = null,
        val year: Int? = null,
        val kind: String? = null,
        val poster: String? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class Row(val title: String? = null, val items: List<Card>? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class HomeResponse(val rows: List<Row>? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class BrowseResponse(
        val items: List<Card>? = null,
        val hasMore: Boolean? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class SearchReply(val items: List<Card>? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class Meta(
        val poster: String? = null,
        val description: String? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class Group(
        val head: String? = null,
        val season: Int? = null,
        val quality: String? = null,
        val size: String? = null,
        val k: String? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class TitleResponse(
        val title: String? = null,
        val year: Int? = null,
        val kind: String? = null,
        val imdb: String? = null,
        val plot: String? = null,
        val groups: List<Group>? = null,
        val meta: Meta? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class Host(
        val id: String? = null,
        val name: String? = null,
        val k: String? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class GroupItem(
        val ep: Int? = null,
        val hosts: List<Host>? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class GroupResponse(val items: List<GroupItem>? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class DlOption(
        val id: String? = null,
        val name: String? = null,
        val kind: String? = null,
        val k: String? = null,
        val ks: String? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class DlResponse(val options: List<DlOption>? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class GoResponse(val url: String? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class LinkPayload(
        val id: String = "",
        val season: Int? = null,
        val ep: Int? = null
    )


    class Slot(
        val group: Group,
        val hostKey: String,
        val options: List<DlOption>
    )


class HiCinePlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    companion object {
        const val DEFAULT_API = "https://hicine.biz"

        // the firebase entry can point at a host that stopped serving the api
        val FALLBACK_APIS = listOf("https://hicine.biz", "https://hicine.lol")

        @Volatile
        var API = DEFAULT_API

        @Volatile
        var domainChecked = false

        val SERVER_LABELS = mapOf(
            "fsl" to "FSL",
            "fsl2" to "FSLv2",
            "pixel" to "PixelDrain",
            "ten" to "10Gbps",
            "gdirect" to "G-Direct",
            "server1" to "Server 1",
            "gofile" to "Gofile"
        )

        // same order the site's player uses when it picks a server
        val OPTION_ORDER = listOf("pixel", "fsl2", "fsl", "server1", "ten", "gdirect")

        val HOST_ORDER = listOf("vcloud", "gdirect", "vdrive")

        // these only open an html download page, they cannot be played
        val PAGE_HOSTS = setOf("transferit", "buzzheavier", "vikingfile")

        // the dl endpoint tolerates a few parallel hits, go does not
        val dlGate = Semaphore(4)

        // go refuses everything when called in a burst and answers a lone call
        // after a pause, exactly like a person pressing download again would
        val goPace = Mutex()
        var goNotBefore = 0L
        var goGapMs = 550L
        const val GO_GAP_MIN = 450L
        const val GO_GAP_MAX = 2400L

        // when this many servers in a row stay dead the ip is throttled for now
        const val DEAD_STREAK_LIMIT = 8
        const val RESOLVE_BUDGET_MS = 50_000L

        val variantRegex = Regex(
            """(?i)\b(2160p|1440p|1080p|720p|480p|360p|4k|60fps|imax|10bit|8bit|""" +
                """x264|x265|h\.?264|h\.?265|hevc|av1|dv|hdr10\+|hdr10|hdr|sdr|""" +
                """ddp5\.1|dd5\.1|atmos|ddp|aac)\b"""
        )
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    suspend fun fetchJson(url: String): String? {
        return try {
            val text = app.get(url, headers = mapOf("Referer" to "$API/"), timeout = 12L).text
            text.takeIf { it.trimStart().startsWith("{") }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchGroup(k: String): List<GroupItem> {
        val text = fetchJson("$API/hapi/g?k=${URLEncoder.encode(k, "UTF-8")}") ?: return emptyList()
        return try {
            parseJson<GroupResponse>(text).items.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchDlOptions(k: String): List<DlOption> {
        val text = dlGate.withPermit {
            fetchJson("$API/hapi/dl?k=${URLEncoder.encode(k, "UTF-8")}")
        } ?: return emptyList()
        return try {
            parseJson<DlResponse>(text).options.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun <T> atGoPace(block: suspend () -> T): T = goPace.withLock {
        val wait = goNotBefore - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        val out = block()
        goNotBefore = System.currentTimeMillis() + goGapMs
        out
    }

    fun paceUp() {
        goGapMs = (goGapMs - 120L).coerceAtLeast(GO_GAP_MIN)
    }

    fun paceDown() {
        goGapMs = (goGapMs + 350L).coerceAtMost(GO_GAP_MAX)
    }

    suspend fun fetchGoUrl(key: String): String? {
        return atGoPace {
            val text = fetchJson("$API/hapi/go?k=${URLEncoder.encode(key, "UTF-8")}&m=u")
            val url = if (text == null) {
                null
            } else {
                try {
                    parseJson<GoResponse>(text).url?.takeIf { it.startsWith("http") }
                } catch (_: Exception) {
                    null
                }
            }
            if (url != null) paceUp() else paceDown()
            url
        }
    }

    // ks and k are two separate tickets for the same file, a refused
    // ks can still leave k playable so both get a chance
    suspend fun resolveOption(option: DlOption): String? {
        val short = option.ks?.takeIf { it.isNotBlank() }
        val long = option.k?.takeIf { it.isNotBlank() }
        if (short != null) {
            fetchGoUrl(short)?.let { return it }
        }
        if (long != null && long != short) {
            fetchGoUrl(long)?.let { return it }
        }
        return null
    }

    fun optionRank(id: String?): Int {
        val idx = OPTION_ORDER.indexOf(id)
        return if (idx < 0) OPTION_ORDER.size else idx
    }

    fun hostRank(id: String?): Int {
        val idx = HOST_ORDER.indexOf(id)
        return if (idx < 0) HOST_ORDER.size else idx
    }

    fun pixelDirect(pageUrl: String): String? {
        val id = pageUrl.substringBefore("?").trimEnd('/').substringAfterLast('/')
        if (id.length !in 5..15) return null
        return "https://pixeldrain.dev/api/file/$id"
    }

    fun variantLabel(head: String?): String {
        if (head.isNullOrBlank()) return ""
        val found = variantRegex.findAll(head).map { it.value.lowercase() }.distinct().toMutableList()
        if ("x265" in found) found.removeAll(listOf("hevc", "h.265", "h265"))
        if ("x264" in found) found.removeAll(listOf("h.264", "h264"))
        return found.joinToString(" ")
    }

    fun qualityValue(quality: String?): Int = when (quality?.lowercase()) {
        "2160p", "4k" -> Qualities.P2160.value
        "1440p" -> Qualities.P1440.value
        "1080p" -> Qualities.P1080.value
        "720p" -> Qualities.P720.value
        "480p" -> Qualities.P480.value
        "360p" -> Qualities.P360.value
        else -> Qualities.Unknown.value
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val payload = try {
            parseJson<LinkPayload>(data)
        } catch (_: Exception) {
            return false
        }
        if (payload.id.isBlank()) return false

        val text = fetchJson("$API/hapi/t?c=${URLEncoder.encode(payload.id, "UTF-8")}") ?: return false
        val detail = try {
            parseJson<TitleResponse>(text)
        } catch (_: Exception) {
            null
        } ?: return false

        // every group is a separate encode, the same quality can show up many times
        val all = detail.groups.orEmpty().filter { !it.k.isNullOrBlank() }
        val groups = if (payload.season != null) {
            all.filter { it.season == payload.season }.ifEmpty { all }
        } else {
            all
        }
        if (groups.isEmpty()) return false

        val slots = collectSlots(groups, payload.ep)
        if (slots.isEmpty()) return false

        resolveAndEmit(slots, subtitleCallback, callback)
        return true
    }

    suspend fun collectSlots(groups: List<Group>, ep: Int?): List<Slot> {
        return coroutineScope {
            groups.map { group ->
                async(Dispatchers.IO) {
                    val items = fetchGroup(group.k ?: return@async emptyList())
                    val scoped = if (ep != null) {
                        val exact = items.filter { it.ep == ep }
                        if (exact.isNotEmpty()) exact else items.filter { it.ep == null }
                    } else {
                        items.filter { it.ep == null }.ifEmpty { items.take(1) }
                    }
                    val item = scoped.firstOrNull() ?: return@async emptyList()
                    item.hosts.orEmpty()
                        .distinctBy { it.id }
                        .sortedBy { hostRank(it.id) }
                        .take(3)
                        .mapNotNull { host ->
                            val key = host.k?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                            val options = fetchDlOptions(key).filter {
                                it.id !in PAGE_HOSTS && (!it.k.isNullOrBlank() || !it.ks.isNullOrBlank())
                            }
                            if (options.isEmpty()) null else Slot(group, key, options)
                        }
                }
            }.flatMap { it.await() }
        }
    }

    suspend fun resolveAndEmit(
        slots: List<Slot>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        // every encode gets its best server before any encode gets a second one,
        // so a short allowance still covers every quality
        val targets = slots.flatMap { slot ->
            slot.options.sortedBy { optionRank(it.id) }.map { slot to it }
        }.sortedBy { (_, option) -> optionRank(option.id) }

        val deadline = System.currentTimeMillis() + RESOLVE_BUDGET_MS
        val failed = mutableListOf<Pair<Slot, DlOption>>()
        var deadStreak = 0

        coroutineScope {
            for ((slot, option) in targets) {
                if (deadStreak >= DEAD_STREAK_LIMIT || System.currentTimeMillis() > deadline) break
                val url = resolveOption(option)
                if (url == null) {
                    failed.add(slot to option)
                    deadStreak++
                    continue
                }
                deadStreak = 0
                async(Dispatchers.IO) {
                    emitResolved(
                        option, url, variantLabel(slot.group.head),
                        slot.group.quality, slot.group.size, subtitleCallback, callback
                    )
                }
            }
        }

        if (failed.isEmpty() || System.currentTimeMillis() > deadline) return
        retryWithFreshKeys(failed, deadline, subtitleCallback, callback)
    }

    suspend fun retryWithFreshKeys(
        failed: List<Pair<Slot, DlOption>>,
        deadline: Long,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        // dl mints new keys on every call, so the ids that came back
        // dead get one more round from a fresh batch
        val wanted = failed.groupBy({ it.first }, { it.second.id })
        var misses = 0
        coroutineScope {
            for ((slot, ids) in wanted) {
                if (System.currentTimeMillis() > deadline || misses >= 3) break
                val fresh = fetchDlOptions(slot.hostKey).filter { it.id in ids }
                if (fresh.isEmpty()) continue
                for (option in fresh) {
                    if (System.currentTimeMillis() > deadline) return@coroutineScope
                    val url = resolveOption(option)
                    if (url == null) {
                        misses++
                    } else {
                        misses = 0
                        async(Dispatchers.IO) {
                            emitResolved(
                                option, url, variantLabel(slot.group.head),
                                slot.group.quality, slot.group.size, subtitleCallback, callback
                            )
                        }
                    }
                }
            }
        }
    }

    suspend fun emitResolved(
        option: DlOption,
        url: String,
        variant: String,
        quality: String?,
        size: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val id = option.id ?: ""
        val server = SERVER_LABELS[id] ?: option.name?.takeIf { it.isNotBlank() } ?: id.ifBlank { "Server" }
        when {
            id == "pixel" || url.contains("pixeldrain.dev/u/") -> {
                pixelDirect(url)?.let { emit(it, server, variant, quality, size, callback) }
            }
            id == "gofile" || url.contains("gofile.io") -> {
                try {
                    val collected = mutableListOf<ExtractorLink>()
                    loadExtractor(url, null, subtitleCallback) { collected.add(it) }
                    collected.forEach { link ->
                        emit(
                            link.url,
                            server,
                            variant,
                            quality,
                            size,
                            callback,
                            link.type,
                            link.headers.takeIf { it.isNotEmpty() },
                            link.referer
                        )
                    }
                } catch (_: Exception) {}
            }
            url.contains("transfer.it") || url.contains("bzzhr.co") ||
                url.contains("buzzheavier") || url.contains("vikingfile") -> Unit
            else -> emit(url, server, variant, quality, size, callback)
        }
    }

    suspend fun emit(
        url: String,
        server: String,
        variant: String,
        quality: String?,
        size: String?,
        callback: (ExtractorLink) -> Unit,
        type: ExtractorLinkType = ExtractorLinkType.VIDEO,
        headers: Map<String, String>? = null,
        referer: String? = null
    ) {
        val name = listOfNotNull(server, variant.ifBlank { null }, size?.let { "[$it]" })
            .joinToString(" ")
        callback(
            newExtractorLink("HiCine", name, url, type) {
                this.quality = qualityValue(quality)
                if (headers != null) this.headers = headers
                if (referer != null) this.referer = referer
            }
        )
    }

}
