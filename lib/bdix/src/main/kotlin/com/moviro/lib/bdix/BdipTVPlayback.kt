package com.moviro.lib.bdix

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.AppUtils
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class BdipTVPlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    suspend fun resolve(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean =
        BdixDirectPlayback(getName, ExtractorLinkType.M3U8).resolve(data, isCasting, subtitleCallback, callback)

    suspend fun isChannelWorking(stream: String): Boolean {
        return withContext(Dispatchers.IO) {
            runCatching {
                val playUrl = "$mainUrl/play.php?stream=$stream"
                val doc = app.get(playUrl, referer = mainUrl, timeout = 1L, cacheTime = 60).document
                val iframeSrc = doc.selectFirst("iframe")?.attr("src") ?: return@runCatching false
                val m3uLink = java.net.URI(playUrl).resolve(iframeSrc).toString().replace("embed.html", "index.fmp4.m3u8")
                val res = app.get(m3uLink, referer = mainUrl, timeout = 1L, cacheTime = 60)
                res.isSuccessful && res.text.contains("#EXTM3U")
            }.getOrDefault(false)
        }
    }

    suspend fun streamUrl(stream: String, liveServer: String): String {
        val playUrl = "$mainUrl/play.php?stream=$stream"
        val iframe = runCatching { app.get(playUrl, referer = mainUrl, timeout = 15L).document.selectFirst("iframe")?.attr("src") }.getOrNull()
        return if (!iframe.isNullOrBlank()) java.net.URI(playUrl).resolve(iframe).toString().replace("embed.html", "index.fmp4.m3u8")
            else "$liveServer$stream/index.fmp4.m3u8"
    }
}
