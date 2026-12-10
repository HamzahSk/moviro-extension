package com.moviro.lib.vidbomextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Headers
import okhttp3.OkHttpClient

class VidBomExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "VidBom"
    override val mainUrl = "https://vidbom.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        VidBomExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    fun resolveStreams(url: String, headers: Headers? = null): List<StreamResult> {
        val request = if (headers != null) getRequest(url, headers) else getRequest(url)
        val doc = client.newCall(request).execute().asJsoup()
        val script = doc.selectFirst("script:containsData(sources)")!!
        val data = script.data().substringAfter("sources: [").substringBefore("],")

        return data.split("file:\"").drop(1).map { source ->
            val src = source.substringBefore("\"")
            var quality = "Vidbom: " + source.substringAfter("label:\"").substringBefore("\"")
            if (quality.length > 15) {
                quality = "Vidshare: 480p"
            }
            StreamResult(videoUrl = src, videoTitle = quality)
        }
    }
}
