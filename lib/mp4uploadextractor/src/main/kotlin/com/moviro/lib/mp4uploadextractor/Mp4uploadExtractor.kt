package com.moviro.lib.mp4uploadextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import com.moviro.lib.unpacker.jsunpacker.JsUnpacker
import okhttp3.Headers
import okhttp3.OkHttpClient

class Mp4uploadExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Mp4upload"
    override val mainUrl = "https://www.mp4upload.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        Mp4uploadExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url, requestHeaders(referer))

    @Suppress("DEPRECATION")
    fun resolveStreams(url: String, headers: Headers, prefix: String = "", suffix: String = ""): List<StreamResult> {
        val newHeaders = headers.newBuilder()
            .set("referer", REFERER)
            .build()

        val doc = client.newCall(getRequest(url, newHeaders)).execute().asJsoup()

        val script = doc.selectFirst("script:containsData(eval):containsData(p,a,c,k,e,d)")?.data()
            ?.let(JsUnpacker::unpackAndCombine)
            ?: doc.selectFirst("script:containsData(player.src)")?.data()
            ?: return emptyList()

        val videoUrl = script.substringAfter(".src(").substringBefore(")")
            .substringAfter("src:").substringAfter('"').substringBefore('"')

        val resolution = QUALITY_REGEX.find(script)?.groupValues?.let { "${it[1]}p" } ?: "Unknown resolution"
        val quality = "${prefix}Mp4Upload - $resolution$suffix"

        return listOf(StreamResult(videoUrl = videoUrl, videoTitle = quality, headers = newHeaders))
    }

    companion object {
        private val QUALITY_REGEX by lazy { """\WHEIGHT=(\d+)""".toRegex() }
        private const val REFERER = "https://mp4upload.com/"
    }
}
