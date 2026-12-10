package com.moviro.lib.streamtapeextractor

import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.OkHttpClient

class StreamTapeExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "StreamTape"
    override val mainUrl = "https://streamtape.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        StreamTapeExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    fun resolveStream(url: String, quality: String = "Streamtape", subtitleList: List<MediaTrack> = emptyList()): StreamResult? {
        val baseUrl = "https://streamtape.com/e/"
        val newUrl = if (!url.startsWith(baseUrl)) {
            // ["https", "", "<domain>", "<???>", "<id>", ...]
            val id = url.split("/").getOrNull(4) ?: return null
            baseUrl + id
        } else {
            url
        }

        val document = client.newCall(getRequest(newUrl)).execute().asJsoup()
        val targetLine = "document.getElementById('robotlink')"
        val script = document.selectFirst("script:containsData($targetLine)")
            ?.data()
            ?.substringAfter("$targetLine.innerHTML = '")
            ?: return null
        val videoUrl = "https:" + script.substringBefore("'") +
            script.substringAfter("+ ('xcd").substringBefore("'")

        return StreamResult(videoUrl = videoUrl, videoTitle = quality, subtitleTracks = subtitleList)
    }

    fun resolveStreams(url: String, quality: String = "Streamtape", subtitleList: List<MediaTrack> = emptyList()): List<StreamResult> = resolveStream(url, quality, subtitleList)?.let(::listOf).orEmpty()
}
