package com.moviro.lib.youruploadextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Headers
import okhttp3.OkHttpClient

class YourUploadExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "YourUpload"
    override val mainUrl = "https://www.yourupload.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        YourUploadExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStream(url, requestHeaders(referer))

    fun resolveStream(url: String, headers: Headers, name: String = "YourUpload", prefix: String = ""): List<StreamResult> {
        val newHeaders = headers.newBuilder().add("referer", "https://www.yourupload.com/").build()
        return runCatching {
            val request = client.newCall(getRequest(url, headers = newHeaders)).execute()
            val document = request.asJsoup()
            val baseData = document.selectFirst("script:containsData(jwplayerOptions)")?.data()
            if (!baseData.isNullOrEmpty()) {
                val basicUrl = baseData.substringAfter("file: '").substringBefore("',")
                val quality = prefix + name
                listOf(StreamResult(videoUrl = basicUrl, videoTitle = quality, headers = newHeaders))
            } else {
                null
            }
        }.getOrNull() ?: emptyList<StreamResult>()
    }
}
