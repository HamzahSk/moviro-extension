package com.moviro.lib.streamlareextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.toJsonRequestBody
import okhttp3.OkHttpClient

class StreamlareExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Streamlare"
    override val mainUrl = "https://streamlare.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        StreamlareExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    @Suppress("DEPRECATION")
    fun resolveStreams(url: String, prefix: String = "", suffix: String = ""): List<StreamResult> {
        val id = url.split("/").last()
        val playlist = client.newCall(
            postRequest(
                "https://slwatch.co/api/video/stream/get",
                body = "{\"id\":\"$id\"}"
                    .toJsonRequestBody(),
            ),
        ).execute().body.string()

        val type = playlist.substringAfter("\"type\":\"").substringBefore("\"")
        return if (type == "hls") {
            val masterPlaylistUrl = playlist.substringAfter("\"file\":\"").substringBefore("\"").replace("\\/", "/")
            val masterPlaylist = client.newCall(getRequest(masterPlaylistUrl)).execute().body.string()

            val separator = "#EXT-X-STREAM-INF"
            masterPlaylist.substringAfter(separator).split(separator).map {
                val quality = it.substringAfter("RESOLUTION=").substringAfter("x").substringBefore(",") + "p"
                val videoUrl = it.substringAfter("\n").substringBefore("\n").let { urlPart ->
                    when {
                        !urlPart.startsWith("http") ->
                            masterPlaylistUrl.substringBefore("master.m3u8") + urlPart
                        else -> urlPart
                    }
                }
                StreamResult(videoUrl = videoUrl, videoTitle = buildQuality(quality, prefix, suffix))
            }
        } else {
            val separator = "\"label\":\""
            playlist.substringAfter(separator).split(separator).map {
                val quality = it.substringAfter(separator).substringBefore("\",")
                val apiUrl = it.substringAfter("\"file\":\"").substringBefore("\",")
                    .replace("\\", "")
                val response = client.newCall(postRequest(apiUrl)).execute()
                val videoUrl = response.request.url.toString()
                StreamResult(videoUrl = videoUrl, videoTitle = buildQuality(quality, prefix, suffix))
            }
        }
    }

    private fun buildQuality(resolution: String, prefix: String = "", suffix: String = "") = buildString {
        if (prefix.isNotBlank()) append("$prefix ")
        append("Streamlare:$resolution")
        if (suffix.isNotBlank()) append(" $suffix")
    }
}
