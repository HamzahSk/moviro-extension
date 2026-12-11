package com.moviro.lib.egywatch

import android.util.Base64
import android.util.Log
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder
import java.security.SecureRandom
import com.lagradost.cloudstream3.utils.*

class EgyWatchProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val defaultUrl = "https://rn62mwg.com/egywatchapp/public/api"

 val fallbackUrl = "https://gateway.egywatch.live/egywatchapp/public/api"

 val appHeaders = mapOf(
        "User-Agent" to "EasyPlex/5.0.0 (Android)",
        "packagename" to "com.linkletter.app",
        "Accept" to "application/json",
        "x-app-id" to "Egywatch-mobile",
        "x-platform" to "android"
    )

 var cachedHostsConfig: List<HostConfigItem>? = null

 suspend fun safeGet(url: String, headers: Map<String, String> = appHeaders): NiceResponse {
        return try {
            val res = app.get(url, headers = headers)
            if (res.isSuccessful && !res.text.contains("not found", ignoreCase = true)) res else throw Exception()
        } catch (e: Exception) {
            val targetFallback = if (url.contains(fallbackUrl)) defaultUrl else fallbackUrl
            val altUrl = when {
                url.contains(mainUrl) -> url.replace(mainUrl, targetFallback)
                url.contains(defaultUrl) -> url.replace(defaultUrl, fallbackUrl)
                else -> url
            }
            app.get(altUrl, headers = headers)
        }
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val videos = if (data.startsWith("http")) {
            val res = safeGet(data, headers = appHeaders).parsedSafe<MediaDetail>()
            res?.videos ?: emptyList()
        } else {
            try {
                parseJson<Array<Video>>(data).toList()
            } catch (e: Exception) {
                emptyList()
            }
        }

        val hostsRules = getHostsRules()

        videos.parallelMap { video ->
            val link = video.link ?: return@parallelMap
            val serverName = video.server ?: "سيرفر"
            val customHeader = video.header ?: ""
            val videoUserAgent = video.useragent ?: ""

            if (link.contains("cdnlink.developer-pro.workers.dev")) {
                callback.invoke(
                    newExtractorLink(name = serverName, source = name, url = link) {
                        this.quality = getQualityFromName(serverName)
                    }
                )
                return@parallelMap
            }

            val matchedRule = hostsRules.firstOrNull { rule ->
                val rawPattern = rule.regexPattern ?: return@firstOrNull false
                try {
                    val cleanPattern = rawPattern
                        .replace("\\/", "/")
                        .replace("googlefasV", "googlefas[A-Za-z]")
                    Regex(cleanPattern, RegexOption.IGNORE_CASE).containsMatchIn(link)
                } catch (e: Exception) {
                    false
                }
            }

            val cleanHeaders = getCleanHeaders(customHeader, videoUserAgent, matchedRule?.referer)

            if (matchedRule == null && (link.contains(".m3u8") || link.contains(".mp4"))) {
                callback.invoke(
                    newExtractorLink(name = serverName, source = name, url = link) {
                        this.referer = cleanHeaders["referer"] ?: ""
                        this.headers = cleanHeaders
                        this.quality = getQualityFromName(serverName)
                    }
                )
                return@parallelMap
            }

            var resolved = false

            if (matchedRule != null) {
                resolved = resolveWithBaseVedEngine(link, serverName, cleanHeaders, matchedRule, callback)
            }

            if (!resolved) {
                resolved = loadExtractor(link, subtitleCallback, callback)
            }

            if (!resolved) {
                fallbackRegexExtract(link, serverName, cleanHeaders, callback)
            }
        }

        return true
    }

 fun getCleanHeaders(
        rawHeader: String?,
        rawUserAgent: String?,
        ruleReferer: String?
    ): Map<String, String> {
        val headers = mutableMapOf<String, String>()

        val ua = rawUserAgent?.takeIf { it.isNotBlank() }
            ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
        headers["user-agent"] = ua.trim()

        if (!rawHeader.isNullOrBlank()) {
            for (part in rawHeader.split("|")) {
                val token = part.trim()
                if (token.isEmpty()) continue

                if (token.startsWith("http://", true) || token.startsWith("https://", true)) {
                    headers["referer"] = token
                } else if (token.contains(":")) {
                    val key = token.substringBefore(":").trim().lowercase()
                    val value = token.substringAfter(":").trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) {
                        headers[key] = value
                    }
                }
            }
        }

        if (!headers.containsKey("referer") && !ruleReferer.isNullOrBlank() && ruleReferer.startsWith("http", true)) {
            headers["referer"] = ruleReferer.trim()
        }

        return headers
    }

 suspend fun <A, B> Iterable<A>.parallelMap(f: suspend (A) -> B): List<B> = coroutineScope {
        map { async { f(it) } }.awaitAll()
    }

 suspend fun getHostsRules(): List<HostConfigItem> {
        if (cachedHostsConfig != null) return cachedHostsConfig!!
        return try {
            val text = safeGet(
                "$mainUrl/hosts/config",
                headers = mapOf("User-Agent" to "okhttp/5.0.0-alpha.6", "Accept" to "application/json")
            ).text

            val array = parseJson<Array<HostConfigItem>>(text).toList()
            cachedHostsConfig = array
            cachedHostsConfig!!
        } catch (e: Exception) {
            emptyList()
        }
    }

 suspend fun resolveWithBaseVedEngine(
        link: String,
        serverName: String,
        cleanHeaders: Map<String, String>,
        rule: HostConfigItem,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val enabledParts = rule.enableded?.split("|") ?: emptyList()
            val postUrl = enabledParts.getOrNull(1)?.takeIf { it.startsWith("http") }
            val urlSite = rule.urlsite

            if (postUrl != null) {
                val html = app.get(link, headers = cleanHeaders).text
                val postHeaders = mapOf(
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "User-Agent" to "okhttp/5.0.0-alpha.6"
                )

                val postResponse = app.post(
                    postUrl,
                    data = mapOf("content" to html, "url" to link),
                    headers = postHeaders
                ).text

                if (parseAndEmitLinks(postResponse, serverName, cleanHeaders, callback)) {
                    return true
                }
            }

            if (!urlSite.isNullOrEmpty() && (urlSite.endsWith("=") || urlSite.endsWith("api="))) {
                val getApiUrl = "$urlSite$link"
                val apiRes = app.get(getApiUrl, headers = mapOf("User-Agent" to "okhttp/5.0.0-alpha.6")).text
                if (parseAndEmitLinks(apiRes, serverName, cleanHeaders, callback)) {
                    return true
                }
            }

            val sitePattern = rule.site
            if (!sitePattern.isNullOrEmpty()) {
                val html = app.get(link, headers = cleanHeaders).text
                val cleanSitePattern = sitePattern.replace("\\/", "/")
                val regex = Regex("""sources.*(https?:[^"']+)"""", RegexOption.IGNORE_CASE)
                val match = regex.find(html) ?: Regex("""file\s*:\s*["']([^"']+)["']""").find(html)

                val streamUrl = match?.groups?.get(1)?.value
                if (!streamUrl.isNullOrEmpty() && (streamUrl.startsWith("http://") || streamUrl.startsWith("https://"))) {
                    callback.invoke(
                        newExtractorLink(name = "$serverName (Direct)", source = name, url = streamUrl) {
                            this.referer = cleanHeaders["referer"] ?: ""
                            this.headers = cleanHeaders
                            this.quality = getQualityFromName(serverName)
                        }
                    )
                    return true
                }
            }

            false
        } catch (e: Exception) {
            false
        }
    }

 suspend fun parseAndEmitLinks(
        responseBody: String,
        serverName: String,
        cleanHeaders: Map<String, String>,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var foundAny = false
        val cleanBody = responseBody.replace("\\/", "/").trim()
        val labelMatches = Regex("""file\s*:\s*["']([^"']+)["']\s*,\s*label\s*:\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(cleanBody).toList()

        if (labelMatches.isNotEmpty()) {
            for (match in labelMatches) {
                val streamUrl = match.groups[1]?.value ?: continue
                val qualityStr = match.groups[2]?.value ?: "Auto"

                callback.invoke(
                    newExtractorLink(name = "$serverName ($qualityStr)", source = name, url = streamUrl) {
                        this.referer = cleanHeaders["referer"] ?: ""
                        this.headers = cleanHeaders
                        this.quality = getQualityFromName(qualityStr)
                    }
                )
                foundAny = true
            }
            if (foundAny) return true
        }
        try {
            val jsonRes = JSONObject(cleanBody)
            if (jsonRes.optString("status") == "success") {
                val filteredContent = jsonRes.optJSONArray("filtered_content")
                val qualityArray = jsonRes.optJSONArray("Quality")

                if (filteredContent != null && filteredContent.length() > 0) {
                    for (i in 0 until filteredContent.length()) {
                        val streamUrl = filteredContent.optString(i)
                        if (streamUrl.isNotEmpty()) {
                            val qualityStr = qualityArray?.optString(i) ?: "Normal"
                            callback.invoke(
                                newExtractorLink(name = "$serverName ($qualityStr)", source = name, url = streamUrl) {
                                    this.referer = cleanHeaders["referer"] ?: ""
                                    this.headers = cleanHeaders
                                    this.quality = getQualityFromName(qualityStr)
                                }
                            )
                            foundAny = true
                        }
                    }
                }
            } else if (jsonRes.has("file")) {
                val streamUrl = jsonRes.optString("file")
                if (streamUrl.isNotEmpty()) {
                    callback.invoke(
                        newExtractorLink(name = "$serverName (Auto)", source = name, url = streamUrl) {
                            this.referer = cleanHeaders["referer"] ?: ""
                            this.headers = cleanHeaders
                            this.quality = getQualityFromName(serverName)
                        }
                    )
                    foundAny = true
                }
            }
        } catch (e: Exception) {
        }
        if (foundAny) return true
        val universalVideoRegex = Regex("""https?://[^\s"'<>\\]+?\.(?:m3u8|mp4|mkv)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
        val extractedVideoUrls = universalVideoRegex.findAll(cleanBody)
            .map { it.value }
            .distinct()
            .toList()

        if (extractedVideoUrls.isNotEmpty()) {
            for (streamUrl in extractedVideoUrls) {
                callback.invoke(
                    newExtractorLink(
                        name = "$serverName (Direct)",
                        source = name,
                        url = streamUrl
                    ) {
                        this.referer = cleanHeaders["referer"] ?: ""
                        this.headers = cleanHeaders
                        this.quality = getQualityFromName(serverName)
                    }
                )
                foundAny = true
            }
        }

        return foundAny
    }

 suspend fun fallbackRegexExtract(
        link: String,
        serverName: String,
        cleanHeaders: Map<String, String>,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            val html = app.get(link, headers = cleanHeaders).text
            val videoRegex = Regex("""(?:file|src)\s*:\s*["'](https?://[^"']+\.(?:m3u8|mp4)[^"']*)["']""")
            val match = videoRegex.find(html)
            val extractedUrl = match?.groups?.get(1)?.value

            if (extractedUrl != null) {
                callback.invoke(
                    newExtractorLink(name = "$serverName (Auto)", source = name, url = extractedUrl) {
                        this.referer = cleanHeaders["referer"] ?: ""
                        this.headers = cleanHeaders
                        this.quality = getQualityFromName(serverName)
                    }
                )
            }
        } catch (e: Exception) {
        }
    }

