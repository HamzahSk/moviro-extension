package com.moviro.lib.vudeoextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class VudeoExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Vudeo"
    override val mainUrl = "https://vudeo.co"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        VudeoExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val doc = client.newCall(getRequest(url)).execute()
            .asJsoup()

        val sources = doc.selectFirst("script:containsData(sources: [)")?.data()
            ?: return emptyList()

        val referer = "https://" + url.toHttpUrl().host + "/"

        val headers = Headers.headersOf("referer", referer)

        return sources.substringAfter("sources: [").substringBefore("]")
            .replace("\"", "")
            .split(',')
            .filter { it.startsWith("https") } // remove invalid links
            .map { videoUrl ->
                StreamResult(videoUrl = videoUrl, videoTitle = "${prefix}Vudeo", headers = headers)
            }
    }
}
