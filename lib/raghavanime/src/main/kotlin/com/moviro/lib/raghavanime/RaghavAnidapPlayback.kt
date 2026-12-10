package com.moviro.lib.raghavanime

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




    data class ServerProvider(val id: String, val tip: String?)


    data class SourcesPayload(
        val sources: List<Triple<String, String?, String?>>,
        val tracks: List<Triple<String, String, String>>,
        val headers: Map<String, String>,
    )


class RaghavAnidapPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val chadHost get() = mainUrl.replace("://", "://chad.")
    val chadUrl get() = "$chadHost/rest/api"
    val chadHeaders get() = mapOf("Referer" to "$mainUrl/", "Accept" to "application/json")

    fun proxyHeaders(): Map<String, String> = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept" to "*/*",
        "Accept-Language" to "en-US,en;q=0.9",
        "Origin" to mainUrl,
        "Referer" to "$mainUrl/",
        "Sec-Fetch-Dest" to "empty",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Site" to "cross-site",
    )

    fun normalizeTip(tip: String?): String? {
        if (tip.isNullOrBlank()) return null
        return tip.replace("Hard sub", "Hardsub")
            .replace("Soft sub", "Soft Sub")
    }

    fun isHardsubProvider(tip: String?): Boolean =
        tip?.contains("Hard", ignoreCase = true) == true

    fun qualityFromHeight(height: Int?): Int {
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

    fun parseQualityToken(qualityStr: String?): Int {
        if (qualityStr.isNullOrBlank() || qualityStr.equals("auto", ignoreCase = true)) {
            return Qualities.Unknown.value
        }
        val height = Regex("(\\d{3,4})").find(qualityStr)?.groupValues?.get(1)?.toIntOrNull()
            ?: return Qualities.Unknown.value
        return qualityFromHeight(height)
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        mainUrl = FirebaseDomainHelper.getDomain("anidap") ?: mainUrl
        val rawParts = data.trim().split("|")
        val parts = if (rawParts.firstOrNull()?.startsWith("http") == true) rawParts.drop(1) else rawParts
        if (parts.size < 3) {
            return false
        }
        val slug = parts[0]
        val epNum = parts[1]
        val type = if (parts[2] == "dub") "dub" else "sub"
        return resolveLinks(slug, epNum, type, subtitleCallback, callback)
    }

    val serversCache = ConcurrentHashMap<String, Pair<Long, Map<String, List<ServerProvider>>>>()

    suspend fun serversForEpisode(slug: String, epNum: String): Map<String, List<ServerProvider>> {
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

    suspend fun fetchSources(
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

    fun validateHls(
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

    suspend fun emitSubtitles(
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

    suspend fun resolveLinks(
        slug: String,
        epNum: String,
        type: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val providers = serversForEpisode(slug, epNum)[type] ?: emptyList()
        if (providers.isEmpty()) return false

        val found = AtomicBoolean(false)
        val subSeen = ConcurrentHashMap.newKeySet<String>()
        coroutineScope {
            providers.map { provider ->
                async {
                    try {
                        val payload = fetchSources(slug, epNum, type, provider.id) ?: return@async
                        val tip = normalizeTip(provider.tip)
                        val hardsub = isHardsubProvider(tip)
                        val referer = payload.headers["Referer"] ?: payload.headers["referer"]

                        emitSubtitles(payload, subSeen, subtitleCallback)

                        for ((srcUrl, qualityToken, srcType) in payload.sources) {
                            val proxyUrl = AnidapUrl.transform(srcUrl, provider.id, referer)
                            val label = buildString {
                                append(name)
                                append(" - ")
                                append(provider.id)
                                if (hardsub) append(" (Hardsub)")
                            }

                            when {
                                AnidapUrl.looksLikeDash(srcUrl, srcType) -> {
                                    val bytes = AnidapUrl.fetchBytes(srcUrl, payload.headers, 1023)
                                    if (bytes != null && bytes.size > 512) {
                                        callback.invoke(
                                            newExtractorLink(name, label, srcUrl, type = ExtractorLinkType.VIDEO) {
                                                this.headers = payload.headers
                                                this.quality = parseQualityToken(qualityToken)
                                            }
                                        )
                                        found.set(true)
                                    }
                                }

                                AnidapUrl.looksLikeHls(srcUrl, srcType) -> {
                                    var variants = validateHls(srcUrl, payload.headers)
                                    var headers = payload.headers
                                    if (variants == null && proxyUrl != srcUrl) {
                                        val proxied = validateHls(proxyUrl, proxyHeaders())
                                        if (proxied != null) {
                                            variants = proxied
                                            headers = proxyHeaders()
                                        }
                                    }
                                    if (variants == null) continue

                                    for (v in variants) {
                                        val q = v.quality ?: parseQualityToken(qualityToken).takeIf {
                                            it != Qualities.Unknown.value
                                        }
                                        val labelWithQ = if (q != null) "$label ${q}p" else label
                                        callback.invoke(
                                            newExtractorLink(name, labelWithQ, v.url, type = ExtractorLinkType.M3U8) {
                                                this.headers = headers
                                                this.quality = qualityFromHeight(q)
                                            }
                                        )
                                    }
                                    found.set(true)
                                }

                                AnidapUrl.looksLikeMp4(srcUrl, srcType) -> {
                                    val bytes = AnidapUrl.fetchBytes(srcUrl, payload.headers, 2047)
                                    if (AnidapUrl.isVideoBytes(bytes)) {
                                        callback.invoke(
                                            newExtractorLink(name, label, srcUrl, type = ExtractorLinkType.VIDEO) {
                                                this.headers = payload.headers
                                                this.quality = parseQualityToken(qualityToken)
                                            }
                                        )
                                        found.set(true)
                                    } else if (proxyUrl != srcUrl) {
                                        val bytes2 = AnidapUrl.fetchBytes(proxyUrl, proxyHeaders(), 2047)
                                        if (AnidapUrl.isVideoBytes(bytes2)) {
                                            callback.invoke(
                                                newExtractorLink(name, label, proxyUrl, type = ExtractorLinkType.VIDEO) {
                                                    this.headers = proxyHeaders()
                                                    this.quality = parseQualityToken(qualityToken)
                                                }
                                            )
                                            found.set(true)
                                        }
                                    }
                                }

                                else -> {
                                    val refererForExtractor = payload.headers["Referer"]
                                        ?: payload.headers["referer"] ?: "$mainUrl/"
                                    val loaded = try {
                                        loadExtractor(srcUrl, refererForExtractor, subtitleCallback, callback)
                                    } catch (e: Exception) {
                                        false
                                    }
                                    if (loaded) {
                                        found.set(true)
                                    } else {
                                        val bytes = AnidapUrl.fetchBytes(srcUrl, payload.headers, 2047)
                                        if (AnidapUrl.isVideoBytes(bytes)) {
                                            callback.invoke(
                                                newExtractorLink(name, label, srcUrl, type = ExtractorLinkType.VIDEO) {
                                                    this.headers = payload.headers
                                                    this.quality = parseQualityToken(qualityToken)
                                                }
                                            )
                                            found.set(true)
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                    }
                }
            }.forEach { it.await() }
        }

        return found.get()
    }

    suspend fun loadLinksByAnilistId(
        anilistId: Int,
        episode: Int,
        isDub: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        mainUrl = FirebaseDomainHelper.getDomain("anidap") ?: mainUrl
        return try {
            val detailRes = app.get("$mainUrl/api/anime/$anilistId", headers = baseHeaders, timeout = 15L)
            val root = parseJson<com.fasterxml.jackson.databind.JsonNode>(detailRes.text)
            val data = root.path("data").let { if (it.isObject && it.size() > 0) it else root }
            val slug = data.path("id").asText("").ifBlank {
                data.path("slug").asText("")
            }.ifBlank { return false }
            resolveLinks(slug, episode.toString(), if (isDub) "dub" else "sub", subtitleCallback, callback)
        } catch (e: Exception) {
            false
        }
    }


    val baseHeaders get() = mapOf("Referer" to "$mainUrl/home", "Accept" to "application/json")

}
