package com.moviro.lib.kwikextractor

import com.moviro.lib.cloudflareinterceptor.CloudflareInterceptor
import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.unpacker.jsunpacker.JsUnpacker
import com.moviro.lib.core.bodyString
import okhttp3.Headers
import okhttp3.OkHttpClient
import org.jsoup.Jsoup

/**
 * Extracts video URLs from kwik.cx embed pages.
 *
 * kwik.cx is behind Cloudflare WAF. This extractor uses OkHttp (with
 * [CloudflareInterceptor] wired in) to fetch the embed page, unpack the
 * Dean Edwards packed JavaScript, and extract the m3u8 URL. If Cloudflare
 * blocks the initial request, the interceptor transparently solves the
 * challenge via WebView and retries with clearance cookies.
 */
class KwikExtractor(
    private val client: OkHttpClient = com.moviro.lib.core.extractorClient,
    private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders,
) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Kwik"
    override val mainUrl = "https://kwik.cx"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        KwikExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    private val kwikClient: OkHttpClient = client.newBuilder()
        .addInterceptor(CloudflareInterceptor(client))
        .build()

    private val playlistUtils by lazy { PlaylistUtils(kwikClient, headers) }

    fun resolveStreams(
        url: String,
        prefix: String = "",
        subtitleList: List<MediaTrack> = emptyList(),
    ): List<StreamResult> {

        val qualityLabel = prefix.takeIf(String::isNotBlank)?.let { "$it " } ?: ""

        return try {
            val videoUrl = getHlsStreamUrl(url)
            val videoHeaders = Headers.Builder()
                .set("Referer", "https://kwik.cx/")
                .set("Origin", "https://kwik.cx")
                .build()

            when {
                "m3u8" in videoUrl -> {

                    playlistUtils.extractFromHls(
                        playlistUrl = videoUrl,
                        referer = "https://kwik.cx/",
                        masterHeaders = videoHeaders,
                        videoHeaders = videoHeaders,
                        videoNameGen = { "${qualityLabel}Kwik - $it" },
                        subtitleList = subtitleList,
                    )
                }
                else -> listOf(
                    StreamResult(videoUrl = videoUrl, videoTitle = "${qualityLabel}Kwik", headers = videoHeaders, subtitleTracks = subtitleList),
                )
            }
        } catch (e: Exception) {

            emptyList()
        }
    }

    // ========================= HLS Extraction =========================

    private fun getHlsStreamUrl(kwikUrl: String): String {

        // Step 1: Fetch the /e/ page via OkHttp (CF interceptor handles challenges)
        val html = fetchEPage(kwikUrl)

        // Step 2: Parse packed JavaScript and extract m3u8 URL
        return parseHlsFromHtml(html, kwikUrl)
    }

    private fun fetchEPage(kwikUrl: String): String {
        kwikClient.newCall(getRequest(kwikUrl, buildEPageHeaders())).execute().use { response ->
            val body = response.bodyString()
            if (body.contains("eval(function(")) {

                return body
            }
            throw ExtractionException("kwik.cx returned page without packed scripts (${body.length} bytes, HTTP ${response.code})")
        }
    }

    // ========================= HTML Parsing =========================

    private fun parseHlsFromHtml(html: String, baseUrl: String): String {
        val document = Jsoup.parse(html, baseUrl)
        val packedScripts = document.select("script:containsData(eval\\(function)")

        if (packedScripts.isEmpty()) {
            throw ExtractionException("No packed scripts found (${html.length} bytes)")
        }

        for (script in packedScripts) {
            val scriptData = script.data()
            val evalPositions = mutableListOf<Int>()
            var searchFrom = 0
            while (true) {
                val idx = scriptData.indexOf("eval(function(", searchFrom)
                if (idx == -1) break
                evalPositions.add(idx)
                searchFrom = idx + 1
            }

            for (pos in evalPositions.reversed()) {
                val packedContent = scriptData.substring(pos + "eval(".length)
                if (packedContent.isBlank()) continue
                try {
                    JsUnpacker.unpackAndCombine("eval($packedContent")?.let { unpacked ->
                        extractM3u8FromUnpacked(unpacked)?.let { return it }
                    }
                } catch (e: Exception) {

                }
            }
        }

        throw ExtractionException("Could not extract m3u8 from kwik.cx page")
    }

    private fun extractM3u8FromUnpacked(unpacked: String): String? {
        val patterns = listOf(
            "const source=\\'" to "\\';",
            "var source=\\'" to "\\';",
            "const source='" to "';",
            "var source='" to "';",
            "const source=\"" to "\";",
            "var source=\"" to "\";",
        )
        for ((prefix, suffix) in patterns) {
            unpacked.substringAfter(prefix).substringBefore(suffix).let { url ->
                if (url.startsWith("http") && ".m3u8" in url) return url
            }
        }
        return M3U8_REGEX.find(unpacked)?.groupValues?.get(1)
    }

    // ========================= Headers =========================

    private fun buildEPageHeaders(): Headers = Headers.Builder()
        .set("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
        .set("Accept-Language", "en-US,en;q=0.9")
        .set("Sec-Fetch-Dest", "iframe")
        .set("Sec-Fetch-Mode", "navigate")
        .set("Sec-Fetch-Site", "cross-site")
        .set("Sec-Fetch-User", "?1")
        .set("Upgrade-Insecure-Requests", "1")
        .build()

    // ========================= Types =========================

    private class ExtractionException(message: String) : Exception(message)

    // ========================= Companion =========================

    companion object {
        private const val TAG = "KwikExtractor"
        private val M3U8_REGEX = Regex("""(https?://[^\s\\'"]+\.m3u8[^\s\\'"]*?)""")
    }
}
