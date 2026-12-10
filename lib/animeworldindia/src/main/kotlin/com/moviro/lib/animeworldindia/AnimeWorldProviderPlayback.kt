package com.moviro.lib.animeworldindia

import com.moviro.lib.remotedomains.FirebaseDomainHelper
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.app
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import org.jsoup.Jsoup
import java.net.URLEncoder




    data class ZephyrixVideo(
        @JsonProperty("videoSource") val videoSource: String? = null,
        @JsonProperty("securedLink") val securedLink: String? = null
    )


class AnimeWorldProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun loadFirebaseUrl() {
        FirebaseDomainHelper.getDomain("animeworldindia")?.takeIf { it.contains("animeworld") }?.let { mainUrl = it.trimEnd('/') }
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        loadFirebaseUrl()
        return try {
            val response = animeWorldGet(data)
            val doc = Jsoup.parse(response.text)

            val iframes = doc.select("iframe").mapNotNull { el ->
                val src = el.attr("data-src").ifBlank { el.attr("src") }
                if (src.isNotBlank()) src else null
            }.distinct()

            var found = false
            for (iframe in iframes) {
                if (iframe.contains("zephyrix") || iframe.contains("zephyrflick")) {
                    val resolved = resolveZephyrix(iframe, subtitleCallback, callback)
                    if (resolved) found = true
                }
            }
            found
        } catch (_: Exception) {
            false
        }
    }

    suspend fun resolveZephyrix(
        iframeUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val videoId = Regex("/video/([a-f0-9]+)").find(iframeUrl)?.groupValues?.get(1) ?: return false
            val playerBase = Regex("(https?://[^/]+)").find(iframeUrl)?.groupValues?.get(1) ?: return false

            val response = app.post(
                "$playerBase/player/index.php?data=$videoId&do=getVideo",
                data = mapOf("hash" to videoId, "r" to "$mainUrl/"),
                headers = mapOf(
                    "X-Requested-With" to "XMLHttpRequest",
                    "Origin" to playerBase,
                    "Referer" to "$playerBase/video/$videoId",
                    "Accept" to "application/json, text/javascript, */*; q=0.01"
                ),
                timeout = 30_000L
            )
            val video = parseJson<ZephyrixVideo>(response.text)
            // master.txt keeps every audio rendition (hin/tam/tel/eng/jpn) in one playlist
            val streamUrl = video.videoSource ?: video.securedLink ?: return false
            val absoluteUrl = if (streamUrl.startsWith("http")) streamUrl else playerBase + streamUrl

            val link = newExtractorLink(
                "Anime World India",
                "Anime World India",
                absoluteUrl,
                ExtractorLinkType.M3U8
            ) {
                this.quality = Qualities.Unknown.value
                this.referer = "$playerBase/"
                // stream cdn rejects requests that lack a browser UA and Accept header
                this.headers = mapOf(
                    "Accept" to "*/*",
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
                )
            }
            callback.invoke(link)
            true
        } catch (_: Exception) {
            false
        }
    }

}
