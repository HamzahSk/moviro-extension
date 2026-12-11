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
        val origin = java.net.URI(url).let { "${it.scheme}://${it.host}" }
        val id = Regex("""/(?:e|v)/([A-Za-z0-9_-]+)""").find(url)?.groupValues?.get(1) ?: return null
        val newUrl = "$origin/e/$id/"
        val document = client.newCall(getRequest(newUrl)).execute().asJsoup()
        val videoUrl = StreamTapePage.videoUrl(document.html()) ?: return null
        val headers = okhttp3.Headers.headersOf("Referer", newUrl, "User-Agent", "Mozilla/5.0")
        return StreamResult(videoUrl = videoUrl, videoTitle = quality, headers = headers, subtitleTracks = subtitleList)

    }

    fun resolveStreams(url: String, quality: String = "Streamtape", subtitleList: List<MediaTrack> = emptyList()): List<StreamResult> = resolveStream(url, quality, subtitleList)?.let(::listOf).orEmpty()
}
