package com.moviro

import com.moviro.lib.remotedomains.FirebaseDomainHelper
import com.moviro.lib.raghavanime.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException

class RaghavAnidap : MainAPI() {
    private val playback = RaghavAnidapPlayback()
    override var mainUrl = "https://anidap.lol"
    override var name = "Anidap"
    override var lang = "en"
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    private val chadHost get() = mainUrl.replace("://", "://chad.")
    private val chadUrl get() = "$chadHost/rest/api"
    private val baseHeaders get() = mapOf("Referer" to "$mainUrl/home", "Accept" to "application/json")
    private val chadHeaders get() = mapOf("Referer" to "$mainUrl/", "Accept" to "application/json")

    private fun proxyHeaders(): Map<String, String> = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept" to "*/*",
        "Accept-Language" to "en-US,en;q=0.9",
        "Origin" to mainUrl,
        "Referer" to "$mainUrl/",
        "Sec-Fetch-Dest" to "empty",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Site" to "cross-site",
    )

    private fun normalizeTip(tip: String?): String? {
        if (tip.isNullOrBlank()) return null
        return tip.replace("Hard sub", "Hardsub")
            .replace("Soft sub", "Soft Sub")
    }

    private fun isHardsubProvider(tip: String?): Boolean =
        tip?.contains("Hard", ignoreCase = true) == true

    private fun qualityFromHeight(height: Int?): Int {
        val h = height ?: return Qualities.Unknown.value
        return when {
            h >= 2160 -> Qualities.P2160.value
            h >= 1440 -> Qualities.P1440.value
            h >= 1080 -> Qualities.P1080.value
            h >= 720 -> Qualities.P720.value
            h >= 480 -> Qualities.P480.value
            h >= 360 -> Qualities.P360.value
            else -> Qualities.Unknown.value
        }
    }

    private fun parseQualityToken(qualityStr: String?): Int {
        if (qualityStr.isNullOrBlank() || qualityStr.equals("auto", ignoreCase = true)) {
            return Qualities.Unknown.value
        }
        val height = Regex("(\\d{3,4})").find(qualityStr)?.groupValues?.get(1)?.toIntOrNull()
            ?: return Qualities.Unknown.value
        return qualityFromHeight(height)
    }

    private fun unwrapArray(root: com.fasterxml.jackson.databind.JsonNode): com.fasterxml.jackson.databind.JsonNode {
        if (root.isArray) return root
        val d = root.path("data")
        if (d.isArray) return d
        if (d.isObject && d.path("data").isArray) return d.path("data")
        if (root.path("results").isArray) return root
        return root
    }

    override suspend fun search(query: String): List<SearchResponse> {
        mainUrl = FirebaseDomainHelper.getDomain("anidap") ?: mainUrl
        if (query.length < 2) return emptyList()
        return try {
            val encoded = java.net.URLEncoder.encode(query, "UTF-8")
            val res = app.get("$mainUrl/api/anime/search?q=$encoded", headers = baseHeaders, timeout = 30L)
            val root = parseJson<com.fasterxml.jackson.databind.JsonNode>(res.text)
            val results = root.path("results")
            if (!results.isArray) emptyList()
            else results.mapNotNull { node ->
                val id = node.path("id").asText("")
                if (id.isBlank()) return@mapNotNull null
                val title = node.path("title").let { t ->
                    t.path("userPreferred").asText("").ifBlank { null }
                        ?: t.path("english").asText("").ifBlank { null }
                        ?: t.path("romaji").asText("").ifBlank { null }
                } ?: return@mapNotNull null
                newAnimeSearchResponse(title, "$mainUrl|$id", TvType.Anime) {
                    this.posterUrl = node.path("image").asText("").ifBlank { null }
                    addDubStatus(dubExist = true, subExist = true)
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        mainUrl = FirebaseDomainHelper.getDomain("anidap") ?: mainUrl
        val animeId = url.substringAfterLast("|").substringAfterLast("/").trim()
        if (animeId.isBlank()) return null

        return try {
            val detailRes = app.get("$mainUrl/api/anime/$animeId", headers = baseHeaders, timeout = 30L)
            val root = parseJson<com.fasterxml.jackson.databind.JsonNode>(detailRes.text)
            val data = root.path("data").let { if (it.isObject && it.size() > 0) it else root }

            val slug = data.path("id").asText("").ifBlank { animeId }
            val titles = data.path("titles")
            val title = titles.path("en").asText("").ifBlank { null }
                ?: data.path("titleEnglish").asText("").ifBlank { null }
                ?: data.path("titleRomaji").asText("").ifBlank { null }
                ?: titles.path("ja").asText("").ifBlank { null }
                ?: "Unknown"

            val cover = data.path("coverImage")
            val poster = cover.path("extraLarge").asText("").ifBlank { null }
                ?: cover.path("large").asText("").ifBlank { null }
            val banner = data.path("bannerImage").asText("").ifBlank { null }
            val plot = data.path("description").asText("").takeIf { it.isNotBlank() }
            val year = data.path("seasonYear").asInt(0).takeIf { it > 0 }
            val duration = data.path("duration").asInt(0).takeIf { it > 0 }
            val genres = data.path("genres")
                .mapNotNull { g -> g.path("name").asText("").takeIf { it.isNotBlank() } }
            val format = data.path("format").asText(data.path("type").asText("")).uppercase()

            data class Ep(
                val number: Int,
                val name: String?,
                val thumb: String?,
                val description: String?,
                val isFiller: Boolean,
                val hasSub: Boolean?,
                val hasDub: Boolean?,
            )

            val episodes: List<Ep>? = try {
                val epsRes = cfAppGetAnidap("$chadUrl/episodes?id=$slug", headers = chadHeaders)
                if (epsRes.code == 200) {
                    val arr = unwrapArray(parseJson<com.fasterxml.jackson.databind.JsonNode>(epsRes.text))
                    if (arr.isArray) arr.mapNotNull { e ->
                        val num = e.path("number").asInt(-1)
                        if (num < 1) null else Ep(
                            number = num,
                            name = e.path("titles").let { t ->
                                t.path("en").asText("").ifBlank { null }
                                    ?: t.path("x-jat").asText("").ifBlank { null }
                                    ?: t.path("ja").asText("").ifBlank { null }
                            },
                            thumb = e.path("img").asText("").ifBlank { null },
                            description = e.path("description").asText("").takeIf { it.isNotBlank() },
                            isFiller = e.path("isFiller").asBoolean(false),
                            hasSub = if (e.has("hasSub")) e.path("hasSub").asBoolean() else null,
                            hasDub = if (e.has("hasDub")) e.path("hasDub").asBoolean() else null,
                        )
                    } else null
                } else null
            } catch (e: Exception) {
                null
            }

            var ep1HasSub: Boolean? = null
            var ep1HasDub: Boolean? = null
            if (episodes == null || episodes.any { it.hasSub == null || it.hasDub == null }) {
                try {
                    val serversRes = cfAppGetAnidap("$chadUrl/servers?id=$slug&epNum=1", headers = chadHeaders)
                    if (serversRes.code == 200) {
                        val sRoot = parseJson<com.fasterxml.jackson.databind.JsonNode>(serversRes.text)
                        ep1HasSub = sRoot.path("subProviders").size() > 0
                        ep1HasDub = sRoot.path("dubProviders").size() > 0
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            }

            val totalEps = episodes?.maxOfOrNull { it.number }
                ?: data.path("episodeCount").asInt(0).takeIf { it > 0 }
                ?: data.path("episodes").asInt(0).takeIf { it > 0 }
                ?: 0

            val epByNumber = episodes?.associateBy { it.number } ?: emptyMap()

            fun episodeList(dub: Boolean): List<Episode> {
                val numbers: List<Int> = if (episodes != null) {
                    episodes.map { it.number }.filter { n ->
                        val e = epByNumber[n]
                        if (e == null) true
                        else if (dub) e.hasDub ?: (ep1HasDub ?: false)
                        else e.hasSub ?: (ep1HasSub ?: true)
                    }
                } else if (totalEps > 0) {
                    val anyEps = if (dub) ep1HasDub ?: false else ep1HasSub ?: true
                    if (anyEps) (1..totalEps).toList() else emptyList()
                } else emptyList()

                return numbers.map { n ->
                    val info = epByNumber[n]
                    val filler = if (info?.isFiller == true) " (Filler)" else ""
                    newEpisode("$mainUrl|$slug|$n|${if (dub) "dub" else "sub"}") {
                        this.name = info?.name?.let { "$it$filler" } ?: "Episode $n$filler"
                        this.episode = n
                        this.posterUrl = info?.thumb
                        this.description = info?.description
                    }
                }
            }

            val subEpisodes = episodeList(dub = false)
            val dubEpisodes = episodeList(dub = true)

            if (subEpisodes.isEmpty() && dubEpisodes.isEmpty()) {
                return newAnimeLoadResponse(title, url, TvType.Anime) {
                    this.posterUrl = poster
                    this.backgroundPosterUrl = banner
                    this.plot = plot
                    this.tags = genres
                    this.year = year
                    this.duration = duration
                }
            }

            val tvType = when {
                format == "MOVIE" && dubEpisodes.isNotEmpty() -> TvType.Anime
                format == "MOVIE" -> TvType.AnimeMovie
                format == "OVA" || format == "ONA" || format == "SPECIAL" -> TvType.OVA
                else -> TvType.Anime
            }

            newAnimeLoadResponse(title, url, tvType) {
                this.posterUrl = poster
                this.backgroundPosterUrl = banner
                this.plot = plot
                this.tags = genres
                this.year = year
                this.duration = duration
                if (subEpisodes.isNotEmpty()) addEpisodes(DubStatus.Subbed, subEpisodes)
                if (dubEpisodes.isNotEmpty()) addEpisodes(DubStatus.Dubbed, dubEpisodes)
            }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun loadLinksByAnilistId(
        anilistId: Int,
        episode: Int,
        isDub: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@RaghavAnidap.mainUrl
            name = this@RaghavAnidap.name
        }.loadLinksByAnilistId(anilistId, episode, isDub, subtitleCallback, callback)
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@RaghavAnidap.mainUrl
            name = this@RaghavAnidap.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

    private val serversCache = ConcurrentHashMap<String, Pair<Long, Map<String, List<ServerProvider>>>>()

    private suspend fun serversForEpisode(slug: String, epNum: String): Map<String, List<ServerProvider>> {
        val key = "$slug|$epNum"
        val cached = serversCache[key]
        if (cached != null && System.currentTimeMillis() - cached.first < 10 * 60_000L) {
            return cached.second
        }
        val out = try {
            val res = cfAppGetAnidap("$chadUrl/servers?id=$slug&epNum=$epNum", headers = chadHeaders)
            if (res.code == 200) {
                val root = parseJson<com.fasterxml.jackson.databind.JsonNode>(res.text)
                fun parseList(field: String): List<ServerProvider> {
                    val arr = root.path(field)
                    if (!arr.isArray) return emptyList()
                    return arr.mapNotNull { node ->
                        when {
                            node.isTextual -> ServerProvider(node.asText(), null)
                            node.isObject -> {
                                val id = node.path("id").asText("")
                                if (id.isBlank()) null else ServerProvider(id, node.path("tip").asText(""))
                            }
                            else -> null
                        }
                    }
                }
                fun withAdp(list: List<ServerProvider>): List<ServerProvider> =
                    if (list.any { it.id == "adp" }) list
                    else listOf(ServerProvider("adp", null)) + list
                mapOf(
                    "sub" to withAdp(parseList("subProviders")),
                    "dub" to withAdp(parseList("dubProviders")),
                )
            } else emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
        serversCache[key] = System.currentTimeMillis() to out
        return out
    }

    private suspend fun fetchSources(
        slug: String, epNum: String, type: String, providerId: String
    ): SourcesPayload? {
        return try {
            val res = cfAppGetAnidap(
                "$chadUrl/sources?id=$slug&epNum=$epNum&type=$type&providerId=$providerId",
                headers = chadHeaders
            )
            if (res.code != 200) return null
            val root = parseJson<com.fasterxml.jackson.databind.JsonNode>(res.text)
            val node = if (root.isObject && root.path("data").isObject &&
                root.path("data").has("sources")
            ) root.path("data") else root

            val srcArr = node.path("sources")
            if (!srcArr.isArray || srcArr.size() == 0) return null

            val sources = srcArr.mapNotNull { s ->
                val u = s.path("url").asText("")
                if (u.isBlank()) null else Triple(
                    u,
                    s.path("quality").asText("").ifBlank { null },
                    s.path("type").asText("").ifBlank { null },
                )
            }
            if (sources.isEmpty()) return null

            val tracks = node.path("tracks").let { t ->
                if (!t.isArray) node.path("subtitles") else t
            }
            val trackList = if (tracks.isArray) tracks.mapNotNull { t ->
                val u = t.path("url").asText("")
                if (u.isBlank()) null else Triple(
                    u,
                    t.path("label").asText(t.path("lang").asText("Subtitle")),
                    t.path("kind").asText("captions"),
                )
            } else emptyList()

            val headers = HashMap<String, String>()
            val headersNode = node.path("headers")
            if (headersNode.isObject) {
                headersNode.fieldNames().forEach { k ->
                    val value = headersNode.path(k).asText("")
                    if (value.isNotBlank()) headers[k] = value
                }
            }

            SourcesPayload(sources, trackList, headers)
        } catch (e: Exception) {
            null
        }
    }

    private fun validateHls(
        masterUrl: String,
        headers: Map<String, String>,
    ): List<AnidapUrl.Variant>? {
        val master = AnidapUrl.fetchText(masterUrl, headers) ?: return null
        if (!master.contains("#EXTM3U")) return null
        val variants = AnidapUrl.parseMaster(master, masterUrl)

        val probeTarget = variants.maxByOrNull { it.quality ?: 0 }?.url ?: masterUrl
        val playlist = AnidapUrl.fetchText(probeTarget, headers) ?: return null
        if (!playlist.contains("#EXTM3U")) return null

        val seg = AnidapUrl.firstSegment(playlist, probeTarget) ?: return null
        val bytes = AnidapUrl.fetchBytes(seg, headers) ?: return null
        if (!AnidapUrl.isVideoBytes(bytes)) return null

        return if (variants.isEmpty()) listOf(AnidapUrl.Variant(null, masterUrl)) else variants
    }

    private suspend fun emitSubtitles(
        payload: SourcesPayload,
        seen: MutableSet<String>,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        for ((rawUrl, label, kind) in payload.tracks) {
            val l = label.lowercase()
            if (kind.lowercase() == "thumbnails" || l == "thumbnails" || l == "thumbnail") continue
            var url = rawUrl
                .replace("https:///", "https://")
                .replace("http:///", "http://")
            if (!url.startsWith("http")) continue
            if (!seen.add(url)) continue
            val subHeaders = when {
                url.contains("lostproject.club") || url.contains("megaplay.buzz") ||
                    url.contains("vyrnex.top") ->
                    mapOf(
                        "Origin" to "https://megaplay.buzz",
                        "Referer" to "https://megaplay.buzz/",
                    )
                else -> payload.headers
            }
            try {
                subtitleCallback.invoke(newSubtitleFile(label, url) {
                    this.headers = subHeaders
                })
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    }

    private suspend fun resolveLinks(
        slug: String,
        epNum: String,
        type: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply { mainUrl = this@RaghavAnidap.mainUrl; name = this@RaghavAnidap.name }.resolveLinks(slug, epNum, type, subtitleCallback, callback)
    }

}
