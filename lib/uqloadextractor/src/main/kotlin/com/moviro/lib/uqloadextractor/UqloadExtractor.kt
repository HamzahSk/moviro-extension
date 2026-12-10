package com.moviro.lib.uqloadextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.awaitSuccess
import com.moviro.lib.unpacker.autoUnpacker
import com.moviro.lib.core.useAsJsoup
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

class UqloadExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Uqload"
    override val mainUrl = "https://uqload.co"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        UqloadExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client) }

    companion object {
        const val BASE_URL = "https://uqload.is/"

        private val hostRegex by lazy { Regex("""https?://(?:www\.)?[^/]+/""") }
        private val packedSourceRegex by lazy { Regex(""""((?:https?:/)?/[^"]*(?:\.m3u8|\.mp4)[^"]*)"""") }
    }

    suspend fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val fixedUrl = if (url.startsWith(BASE_URL, true)) url else url.replace(hostRegex, BASE_URL)
        val doc = client.newCall(getRequest(fixedUrl)).awaitSuccess().useAsJsoup()

        val quality = if (prefix.isNotBlank()) "${prefix.trim()} Uqload" else "Uqload"
        val videoHeaders = Headers.headersOf("Referer", fixedUrl)

        val script = doc.selectFirst("script:containsData(sources:)")?.data()
        if (script != null) {
            val videoUrl = script.substringAfter("sources: [\"").substringBefore('"')
                .takeIf(String::isNotBlank)
                ?.takeIf { it.startsWith("http") }
            if (videoUrl != null) {
                return videosFromSource(videoUrl, quality, fixedUrl, videoHeaders)
            }
        }

        val packed = doc.select("script")
            .find { it.html().contains("eval(function(p,a,c,k,e,d)") }
            ?.html()
            ?.let(::autoUnpacker)
            ?: return emptyList()

        val sources = packedSourceRegex.findAll(packed).mapNotNull { match ->
            val link = match.groupValues[1]
            when {
                link.startsWith("http") -> link
                link.startsWith("//") -> "https:$link"
                else -> BASE_URL.dropLast(1) + link
            }.takeIf { it.toHttpUrlOrNull() != null }
        }.distinct().toList()

        return sources.flatMap { videosFromSource(it, quality, fixedUrl, videoHeaders) }
            .distinctBy { it.videoUrl }
    }

    /**
     * Multi-quality streams are served as a single `_,l,n,h,.urlset/master.m3u8` playlist, so the
     * variants have to be extracted to expose anything more than one unlabelled entry. Falls back
     * to the master playlist itself when it cannot be read.
     */
    private fun videosFromSource(
        videoUrl: String,
        quality: String,
        referer: String,
        videoHeaders: Headers,
    ): List<StreamResult> {
        if (!videoUrl.contains(".m3u8")) {
            return listOf(StreamResult(videoUrl = videoUrl, videoTitle = quality, headers = videoHeaders))
        }

        return playlistUtils.extractFromHls(
            videoUrl,
            referer = referer,
            // A single-stream playlist has no resolution to report and is named "Video";
            // keep the plain label there so those entries read as they did before.
            videoNameGen = { variant -> if (variant == "Video") quality else "$quality - $variant" },
        ).ifEmpty { listOf(StreamResult(videoUrl = videoUrl, videoTitle = quality, headers = videoHeaders)) }
    }
}
