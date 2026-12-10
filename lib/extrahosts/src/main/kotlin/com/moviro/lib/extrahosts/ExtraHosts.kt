package com.moviro.lib.extrahosts

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.moviro.lib.bloggerextractor.BloggerExtractor

object ExtraHosts {
    suspend fun resolve(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        var found = false
        val emit: (ExtractorLink) -> Unit = { found = true; callback(it) }
        when {
            url.contains("blogger.com") -> BloggerExtractor().getUrl(url, referer, subtitleCallback, emit)
            url.contains("upbolt.") -> handleUpboltUrl(url, referer, emit)
            url.contains("vkspeed.com") -> handleVkspeedUrl(url, referer, emit)
            url.contains("xtwap.top") -> handleXtwapUrl(url, referer, emit)
        }
        if (!found) loadExtractor(url, referer, subtitleCallback, emit)
        return found
    }
        private const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36"

        private val JW_SOURCE = Regex("""sources\s*:\s*\[\s*\{\s*file\s*:\s*["']([^"']+)["']""")
    private suspend fun handleXtwapUrl(url: String, referer: String?, callback: (ExtractorLink) -> Unit) {
        try {
            val html = app.get(url, referer = referer).text
            val m3u8 = Regex("""https?://[^\s"'<>]+\.m3u8[^\s"'<>]*""").find(html)?.value
            if (m3u8 != null) {
                callback(
                    newExtractorLink("XTWAP", "XTWAP HLS", m3u8, type = ExtractorLinkType.M3U8) {
                        this.referer = "https://play.xtwap.top/"
                    }
                )
            }
            val directSrc = Regex("""<source[^>]+src=["']([^"']+)["']""").find(html)?.groupValues?.getOrNull(1)
            if (directSrc != null && directSrc.startsWith("http")) {
                callback(
                    newExtractorLink("BTube", "BTube Direct", directSrc, type = ExtractorLinkType.VIDEO) {
                        this.referer = "https://play.xtwap.top/"
                    }
                )
            }
        } catch (_: Exception) {}
    }

    private suspend fun handleVkspeedUrl(url: String, referer: String?, callback: (ExtractorLink) -> Unit) {
        try {
            val html = app.get(url, referer = referer).text
            val unpacked = getPacked(html) ?: html
            val mp4s = Regex("""https?://[^\s"'<>]+\.mp4[^\s"'<>]*""").findAll(unpacked).map { it.value }.toList()
            mp4s.forEach { mp4 ->
                callback(
                    newExtractorLink("VKSpeed", "VKSpeed MP4", mp4, type = ExtractorLinkType.VIDEO) {
                        this.referer = "https://vkspeed.com/"
                    }
                )
            }
            val m3u8s = Regex("""https?://[^\s"'<>]+\.m3u8[^\s"'<>]*""").findAll(unpacked).map { it.value }.toList()
            m3u8s.forEach { m3u8 ->
                callback(
                    newExtractorLink("VKSpeed", "VKSpeed HLS", m3u8, type = ExtractorLinkType.M3U8) {
                        this.referer = "https://vkspeed.com/"
                    }
                )
            }
        } catch (_: Exception) {}
    }

    private suspend fun handleUpboltUrl(url: String, referer: String?, callback: (ExtractorLink) -> Unit) {
        try {
            val host = Regex("""^(https?://[^/]+)""").find(url)?.groupValues?.get(1) ?: return
            // Same as the embed page: last path part, after the last '-', without .html.
            val code = url.substringBefore("?").trimEnd('/').substringAfterLast("/")
                .removeSuffix(".html").substringAfterLast("-")
            if (code.isBlank()) return
            val resp = app.post(
                "$host/dl",
                headers = mapOf("User-Agent" to BROWSER_UA, "Origin" to host),
                referer = url,
                data = mapOf("op" to "embed", "file_code" to code, "auto" to "1", "referer" to (referer ?: ""))
            )
            val page = resp.text
            val stream = listOfNotNull(getPacked(page), page)
                .firstNotNullOfOrNull { JW_SOURCE.find(it)?.groupValues?.get(1) }
                ?.let { if (it.startsWith("//")) "https:$it" else it }
            if (stream == null) {

                return
            }
            callback(
                newExtractorLink(
                    "Upbolt", "Upbolt", stream,
                    type = if (stream.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$host/"
                    this.headers = mapOf("User-Agent" to BROWSER_UA)
                }
            )
        } catch (e: Exception) {

        }
    }
}