@JsonIgnoreProperties(ignoreUnknown = true)
    data class HostConfigItem(
        @JsonProperty("host_id") val hostId: String?,
        @JsonProperty("regex_pattern") val regexPattern: String?,
        @JsonProperty("resolver_class") val resolverClass: String?,
        @JsonProperty("site") val site: String?,
        @JsonProperty("referer") val referer: String?,
        @JsonProperty("enableded") val enableded: String?,
        @JsonProperty("urlsite") val urlsite: String?,
        @JsonProperty("useragent") val useragent: String?
    )

@JsonIgnoreProperties(ignoreUnknown = true)
    data class MediaDetail(
        @JsonProperty("id") val id: Int?,
        @JsonProperty("title") val title: String?,
        @JsonProperty("name") val name: String?,
        @JsonProperty("overview") val overview: String?,
        @JsonProperty("biography") val biography: String?,
        @JsonProperty("profile_path") val profilePath: String?,
        @JsonProperty("poster_path") val posterPath: String?,
        @JsonProperty("release_date") val releaseDate: String?,
        @JsonProperty("first_air_date") val firstAirDate: String?,
        @JsonProperty("vote_average") val voteAverage: Double?,
        @JsonProperty("videos") val videos: List<Video>?,
        @JsonProperty("seasons") val seasons: List<Season>?
    )

@JsonIgnoreProperties(ignoreUnknown = true)
    data class Season(
        @JsonProperty("id") val id: Int?,
        @JsonProperty("season_number") val seasonNumber: Int?
    )

@JsonIgnoreProperties(ignoreUnknown = true)
    data class Video(
        @JsonProperty("server") val server: String?,
        @JsonProperty("link") val link: String?,
        @JsonProperty("header") val header: String?,
        @JsonProperty("useragent") val useragent: String?
    )
}
