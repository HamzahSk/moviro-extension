package com.moviro.lib.sibnetextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class SibnetExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Sibnet"
    override val mainUrl = "https://video.sibnet.ru"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        SibnetExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val videoList = mutableListOf<StreamResult>()

        val document = client.newCall(
            getRequest(url),
        ).execute().asJsoup()
        val script = document.selectFirst("script:containsData(player.src)")?.data() ?: return emptyList()
        val slug = script.substringAfter("player.src").substringAfter("src:")
            .substringAfter("\"").substringBefore("\"")

        val videoUrl = if (slug.contains("http")) {
            slug
        } else {
            "https://${url.toHttpUrl().host}$slug"
        }

        val videoHeaders = Headers.headersOf(
            "Referer",
            url,
        )

        videoList.add(
            StreamResult(videoUrl = videoUrl, videoTitle = "${prefix}Sibnet", headers = videoHeaders),
        )

        return videoList
    }
}
