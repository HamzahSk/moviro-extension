package com.moviro.lib.syrialive

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import com.lagradost.cloudstream3.utils.*

class SyriaLiveProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 data class CachedStream(
        val url: String,
        val referer: String,
        val type: ExtractorLinkType,
        val subName: String? = null,
        val headers: Map<String, String> = emptyMap()
    )

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = coroutineScope {
        val document = app.get(data).document
        val candidatePlayers = linkedSetOf<String>()

        document.select("#stream-iframe, .match-stream-box iframe").forEach { iframe ->
            val src = iframe.attr("data-litespeed-src")
                .ifBlank { iframe.attr("data-src") }
                .ifBlank { iframe.attr("src") }
            if (src.isNotBlank() && src != "about:blank") {
                candidatePlayers.add(fixUrl(src))
            }
        }

        document.selectFirst("#stream-open-link")?.attr("href")?.let { href ->
            if (href.isNotBlank()) {
                candidatePlayers.add(fixUrl(href))
            }
        }

        if (candidatePlayers.isEmpty()) return@coroutineScope false

        val streamCache = ConcurrentHashMap<String, CompletableDeferred<List<CachedStream>>>()
        var foundAny = false

        for (playerUrl in candidatePlayers) {
            try {
                val playerDoc = app.get(playerUrl).document
                val serverLinks = playerDoc.select("ul.aplr-menu li a.aplr-link")

                if (serverLinks.isNotEmpty()) {
                    val serverResults = serverLinks.mapIndexed { idx, link ->
                        async {
                            val sUrl = fixUrl(link.attr("href"))
                            val sName = link.text().trim().ifEmpty { "سيرفر ${idx + 1}" }
                            val streams = resolveStreamsWithCache(
                                url = sUrl,
                                referer = playerUrl,
                                depth = 0,
                                pathVisited = emptySet(),
                                streamCache = streamCache
                            )
                            sName to Pair(sUrl, streams)
                        }
                    }.awaitAll()

                    for ((sName, pair) in serverResults) {
                        val (sUrl, streams) = pair
                        if (streams.isNotEmpty()) {
                            streams.forEach { stream ->
                                val finalName = if (stream.subName != null) "$sName - ${stream.subName}" else sName
                                callback.invoke(
                                    newExtractorLink(
                                        source = this@SyriaLiveProviderPlayback.name,
                                        name = finalName,
                                        url = stream.url,
                                        type = stream.type
                                    ) {
                                        this.referer = stream.referer
                                        if (stream.headers.isNotEmpty()) {
                                            this.headers = stream.headers
                                        }
                                        this.quality = Qualities.P720.value
                                    }
                                )
                            }
                            foundAny = true
                        } else if (loadExtractor(sUrl, playerUrl, subtitleCallback, callback)) {
                            foundAny = true
                        }
                    }
                } else {
                    val streams = resolveStreamsWithCache(
                        url = playerUrl,
                        referer = data,
                        depth = 0,
                        pathVisited = emptySet(),
                        streamCache = streamCache
                    )
                    if (streams.isNotEmpty()) {
                        streams.forEach { stream ->
                            val finalName = stream.subName ?: "البث المباشر"
                            callback.invoke(
                                newExtractorLink(
                                    source = this@SyriaLiveProviderPlayback.name,
                                    name = finalName,
                                    url = stream.url,
                                    type = stream.type
                                ) {
                                    this.referer = stream.referer
                                    if (stream.headers.isNotEmpty()) {
                                        this.headers = stream.headers
                                    }
                                    this.quality = Qualities.P720.value
                                }
                            )
                        }
                        foundAny = true
                    } else if (loadExtractor(playerUrl, data, subtitleCallback, callback)) {
                        foundAny = true
                    }
                }
            } catch (e: Exception) {
            }
        }

        foundAny
    }

 suspend fun resolveStreamsWithCache(
        url: String,
        referer: String,
        depth: Int,
        pathVisited: Set<String>,
        streamCache: ConcurrentHashMap<String, CompletableDeferred<List<CachedStream>>>
    ): List<CachedStream> {
        if (url.isBlank() || depth > 6 || url in pathVisited) return emptyList()

        streamCache[url]?.let { return it.await() }

        val newDeferred = CompletableDeferred<List<CachedStream>>()
        val existing = streamCache.putIfAbsent(url, newDeferred)
        if (existing != null) {
            return existing.await()
        }

        val nextPath = pathVisited + url
        var resolved: List<CachedStream> = emptyList()

        try {
            val response = app.get(url, referer = referer)
            val rawHtml = response.text
            val decodedHtml = decodeHexEscapes(rawHtml)
            val siiirStreams = extractSiiirStreams(url, decodedHtml)
            if (siiirStreams.isNotEmpty()) {
                resolved = siiirStreams
            } else {
                val b64Regex = Regex(
                    """(?:AlbaPlayerControl|atob)\(\s*["']([A-Za-z0-9+/=]+)["']""",
                    RegexOption.IGNORE_CASE
                )
                val decodedExtra = b64Regex.findAll(decodedHtml).mapNotNull { m ->
                    runCatching {
                        Base64.decode(m.groupValues[1], Base64.DEFAULT)
                            .toString(Charsets.UTF_8)
                            .trim()
                    }.getOrNull()
                }.joinToString("\n")

                val searchContent = "$decodedHtml\n$decodedExtra"
                val streamRegex = Regex(
                    """https?://[^\s"'<>\\]+?\.(?:m3u8|mpd|mp4)(?:\?[^\s"'<>\\]*)?""",
                    RegexOption.IGNORE_CASE
                )

                val directStreams = streamRegex.findAll(searchContent).map { match ->
                    val streamUrl = match.value.replace("\\/", "/").trim()
                    val linkType = when {
                        streamUrl.contains(".mpd", ignoreCase = true) -> ExtractorLinkType.DASH
                        streamUrl.contains(".mp4", ignoreCase = true) -> ExtractorLinkType.VIDEO
                        else -> ExtractorLinkType.M3U8
                    }
                    CachedStream(url = streamUrl, referer = url, type = linkType)
                }.distinctBy { it.url }.toList()

                if (directStreams.isNotEmpty()) {
                    resolved = directStreams
                } else {
                    val doc = Jsoup.parse(decodedHtml, url)
                    val setUrlChannels = doc.select(".servers a[onclick*=setURL]").mapNotNull { btn ->
                        val chPath = Regex("""setURL\(\s*['"]([^'"]+)['"]""")
                            .find(btn.attr("onclick"))?.groupValues?.get(1)?.trim()
                        if (chPath.isNullOrBlank()) return@mapNotNull null
                        val chUrl = resolveRelativeUrl(url, chPath)
                        val chName = btn.text().trim().ifEmpty { "CH" }
                        chName to chUrl
                    }

                    if (setUrlChannels.isNotEmpty()) {
                        resolved = coroutineScope {
                            setUrlChannels.map { (chName, chUrl) ->
                                async {
                                    resolveStreamsWithCache(
                                        url = chUrl,
                                        referer = url,
                                        depth = depth + 1,
                                        pathVisited = nextPath,
                                        streamCache = streamCache
                                    ).map { st ->
                                        val combinedName = if (st.subName != null) "$chName - ${st.subName}" else chName
                                        st.copy(subName = combinedName)
                                    }
                                }
                            }.awaitAll().flatten().distinctBy { "${it.subName}|${it.url}" }
                        }
                    } else {
                        val nestedIframes = doc.select("iframe").mapNotNull { iframe ->
                            val src = iframe.attr("data-litespeed-src")
                                .ifBlank { iframe.attr("data-src") }
                                .ifBlank { iframe.attr("src") }
                            val fixed = resolveRelativeUrl(url, src)
                            if (fixed.isNotBlank() &&
                                fixed != "about:blank" &&
                                !fixed.contains("google") &&
                                !fixed.contains("facebook") &&
                                !fixed.contains("doubleclick")
                            ) fixed else null
                        }

                        val nestedResults = mutableListOf<CachedStream>()
                        for (iframeUrl in nestedIframes) {
                            nestedResults.addAll(
                                resolveStreamsWithCache(
                                    url = iframeUrl,
                                    referer = url,
                                    depth = depth + 1,
                                    pathVisited = nextPath,
                                    streamCache = streamCache
                                )
                            )
                        }
                        resolved = nestedResults.distinctBy { "${it.subName}|${it.url}" }
                    }
                }
            }
        } catch (e: Exception) {
            resolved = emptyList()
        } finally {
            newDeferred.complete(resolved)
        }

        return resolved
    }

 fun extractSiiirStreams(pageUrl: String, html: String): List<CachedStream> {
        if (!html.contains("tabsConfig") || !html.contains("_0x")) return emptyList()

        return runCatching {
            val encConfig = Regex("""var\s+_0x\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1) ?: return emptyList()
            val xorKey = Regex("""var\s+k\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1) ?: return emptyList()
            val encSecret = Regex("""var\s+_e\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1) ?: return emptyList()

            val configBytes = Base64.decode(encConfig, Base64.DEFAULT)
            val keyBytes = xorKey.toByteArray(Charsets.UTF_8)
            val jsonStr = buildString(configBytes.size) {
                for (i in configBytes.indices) {
                    val b = (configBytes[i].toInt() and 0xFF) xor (keyBytes[i % keyBytes.size].toInt() and 0xFF)
                    append(b.toChar())
                }
            }

            val secret = Base64.decode(encSecret, Base64.DEFAULT).toString(Charsets.UTF_8).trim()
            val json = JSONObject(jsonStr)
            val tabs = json.optJSONArray("tabs") ?: return emptyList()
            val activeDomains = jsonArrayToList(json.optJSONArray("activeDomains"))
            val cfDomains = jsonArrayToList(json.optJSONArray("cfDomains"))
            val cfPools = json.optJSONObject("cfPools")

            val parsedUrl = URL(pageUrl)
            val origin = "${parsedUrl.protocol}://${parsedUrl.authority}"
            val reqHeaders = mapOf("Origin" to origin)

            val results = mutableListOf<CachedStream>()

            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i) ?: continue
                val rawName = tab.optString("name", "Server ${i + 1}")
                val cleanName = rawName.replace(Regex("""\[flag:[^\]]+]"""), "").trim().ifEmpty { "Server ${i + 1}" }
                val rawPath = tab.optString("path").ifBlank { tab.optString("mobile_path") }.trim()
                if (rawPath.isBlank()) continue

                val streamUrl = buildSiiirSignedUrl(
                    rawPath = rawPath,
                    secret = secret,
                    activeDomains = activeDomains,
                    cfDomains = cfDomains,
                    cfPools = cfPools
                ) ?: continue

                results.add(
                    CachedStream(
                        url = streamUrl,
                        referer = "",
                        type = ExtractorLinkType.M3U8,
                        subName = cleanName,
                        headers = reqHeaders
                    )
                )
            }

            results
        }.getOrDefault(emptyList())
    }

 fun buildSiiirSignedUrl(
        rawPath: String,
        secret: String,
        activeDomains: List<String>,
        cfDomains: List<String>,
        cfPools: JSONObject?
    ): String? {
        var path = rawPath.trimStart('/')

        val cfwMatch = Regex("""^(cfw\d+)/(.+)$""").find(path)
        if (cfwMatch != null && cfPools != null) {
            val poolArr = jsonArrayToList(cfPools.optJSONArray(cfwMatch.groupValues[1]))
            if (poolArr.isNotEmpty()) {
                val domain = poolArr.random().trimEnd('/')
                val fullPath = "kooora/${cfwMatch.groupValues[2]}"
                return signPath(domain, fullPath, addM3u8IfRegular = false, secret = secret)
            }
        }

        if (path.startsWith("http://") || path.startsWith("https://")) {
            return path
        }

        if (path.startsWith("kooora/")) path = path.substring(7)
        if (path.startsWith("lc/")) path = "loco/${path.substring(3)}"

        val prefixMap = listOf(
            "nmx/" to "_nmx",
            "adx/" to "_adx",
            "tvv/" to "_tvv",
            "ttd/" to "_ttd",
            "am/" to "_hlv",
            "tw/" to "_hlv",
            "mx/" to "_mux",
            "bg/" to "_bg",
            "kc/" to "_kc",
            "loco/" to "_loco",
            "sc/" to "_sc"
        )

        var isCf = false
        var isSpecialQuality = false
        var finalPath = "kooora/$path"

        val matchedPrefix = prefixMap.firstOrNull { path.startsWith(it.first) }
        if (matchedPrefix != null) {
            val stripped = path.substring(matchedPrefix.first.length)
            finalPath = "kooora/${stripped}${matchedPrefix.second}_hd"
            isSpecialQuality = true
        } else if (path.startsWith("cf/")) {
            isCf = true
            finalPath = "kooora/${path.substring(3)}"
        }

        val domainList = if (isCf && cfDomains.isNotEmpty()) cfDomains else activeDomains
        val domain = domainList.lastOrNull()?.trimEnd('/') ?: return null

        return signPath(domain, finalPath, addM3u8IfRegular = !isSpecialQuality, secret = secret)
    }

 fun signPath(
        domain: String,
        pathWithoutLeadingSlash: String,
        addM3u8IfRegular: Boolean,
        secret: String
    ): String {
        var tokenPath = pathWithoutLeadingSlash.trimStart('/')
        if (!tokenPath.startsWith("kooora/")) tokenPath = "kooora/$tokenPath"
        if (tokenPath.endsWith(".m3u8")) tokenPath = tokenPath.dropLast(5)

        val ts = System.currentTimeMillis() / 1000L
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val rnd4 = buildString(4) { repeat(4) { append(chars[Random.nextInt(chars.length)]) } }
        val nonce = rnd4 + (ts % 100000L).toString(36)
        val hexChars = "0123456789abcdef"
        val sid = buildString(32) { repeat(32) { append(hexChars[Random.nextInt(hexChars.length)]) } }
        val token = md5Hex(tokenPath + sid + secret)

        val urlPath = if (addM3u8IfRegular && !tokenPath.endsWith(".m3u8")) "$tokenPath.m3u8" else tokenPath
        return "$domain/$urlPath?ts=$ts&nonce=$nonce&token=$token&sid=$sid"
    }

 fun jsonArrayToList(arr: org.json.JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }

 fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

 fun decodeHexEscapes(input: String): String {
        if (!input.contains("\\x")) return input
        return Regex("""\\x([0-9a-fA-F]{2})""").replace(input) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }
    }

 fun resolveRelativeUrl(baseUrl: String, target: String): String {
        val trimmed = target.trim()
        if (trimmed.isBlank() || trimmed == "about:blank") return ""
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return runCatching { URL(URL(baseUrl), trimmed).toString() }.getOrElse { fixUrl(trimmed) }
    }

 fun fixUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> mainUrl.trimEnd('/') + trimmed
            else -> mainUrl.trimEnd('/') + "/" + trimmed
        }
    }
}
