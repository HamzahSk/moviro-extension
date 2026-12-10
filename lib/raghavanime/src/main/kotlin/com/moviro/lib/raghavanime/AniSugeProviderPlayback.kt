package com.moviro.lib.raghavanime

import com.moviro.lib.kwikextractor.KwikExtractor
import com.moviro.lib.anisuge.*
import com.moviro.lib.megaplay.MegaPlayHelper
import android.util.Base64
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.network.CloudflareKiller
import org.jsoup.Jsoup
import java.net.URLEncoder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException




    data class EpsResponse(
        @JsonProperty("status") val status: Int? = null,
        @JsonProperty("result") val result: String? = null
    )


    data class ServerInfoResponse(
        @JsonProperty("status") val status: Int? = null,
        @JsonProperty("result") val result: ServerInfoResult? = null
    )


    data class ServerInfoResult(
        @JsonProperty("url") val url: String? = null
    )

class AniSugeProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val cfKiller = CloudflareKiller()
    val kwikExtractor by lazy { KwikExtractor() }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = coroutineScope {
        if (!data.startsWith("https://")) return@coroutineScope false
        val parts = data.split("|")
        if (parts.size < 5) return@coroutineScope false
        val baseUrl = parts[0]
        val epNum = parts[2]
        val dataIds = parts[3]
        val malId = parts.getOrNull(4)
        val slug = parts.getOrNull(5) ?: epNum
        val timestamp = parts.getOrNull(6)
        val selectedType = parts.last()

        var anyLoaded = false

        try {
            if (loadLegacyServers(baseUrl, dataIds, selectedType, subtitleCallback, callback)) {
                anyLoaded = true
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        }

        if (!malId.isNullOrBlank() && !timestamp.isNullOrBlank()) {
            try {
                if (loadMapperSources(baseUrl, malId, slug, timestamp, selectedType, subtitleCallback, callback)) {
                    anyLoaded = true
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }

        anyLoaded
    }

    suspend fun loadLegacyServers(
        baseUrl: String,
        dataIds: String,
        selectedType: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = coroutineScope {
        val encodedIds = URLEncoder.encode(dataIds, "UTF-8")
        val serverListResponseText = app.get(
            url = "$baseUrl/ajax/server/list?servers=$encodedIds",
            headers = mapOf(
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
                "Referer" to "$baseUrl/watch/",
                "X-Requested-With" to "XMLHttpRequest"
            ),
            interceptor = cfKiller
        ).text

        val serverListJson = parseJson<EpsResponse>(serverListResponseText)
        val serverListHtml = serverListJson.result ?: return@coroutineScope false
        val serverListSoup = Jsoup.parse(serverListHtml)

        val serverTypes = serverListSoup.select(".server-type")
        val serversToLoad = mutableListOf<Pair<String, String>>()

        for (st in serverTypes) {
            val typeAttr = st.attr("data-type")
            val isMatch = if (selectedType == "sub") {
                typeAttr == "sub" || typeAttr == "hsub" || typeAttr == "h-sub" || typeAttr == "raw"
            } else {
                typeAttr == "dub" || typeAttr == "adub" || typeAttr == "a-dub"
            }
            if (!isMatch) continue

            for (s in st.select(".server")) {
                val linkId = s.attr("data-link-id") ?: continue
                val serverName = s.selectFirst("span")?.text()?.trim() ?: "Unknown Server"
                serversToLoad.add(Pair(serverName, linkId))
            }
        }

        if (serversToLoad.isEmpty()) return@coroutineScope false

        val loadedResults = serversToLoad.map { (serverName, linkId) ->
            async {
                var loadedSingle = false
                val wrappedCallback: (ExtractorLink) -> Unit = { link ->
                    loadedSingle = true
                    callback(link)
                }
                try {
                    val serverInfoText = app.get(
                        url = "$baseUrl/ajax/server?get=${URLEncoder.encode(linkId, "UTF-8")}",
                        headers = mapOf(
                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
                            "Referer" to "$baseUrl/watch/",
                            "X-Requested-With" to "XMLHttpRequest"
                        ),
                        interceptor = cfKiller
                    ).text

                    val serverInfoJson = parseJson<ServerInfoResponse>(serverInfoText)
                    val playerUrl = serverInfoJson.result?.url ?: return@async false

                    if (resolveEmbed(playerUrl, baseUrl, serverName, selectedType, subtitleCallback, wrappedCallback)) {
                        loadedSingle = true
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
                loadedSingle
            }
        }.awaitAll()

        loadedResults.any { it }
    }

    suspend fun loadMapperSources(
        baseUrl: String,
        malId: String,
        slug: String,
        timestamp: String,
        selectedType: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val providers = AniSugeMapper.fetchProviders(malId, slug, timestamp) ?: return false

        var anyLoaded = false
        for ((providerKey, subDub) in providers) {
            val displayName = AniSugeMapper.displayProviderName(providerKey)
            val entry = if (selectedType == "dub") subDub.second else subDub.first
            if (entry == null) continue

            val streamUrl = entry.url
            if (streamUrl != null) {
                var embedUrl: String? = null
                try {
                    val serverInfoText = app.get(
                        url = "$baseUrl/ajax/server?get=${URLEncoder.encode(streamUrl, "UTF-8")}",
                        headers = mapOf(
                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
                            "Referer" to "$baseUrl/watch/",
                            "X-Requested-With" to "XMLHttpRequest"
                        )
                    ).text
                    val serverInfoJson = parseJson<ServerInfoResponse>(serverInfoText)
                    embedUrl = serverInfoJson.result?.url
                } catch (_: Exception) {}
                if (embedUrl.isNullOrBlank()) embedUrl = streamUrl

                try {
                    if (resolveEmbed(embedUrl, baseUrl, displayName, selectedType, subtitleCallback, callback)) {
                        anyLoaded = true
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            }

            for ((qualityLabel, paheUrl) in entry.downloads) {
                try {
                    val kwikUrl = PaheDownloadResolver.resolveKwikUrl(paheUrl) ?: continue
                    val resolved = kwikExtractor.resolve(kwikUrl, paheUrl) ?: continue
                    val (playUrl, kwikPage) = resolved
                    val qualityInt = qualityLabel.filter { it.isDigit() }.toIntOrNull()
                    callback.invoke(
                        newExtractorLink(
                            name,
                            "$name $displayName $qualityLabel",
                            playUrl,
                            if (playUrl.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.quality = qualityInt ?: Qualities.Unknown.value
                            this.referer = kwikPage
                            this.headers = mapOf("Referer" to kwikPage)
                        }
                    )
                    anyLoaded = true
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            }
        }
        return anyLoaded
    }

    suspend fun resolveEmbed(
        playerUrl: String,
        baseUrl: String,
        serverName: String,
        audioType: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (playerUrl.contains("plyr.php#")) {
            val b64 = playerUrl.substringAfter("#").substringBefore("#")
            val decodedUrl = try {
                String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
            } catch (e: Exception) {
                ""
            }
            if (decodedUrl.isNotBlank()) {
                callback.invoke(
                    newExtractorLink(
                        serverName,
                        "$name $serverName",
                        decodedUrl,
                        if (decodedUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "https://gogoanime.me.uk/"
                    }
                )
                return true
            }
        }

        val embedHost = Regex("""https?://([^/]+)""").find(playerUrl)?.groupValues?.get(1) ?: ""
        val isMegaplayClone = embedHost.contains("megaplay") ||
                embedHost.contains("vidwish") ||
                embedHost.contains("vidtube") ||
                embedHost.contains("vidstream") ||
                embedHost.contains("vidplay")

        if (isMegaplayClone) {
            val stream = MegaPlayHelper.resolveStream(playerUrl, "$baseUrl/", name)
            if (stream != null) {
                return MegaPlayHelper.emitLinks(
                    name, "$name $serverName", stream.m3u8, "https://$embedHost/",
                    stream.subtitles, subtitleCallback, callback, audioType = audioType
                )
            }
            return false
        }

        val loaded = try {
            loadExtractor(playerUrl, "$baseUrl/", subtitleCallback, callback)
        } catch (e: Exception) {
            false
        }
        if (!loaded) {
            try {
                val resolver = com.lagradost.cloudstream3.network.WebViewResolver(
                    interceptUrl = Regex("""(?i)\.(m3u8|mp4)(?:\?|$)"""),
                    additionalUrls = listOf(Regex("""(?i)\.(m3u8|mp4)(?:\?|$)""")),
                    script = """document.querySelector('button,[role="button"],.jw-icon-display,.vds-play-button')?.click();""",
                    useOkhttp = false,
                    timeout = 30_000L
                )
                val resolved = RaghavPerf.withWebView { app.get(playerUrl, referer = "$baseUrl/", interceptor = resolver).url }
                when {
                    resolved.contains(".m3u8", ignoreCase = true) -> {
                        M3u8Helper.generateM3u8(
                            source = name,
                            streamUrl = resolved,
                            referer = playerUrl,
                            headers = mapOf(
                                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
                                "Referer" to "$playerUrl/"
                            )
                        ).forEach(callback)
                        return true
                    }
                    resolved.contains(".mp4", ignoreCase = true) -> {
                        callback.invoke(
                            newExtractorLink(
                                source = name,
                                name = "$name $serverName",
                                url = resolved,
                                type = ExtractorLinkType.VIDEO
                            ) {
                                quality = getQualityFromName(resolved)
                                this.headers = mapOf("Referer" to playerUrl)
                            }
                        )
                        return true
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
        return loaded
    }


}
