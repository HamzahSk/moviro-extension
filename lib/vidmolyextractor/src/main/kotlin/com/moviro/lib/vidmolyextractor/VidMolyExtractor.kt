package com.moviro.lib.vidmolyextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.awaitSuccess
import com.moviro.lib.core.commonEmptyHeaders
import com.moviro.lib.core.parallelCatchingFlatMap
import com.moviro.lib.core.useAsJsoup
import okhttp3.Headers
import okhttp3.OkHttpClient

class VidMolyExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, headers: Headers = commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "VidMoly"
    override val mainUrl = "https://vidmoly.to"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        VidMolyExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    companion object {
        const val BASE_URL = "https://vidmoly.biz"
        private val hostRegex by lazy { Regex("""^https?://(?:www\.)?[^/]+/""") }

        private val sourcesRegex by lazy { Regex("""sources\s*:\s*(.+?]),""") }
        private val urlsRegex by lazy { Regex("""file\s*:\s*["'](.+?)["']""") }
    }

    private val playlistUtils by lazy { PlaylistUtils(client) }

    private val headers: Headers = headers.newBuilder()
        .set("Origin", BASE_URL)
        .set("Referer", "$BASE_URL/")
        .build()

    suspend fun resolveStreams(iframeUrl: String, prefix: String = ""): List<StreamResult> {
        val fixedUrl = if (iframeUrl.startsWith(BASE_URL, true)) {
            iframeUrl
        } else {
            iframeUrl.replaceFirst(hostRegex, "$BASE_URL/")
        }

        val document = client.newCall(
            getRequest(fixedUrl, headers),
        ).awaitSuccess().useAsJsoup()
        val script = document.selectFirst("script:containsData(sources)")?.data() ?: return emptyList()
        val sources = sourcesRegex.find(script)?.groupValues[1] ?: return emptyList()
        val urls = urlsRegex.findAll(sources)
            .mapNotNull { match -> match.groupValues[1].takeIf { it.isNotBlank() } }.toList()
        return urls.parallelCatchingFlatMap { videoUrl ->
            playlistUtils.extractFromHls(
                videoUrl,
                videoNameGen = { quality ->
                    listOfNotNull(
                        prefix.takeIf { it.isNotBlank() },
                        "VidMoly - $quality",
                    ).joinToString(" ")
                },
                masterHeaders = headers,
                videoHeaders = headers,
            )
        }
    }
}
