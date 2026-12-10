package com.moviro.lib.goodstreamextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Headers
import okhttp3.OkHttpClient

class GoodStreamExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "GoodStream"
    override val mainUrl = "https://goodstream.one"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        GoodStreamExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url, name)

    fun resolveStreams(url: String, name: String): List<StreamResult> {
        val doc = client.newCall(getRequest(url, headers)).execute().asJsoup()
        val videos = mutableListOf<StreamResult>()

        doc.select("script").forEach { script ->
            if (script.data().contains(Regex("file|player"))) {
                val urlRegex = Regex("file: \"(https:\\/\\/[a-z0-9.\\/-_?=&]+)\",")
                urlRegex.find(script.data())?.groupValues?.get(1)?.let { link ->
                    videos.add(
                        StreamResult(
                            videoTitle = name,
                            videoUrl = link,
                            headers = headers,
                        ),
                    )
                }
            }
        }

        return videos
    }
}
