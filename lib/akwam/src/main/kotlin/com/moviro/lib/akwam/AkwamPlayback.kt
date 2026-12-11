package com.moviro.lib.akwam

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.Jsoup
import java.net.URLEncoder
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.getQualityFromName
import org.jsoup.nodes.Element
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import kotlin.Pair
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import com.lagradost.cloudstream3.utils.*

class AkwamPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 fun fixUrl(url: String): String {
        if (url.isBlank()) return ""
        val fullUrl = if (url.startsWith("http://") || url.startsWith("https://")) {
            url
        } else {
            "${mainUrl.trimEnd('/')}/${url.trimStart('/')}"
        }

        return try {
            val uri = java.net.URI(fullUrl)
            uri.toASCIIString()
        } catch (_: Exception) {
            try {
                val parts = fullUrl.split("://", limit = 2)
                val scheme = parts.getOrNull(0) ?: "https"
                val rest = parts.getOrNull(1) ?: fullUrl
                val host = rest.substringBefore("/")
                val pathAndQuery = rest.substringAfter("/", "")
                val path = pathAndQuery.substringBefore("?")
                val query = if (pathAndQuery.contains("?")) pathAndQuery.substringAfter("?") else null

                val encodedPath = path.split("/").joinToString("/") { segment ->
                    java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
                }
                val result = "$scheme://$host/$encodedPath"
                if (query != null) "$result?$query" else result
            } catch (_: Exception) {
                fullUrl
            }
        }
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val episodeUrl = fixUrl(data)
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            "Referer" to mainUrl
        )

        try {
            val mainDoc = app.get(episodeUrl, headers = headers).document
            val seenUrls = mutableSetOf<String>()
            val downloadElements = mainDoc.select("a.link-download, a[href*='/download/']")
            for (downloadEl in downloadElements) {
                try {
                    val downloadPageUrl = fixUrl(downloadEl.attr("href"))
                    if (downloadPageUrl.isBlank()) continue

                    val downloadDoc = app.get(downloadPageUrl, headers = mapOf("Referer" to episodeUrl)).document
                    val directLinks = downloadDoc.select("a[href*='downet.net'], a[href*='.mp4'], a.link-btn")

                    for (directEl in directLinks) {
                        val rawUrl = directEl.attr("href").trim()
                        if (rawUrl.isBlank() || rawUrl == downloadPageUrl || !rawUrl.startsWith("http")) continue
                        val directUrl = rawUrl.replace("https://", "http://").replace(" ", "%20")
                        if (!seenUrls.add(directUrl)) continue

                        val sizeText = downloadEl.selectFirst("span.font-size-14")?.text()?.trim() ?: ""
                        val linkName = if (sizeText.isNotEmpty()) "${this.name} ($sizeText)" else "${this.name} Server"

                        callback(
                            newExtractorLink(
                                source = this.name,
                                name = linkName,
                                url = directUrl
                            ) {
                                this.referer = downloadPageUrl
                                this.quality = Qualities.P720.value
                                this.type = ExtractorLinkType.VIDEO
                            }
                        )
                    }
                } catch (_: Exception) {}
            }
            val watchElements = mainDoc.select("a.link-show, a[href*='/watch/']")
            for (watchEl in watchElements) {
                try {
                    val watchPageUrl = fixUrl(watchEl.attr("href"))
                    if (watchPageUrl.isBlank()) continue

                    val watchDoc = app.get(watchPageUrl, headers = mapOf("Referer" to episodeUrl)).document
                    val sources = watchDoc.select("source[src], video[src]")

                    for (src in sources) {
                        val rawUrl = src.attr("src").trim()
                        if (rawUrl.isBlank() || !rawUrl.startsWith("http")) continue

                        val videoUrl = rawUrl.replace("https://", "http://").replace(" ", "%20")
                        if (!seenUrls.add(videoUrl)) continue

                        val qualityAttr = src.attr("size")
                            .ifBlank { src.attr("label") }
                            .ifBlank { "720p" }

                        callback(
                            newExtractorLink(
                                source = "${this.name} Stream",
                                name = "${this.name} Stream - $qualityAttr",
                                url = videoUrl
                            ) {
                                this.referer = watchPageUrl
                                this.quality = getQualityFromName(qualityAttr)
                                this.type = ExtractorLinkType.VIDEO
                            }
                        )
                    }
                } catch (_: Exception) {}
            }

            return seenUrls.isNotEmpty()
        } catch (_: Exception) {
            return false
        }
    }
}
