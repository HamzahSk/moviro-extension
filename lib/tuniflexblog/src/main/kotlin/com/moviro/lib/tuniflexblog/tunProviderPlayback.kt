package com.moviro.lib.tuniflexblog

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLDecoder
import java.util.regex.Pattern
import com.lagradost.cloudstream3.utils.*

class tunProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (data.startsWith("tfworker:")) {
            val workerUrl = data.removePrefix("tfworker:").trimEnd('/')
            val workerHeaders = mapOf(
                "Origin" to "https://tunflixmovie.blogspot.com",
                "Referer" to "https://tunflixmovie.blogspot.com/",
                "Cache-Control" to "no-store"
            )
            val tokenJson = app.get("$workerUrl/token", headers = workerHeaders).text
            val token = Regex(""""token"\s*:\s*"([^"]+)"""").find(tokenJson)?.groupValues?.get(1)
            val ts = Regex(""""ts"\s*:\s*"?([^",}]+)"?""").find(tokenJson)?.groupValues?.get(1)?.trim()

            if (!token.isNullOrBlank() && !ts.isNullOrBlank()) {
                val proxyUrl = "$workerUrl/play?t=${encodeUrl(token)}&ts=$ts"
                val directUrl = "$proxyUrl&direct=1"

                callback.invoke(
                    newExtractorLink(
                        source = this.name,
                        name = "${this.name} - Direct",
                        url = directUrl,
                    ) {
                        referer = ""
                        quality = getQualityFromName("720p")
                    }
                )
                callback.invoke(
                    newExtractorLink(
                        source = this.name,
                        name = "${this.name} - Proxy",
                        url = proxyUrl,
                    ) {
                        referer = "https://tunflixmovie.blogspot.com/"
                        quality = getQualityFromName("720p")
                    }
                )
                return true
            }
            return false
        }

        if (data.contains("wixstatic.com")) {
            var cleanBaseUrl = data
            val regex = "/(1080p|720p|480p|360p)/mp4/file\\.mp4\\??.*".toRegex()
            cleanBaseUrl = cleanBaseUrl.replace(regex, "/")
            if (!cleanBaseUrl.endsWith("/")) {
                cleanBaseUrl += "/"
            }
            val qualities = listOf("1080p", "720p", "480p", "360p")
            val availableLinks = coroutineScope {
                qualities.map { q ->
                    async {
                        val videoUrl = "${cleanBaseUrl}${q}/mp4/file.mp4?fileUsed=false"
                        val ok = try {
                            val res = app.head(videoUrl)
                            res.code in 200..299
                        } catch (_: Exception) {
                            false
                        }
                        if (ok) q to videoUrl else null
                    }
                }.awaitAll().filterNotNull()
            }

            if (availableLinks.isNotEmpty()) {
                for ((q, videoUrl) in availableLinks) {
                    callback.invoke(
                        newExtractorLink(
                            source = this.name,
                            name = "${this.name} - $q",
                            url = videoUrl,
                        ) {
                            referer = ""
                            quality = getQualityFromName(q)
                        }
                    )
                }
            } else {
                val q = Regex("""/(1080p|720p|480p|360p)/""").find(data)?.groupValues?.get(1) ?: "720p"
                callback.invoke(
                    newExtractorLink(
                        source = this.name,
                        name = "${this.name} - $q",
                        url = data,
                    ) {
                        referer = ""
                        quality = getQualityFromName(q)
                    }
                )
            }
        } else {
            val guessedQuality = when {
                data.contains("1080p") -> "1080p"
                data.contains("720p") -> "720p"
                data.contains("480p") -> "480p"
                data.contains("360p") -> "360p"
                else -> "720p"
            }
            callback.invoke(
                newExtractorLink(
                    source = this.name,
                    name = "${this.name} - $guessedQuality",
                    url = data,
                ) {
                    referer = ""
                    quality = getQualityFromName(guessedQuality)
                }
            )
        }
        return true
    }

 fun encodeUrl(url: String): String {
        return java.net.URLEncoder.encode(url, "UTF-8")
    }
}
