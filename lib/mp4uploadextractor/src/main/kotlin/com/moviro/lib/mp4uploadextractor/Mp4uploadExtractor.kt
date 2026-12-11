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
            .set("referer", headers["Referer"] ?: REFERER)
            .build()

        val origin = java.net.URI(url).let { "${it.scheme}://${it.host}" }
        val id = Regex("""/(?:embed-)?([A-Za-z0-9]{10,})(?:\.html)?""").find(java.net.URI(url).path)?.groupValues?.get(1)
        val embedUrl = id?.let { "$origin/embed-$it.html" } ?: url
        val doc = client.newCall(getRequest(embedUrl, newHeaders)).execute().asJsoup()

        val script = doc.select("script").joinToString("\n") {
            val raw = it.data()
            if (raw.contains("eval")) runCatching { JsUnpacker.unpackAndCombine(raw) }.getOrNull() ?: raw else raw
        }

        val videoUrl = Mp4UploadPage.videoUrl(script, embedUrl) ?: return emptyList()

        val resolution = QUALITY_REGEX.find(script)?.groupValues?.let { "${it[1]}p" } ?: "Unknown resolution"
        val quality = "${prefix}Mp4Upload - $resolution$suffix"

        return listOf(StreamResult(videoUrl = videoUrl, videoTitle = quality, headers = newHeaders.newBuilder().set("Referer", embedUrl).build()))
    }

    companion object {
        private val QUALITY_REGEX by lazy { """\WHEIGHT=(\d+)""".toRegex() }
        private const val REFERER = "https://mp4upload.com/"
    }
}
