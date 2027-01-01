package com.moviro.lib.playmogoextractor

import android.util.Log
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.Qualities

private const val TAG = "Playmogo"

private val JW_SOURCE = Regex("""sources\s*:\s*\[\s*\{\s*["']?file["']?\s*:\s*["']([^"']+)["']""")
private val M3U8_FILE = Regex("""["']?file["']?\s*:\s*["'](https?://[^"']+\.m3u8[^"']*)["']""")

class Playmogo : ExtractorApi() {
    override val name = "Playmogo"
    override val mainUrl = "https://playmogo.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url).text

        val title = Regex("""\[(\d+)[Pp]\]""").find(doc)?.groupValues?.getOrNull(1)
        val pageQuality = title?.toIntOrNull() ?: 0

        val passMd5 = Regex("/pass_md5/([^/]+)/([^/\\s\"')]+)").find(doc)
        if (passMd5 == null) {
            Log.d(TAG, "playmogo: no pass_md5 in the embed page (${doc.length} chars)")
            return
        }
        val passPath = passMd5.value
        val videoBase = app.get("$mainUrl$passPath", referer = url).text.trim()
        if (videoBase.isBlank() || !videoBase.startsWith("http")) {
            Log.d(TAG, "playmogo: pass_md5 returned no valid video base")
            return
        }
        Log.d(TAG, "playmogo: video base on ${videoBase.substringAfter("://").substringBefore("/")}")

        val token = passMd5.groupValues[2]
        val expiry = (System.currentTimeMillis() + 86400000).toString()
        val videoUrl = if (videoBase.endsWith("~")) "$videoBase$token?token=$token&expiry=$expiry" else videoBase

        val q = if (pageQuality > 0) pageQuality else when {
            Regex("""\b(?:2160|4k)\b""", RegexOption.IGNORE_CASE).containsMatchIn(videoUrl) -> Qualities.P2160.value
            Regex("""\b(?:1080|hd)\b""", RegexOption.IGNORE_CASE).containsMatchIn(videoUrl) -> Qualities.P1080.value
            Regex("""\b720\b""", RegexOption.IGNORE_CASE).containsMatchIn(videoUrl) -> Qualities.P720.value
            Regex("""\b480\b""", RegexOption.IGNORE_CASE).containsMatchIn(videoUrl) -> Qualities.P480.value
            Regex("""\b360\b""", RegexOption.IGNORE_CASE).containsMatchIn(videoUrl) -> Qualities.P360.value
            else -> Qualities.Unknown.value
        }

        callback.invoke(
            newExtractorLink(name, name, videoUrl) {
                this.referer = mainUrl
                this.quality = q
                this.headers = mapOf("Referer" to mainUrl, "Origin" to mainUrl)
            }
        )
    }
}
