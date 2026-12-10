@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package com.moviro.lib.conanaraby

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLDecoder
import java.util.Base64

class ConanArabyPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    private fun buildHeaders(): Map<String, String> = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36",
        "Accept-Language" to "ar,en-US;q=0.9",
        "Referer" to "$mainUrl/",
        "Accept" to "text/html,application/xhtml+xml,*/*"
    )

    suspend fun fetchDoc(url: String): Document? {
        return try {
            withTimeoutOrNull(12000) {
                val resp = app.get(url, headers = buildHeaders())
                Jsoup.parse(resp.text)
            }
        } catch (t: Throwable) {

            null
        }
    }

    // ── Homepage ───────────────────────────────────────────────────────────────

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        val doc = fetchDoc(data) ?: return false
        var found = false

        // Method 1: iframe with video_url param (primary method)
        doc.select("iframe").forEach { iframe ->
            val iframeSrc = iframe.absUrl("src").ifBlank { iframe.attr("src") }.ifBlank { return@forEach }
            val videoUrl = extractVideoUrlParam(iframeSrc)
            if (videoUrl != null) {

                addLink(videoUrl, "مشاهدة مباشرة", callback)
                found = true
            }
        }

        // Method 2: data-embed-id (Base64 server buttons)
        doc.select("[data-embed-id]").forEachIndexed { index, el ->
            val raw = el.attr("data-embed-id")
            // Format: "ServerName:base64encodedIframeHtml" or just base64
            val encoded = if (raw.contains(":")) raw.substringAfter(":") else raw
            try {
                val decoded = String(Base64.getDecoder().decode(encoded.trim()), Charsets.UTF_8)

                // Decode may be an iframe HTML string or raw URL
                val srcUrl = when {
                    decoded.contains("src=") ->
                        Regex("""src=["']([^"']+)["']""").find(decoded)?.groupValues?.get(1)
                    decoded.startsWith("http") -> decoded.trim()
                    else -> null
                } ?: return@forEachIndexed

                // Try extracting video_url from iframe src
                val videoUrl = extractVideoUrlParam(srcUrl)
                val serverName = if (raw.contains(":")) raw.substringBefore(":") else "خادم ${index + 1}"
                if (videoUrl != null) {
                    addLink(videoUrl, serverName, callback)
                    found = true
                } else if (srcUrl.startsWith("http")) {
                    // Visit the embed page to find video source
                    val embedDoc = fetchDoc(srcUrl)
                    embedDoc?.select("source[src], video[src]")?.forEach { el2 ->
                        val src = el2.attr("src").ifBlank { el2.attr("data-src") }
                        if (src.startsWith("http")) {
                            addLink(src, serverName, callback)
                            found = true
                        }
                    }
                }
            } catch (e: Exception) {

            }
        }

        // Method 3: Regex scan for video URLs in page HTML
        if (!found) {
            val html = doc.html()
            listOf(
                Regex("""["'](https?://[^"'\s]+\.mp4[^"'\s]*)["']"""),
                Regex("""["'](https?://[^"'\s]+\.m3u8[^"'\s]*)["']"""),
                Regex("""file["']?\s*:\s*["'](https?://[^"']+)["']"""),
                Regex("""video_url=(https?[^&"'\s]+)""")
            ).forEachIndexed { i, rx ->
                rx.findAll(html).take(3).forEach { m ->
                    var u = m.groupValues[1]
                    try { u = URLDecoder.decode(u, "UTF-8") } catch (_: Exception) {}
                    if (u.startsWith("http")) {
                        addLink(u, "رابط ${i + 1}", callback)
                        found = true
                    }
                }
            }
        }

        return found
    }

    /** Extract the video_url query parameter from an iframe src URL */

    private fun extractVideoUrlParam(iframeSrc: String): String? {
        return try {
            val after = iframeSrc.substringAfter("video_url=", "")
            if (after.isBlank()) return null
            val raw = after.substringBefore("&")
            val decoded = URLDecoder.decode(raw, "UTF-8")
            if (decoded.startsWith("http")) decoded else null
        } catch (_: Exception) { null }
    }

    private fun addLink(url: String, label: String, callback: (ExtractorLink) -> Unit) {
        val isM3u8 = url.contains(".m3u8")
        @Suppress("DEPRECATION")
        callback(
            ExtractorLink(
                source = name,
                name = label,
                url = url,
                referer = mainUrl,
                quality = Qualities.Unknown.value,
                isM3u8 = isM3u8
            )
        )
    }

}
