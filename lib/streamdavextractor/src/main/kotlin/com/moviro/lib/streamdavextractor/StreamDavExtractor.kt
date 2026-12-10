package com.moviro.lib.streamdavextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.OkHttpClient

class StreamDavExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "StreamDav"
    override val mainUrl = "https://streamdav.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        StreamDavExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val document = client.newCall(getRequest(url)).execute().asJsoup()
        return document.select("source").map {
            val videoUrl = it.attr("src")
            val quality = it.attr("label")
            StreamResult(videoUrl = videoUrl, videoTitle = "${prefix}StreamDav - ($quality)")
        }
    }
}
