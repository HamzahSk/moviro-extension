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

        /** Resolve a mirror in place when redirecting it to BASE_URL would lose the stream. */
        suspend fun resolvePage(
            url: String,
            referer: String,
            sourceName: String,
            headers: Map<String, String>,
            callback: (com.lagradost.cloudstream3.utils.ExtractorLink) -> Unit
        ): Boolean {
            val html = com.lagradost.cloudstream3.app.get(url, referer = referer, headers = headers).text
            val links = VidMolySources.parse(html).flatMap { source ->
                com.lagradost.cloudstream3.utils.M3u8Helper.generateM3u8(sourceName, com.moviro.lib.core.fixUrl(source, url), url)
            }
            links.forEach(callback)
            return links.isNotEmpty()
        }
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
        val urls = VidMolySources.parse(script)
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

/** Handles single/double quotes, multiline arrays and players without a trailing comma. */
object VidMolySources {
    fun parse(script: String): List<String> {
        val sources = Regex("""sources\s*:\s*\[(.*?)\]""", RegexOption.DOT_MATCHES_ALL)
            .find(script)?.groupValues?.get(1) ?: script
        return Regex("""["']?file["']?\s*:\s*["']([^"']+)["']""")
            .findAll(sources).map { it.groupValues[1].replace("\\/", "/") }
            .filter { it.isNotBlank() }.distinct().toList()
    }
}
