package com.moviro.lib.filehosts

import com.moviro.lib.core.fixUrl
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.Qualities

class KrakenFiles : ExtractorApi() {
    override val name = "KrakenFiles"
    override val mainUrl = "https://krakenfiles.com"
    override val requiresReferer = false

    private fun parseQuality(text: String): Int {
        return when {
            text.contains("1080") -> Qualities.P1080.value
            text.contains("720")  -> Qualities.P720.value
            text.contains("480")  -> Qualities.P480.value
            text.contains("360")  -> Qualities.P360.value
            text.contains("240")  -> Qualities.P240.value
            else                  -> Qualities.Unknown.value
        }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        // Handle /view/ URLs directly (from Otakudesu)
        val pageUrl = if ("/view/" in url) {
            url
        } else {
            // Extract ID and use embed URL
            val id = Regex("/(?:view|embed-video)/([\\da-zA-Z]+)").find(url)?.groupValues?.get(1) ?: return
            "$mainUrl/embed-video/$id"
        }

        val doc = app.get(pageUrl).document
        val videoUrl = doc.selectFirst("source[src*=krakencloud], source[type=video/mp4]")
            ?.attr("src")?.ifBlank { null } ?: return

        // Try to detect quality from page title or filename
        val pageTitle = doc.title() ?: ""
        val fileName = doc.selectFirst("div.coin-name h1, div.file-name, h1")?.text() ?: ""
        val qualityText = "$pageTitle $fileName $videoUrl"
        val quality = parseQuality(qualityText)

        callback.invoke(
            newExtractorLink(name, name, fixUrl(videoUrl, pageUrl)) {
                this.referer = referer ?: pageUrl
                this.quality = quality
            }
        )
    }
}

class Berkasdrive : ExtractorApi() {
    override val name = "Berkasdrive"
    override val mainUrl = "https://dlgan.halahgan.com"
    override val requiresReferer = true

    private fun parseQualityFromUrl(url: String): Int {
        val nameParam = url.substringAfter("name=").substringBefore("&").substringBefore(".mp4")
        return when {
            nameParam.contains("1080") -> Qualities.P1080.value
            nameParam.contains("720")  -> Qualities.P720.value
            nameParam.contains("480")  -> Qualities.P480.value
            nameParam.contains("360")  -> Qualities.P360.value
            nameParam.contains("240")  -> Qualities.P240.value
            else                       -> Qualities.Unknown.value
        }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val id = url.substringAfter("id=").substringBefore("&")
        if (id.isBlank()) return

        val apiUrl = "$mainUrl/streaming.php?id=$id&proxy=1"
        val respText = app.get(apiUrl, referer = referer ?: url).text
        val streamUrl = Regex(""""stream_url"\s*:\s*"([^"]+)""")
            .find(respText)
            ?.groupValues?.getOrNull(1)
            ?.replace("\\/", "/") ?: return

        callback.invoke(
            newExtractorLink(name, name, fixUrl(streamUrl, apiUrl)) {
                this.referer = apiUrl
                this.quality = parseQualityFromUrl(url)
            }
        )
    }
}

class Filedon : ExtractorApi() {
    override val name = "Filedon"
    override val mainUrl = "https://filedon.co"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        // URL bisa dari /view/{slug}, /embed/{slug}, /d/{slug} atau file langsung
        val slug = Regex("/(?:view|embed|d|f)/([A-Za-z0-9]+)").find(url)?.groupValues?.getOrNull(1)
            ?: url.trimEnd('/').substringAfterLast('/').ifBlank { return }

        // Halaman /embed/{slug} menyimpan URL stream (presigned R2) di props "url"
        val embedUrl = "$mainUrl/embed/$slug"
        val doc = app.get(embedUrl).document
        val raw = doc.selectFirst("[data-page]")?.attr("data-page") ?: return
        val props = (tryParseJson<Map<String, Any?>>(raw)?.get("props") as? Map<*, *>) ?: return

        val media = props["media"] as? Map<*, *>
        val hls = media?.get("hls_url")?.toString()?.takeIf { it.isNotBlank() }
        val direct = props["url"]?.toString()?.takeIf { it.isNotBlank() }
        val streamUrl = hls ?: direct ?: return

        val fileName = (props["files"] as? Map<*, *>)?.get("name")?.toString()
        val quality = Regex("(\\d{3,4})[pP]")
            .find(fileName ?: streamUrl)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Qualities.Unknown.value

        callback.invoke(
            newExtractorLink(name, name, fixUrl(streamUrl, embedUrl)) {
                this.referer = embedUrl
                this.quality = quality
                this.type = if (hls != null) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            }
        )
    }
}
