package com.moviro.lib.mixdropextractor

import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import com.moviro.lib.unpacker.Unpacker
import okhttp3.Headers
import okhttp3.OkHttpClient
import java.net.URLDecoder

class MixDropExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "MixDrop"
    override val mainUrl = "https://mixdrop.ag"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        MixDropExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    fun resolveStream(
        url: String,
        lang: String = "",
        prefix: String = "",
        externalSubs: List<MediaTrack> = emptyList(),
        referer: String = DEFAULT_REFERER,
    ): List<StreamResult> {
        val headers = Headers.headersOf(
            "Referer",
            referer,
            "User-Agent",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Safari/537.36",
        )
        val doc = client.newCall(getRequest(url, headers)).execute().asJsoup()
        val scripts = doc.select("script").joinToString("\n") { script ->
            val raw = script.data()
            if (raw.contains("eval")) runCatching { Unpacker.unpack(raw) }.getOrNull() ?: raw else raw
        }
        val unpacked = scripts.replace("\\/", "/")
        val videoUrl = MixDropPage.videoUrl(unpacked, url) ?: return emptyList()

        val subs = Regex("""(?:MD)?Core\.remotesub\s*=\s*['"]([^'"]+)['"]""").find(unpacked)?.groupValues?.get(1).orEmpty()
            .takeIf(String::isNotBlank)
            ?.let { listOf(MediaTrack(URLDecoder.decode(it, "utf-8"), "sub")) }
            ?: emptyList()

        val quality = buildString {
            append("${prefix}MixDrop")
            if (lang.isNotBlank()) append("($lang)")
        }

        return listOf(StreamResult(videoUrl = videoUrl, videoTitle = quality, headers = headers, subtitleTracks = subs + externalSubs))
    }

    fun resolveStreams(
        url: String,
        lang: String = "",
        prefix: String = "",
        externalSubs: List<MediaTrack> = emptyList(),
        referer: String = DEFAULT_REFERER,
    ) = resolveStream(url, lang, prefix, externalSubs, referer)
}

private const val DEFAULT_REFERER = "https://mixdrop.co/"
