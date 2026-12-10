package com.moviro.lib.sendvidextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class SendvidExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Sendvid"
    override val mainUrl = "https://sendvid.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        SendvidExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client, headers) }

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val document = client.newCall(getRequest(url, headers)).execute().asJsoup()
        val masterUrl = document.selectFirst("source#video_source")?.attr("src") ?: return emptyList()

        return if (masterUrl.contains(".m3u8")) {
            playlistUtils.extractFromHls(masterUrl, url, videoNameGen = { prefix + "Sendvid:$it" })
        } else {
            val httpUrl = "https://${url.toHttpUrl()}"
            val newHeaders = headers.newBuilder()
                .set("Origin", httpUrl)
                .set("Referer", "$httpUrl/")
                .build()
            listOf(StreamResult(videoUrl = masterUrl, videoTitle = prefix + "Sendvid:default", headers = newHeaders))
        }
    }
}
