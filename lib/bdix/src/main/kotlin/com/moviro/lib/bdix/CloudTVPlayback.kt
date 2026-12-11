package com.moviro.lib.bdix

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import okio.ByteString.Companion.decodeBase64
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CloudTVPlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    suspend fun resolve(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean =
        BdixDirectPlayback(getName, ExtractorLinkType.M3U8).resolve(data, isCasting, subtitleCallback, callback)

    suspend fun isChannelWorking(channelId: String): Boolean {
        return withContext(Dispatchers.IO) {
            runCatching {
                val playUrl = "$mainUrl/play.php?id=$channelId"
                val html = app.get(playUrl, referer = mainUrl, timeout = 2L).text
                val m3uLink = CloudTVPage.streamUrl(html, playUrl) ?: return@runCatching false
                val res = app.get(m3uLink, referer = mainUrl, timeout = 1L)
                res.isSuccessful && res.text.contains("#EXTM3U")
            }.getOrDefault(false)
        }
    }

    suspend fun streamUrl(playUrl: String): String {
        val html = app.get(playUrl, referer = mainUrl).text
        return CloudTVPage.streamUrl(html, playUrl).orEmpty()
    }
}

internal object CloudTVPage {
    private val encodedUrlRegex = Regex("""const\s+encodedUrl\s*=\s*"([^"]+)"""")
    fun streamUrl(html: String, pageUrl: String): String? {
        val value = encodedUrlRegex.find(html)?.groupValues?.get(1) ?: return null
        val embed = value.decodeBase64()?.utf8()?.takeIf { it.isNotBlank() } ?: return null
        return java.net.URI(pageUrl).resolve(embed).toString().replace("embed.html", "index.fmp4.m3u8")
    }
}
