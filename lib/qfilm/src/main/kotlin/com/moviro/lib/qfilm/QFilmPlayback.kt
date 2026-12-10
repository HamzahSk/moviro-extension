@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package com.moviro.lib.qfilm

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.loadExtractor
import okhttp3.Interceptor

class QFilmPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    private val tag = "QFilm"

    private val cloudflareKiller by lazy { CloudflareKiller() }

    val cfInterceptor: Interceptor get() = cloudflareKiller

    fun buildHeaders(referer: String = "https://a.qfilm.tv/"): Map<String, String> = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "ar,en;q=0.9",
        "Referer" to referer
    )

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        val vid = Regex("""vid=([a-zA-Z0-9]+)""").find(data)?.groupValues?.get(1)
            ?: run {

                return false
            }

        val embedUrl = "$mainUrl/embed.php?vid=$vid"

        val embedResp = try {
            app.get(embedUrl, referer = data, headers = buildHeaders(data), interceptor = cfInterceptor)
        } catch (e: Exception) {

            return false
        }

        val embedDoc = embedResp.document

        // Collect all server URLs from <option value="..."> elements
        val serverUrls = linkedSetOf<String>()
        for (opt in embedDoc.select("option[value]")) {
            val v = opt.attr("value").trim()
            if (v.startsWith("http")) serverUrls.add(v)
        }
        // Also grab default iframe src
        for (iframe in embedDoc.select("iframe[src]")) {
            val s = iframe.attr("src").trim()
            if (s.startsWith("http")) serverUrls.add(s)
        }

        if (serverUrls.isEmpty()) {

            return false
        }

        var found = false

        for (serverUrl in serverUrls) {

            try {
                val result = resolveServer(serverUrl, embedUrl, subtitleCallback, callback)
                if (result) {
                    found = true

                }
            } catch (e: Exception) {

            }
        }

        return found
    }

    /**
     * Resolve a single embed server URL to playable links.
     *
     * Strategy:
     *  1. For vidmoly.* domains: the m3u8 URL is in the initial HTML response
     *     inside `sources: [{ file: '...' }]` — extract it directly with a regex.
     *  2. For all other domains: try CloudStream's loadExtractor first.
     *     If that returns false, fall back to fetching the page and scanning
     *     the HTML for m3u8/mp4 URLs.
     */

    private suspend fun resolveServer(
        serverUrl: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // --- Strategy 1: vidmoly.* — m3u8 is plaintext in the page HTML ---
        if (serverUrl.contains("vidmoly", ignoreCase = true)) {
            return resolveVidmoly(serverUrl, referer, callback)
        }

        // --- Strategy 2: try CloudStream's built-in extractor registry ---
        val extractorResult = try {
            loadExtractor(serverUrl, referer, subtitleCallback, callback)
        } catch (e: Exception) {

            false
        }
        if (extractorResult) {

            return true
        }

        // --- Strategy 3: fallback — fetch the page and scan for raw video URLs ---

        return resolveByPageScan(serverUrl, referer, callback)
    }

    /**
     * vidmoly.biz (and other vidmoly.* domains) include the HLS master URL
     * directly in plaintext JS inside the initial HTTP response:
     *   sources: [{ file: 'https://....master.m3u8?...' }],
     * No JS execution needed — just fetch and regex.
     */

    private suspend fun resolveVidmoly(
        serverUrl: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean = com.moviro.lib.vidmolyextractor.VidMolyExtractor.resolvePage(
        serverUrl, referer, name, buildHeaders(referer), callback
    )

    private suspend fun resolveByPageScan(
        serverUrl: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val resp = try {
            app.get(serverUrl, referer = referer, headers = buildHeaders(referer))
        } catch (e: Exception) {

            return false
        }

        val html = resp.text
        var found = false

        // Look for m3u8
        val m3u8Regex = Regex("""(https?://[^\s"'<>]+\.m3u8[^\s"'<>]*)""")
        for (match in m3u8Regex.findAll(html)) {
            val url = match.groupValues[1]
            if (url.isNotBlank()) {

                val links = M3u8Helper.generateM3u8(name, url, serverUrl)
                for (link in links) { callback(link) }
                if (links.isNotEmpty()) found = true
            }
        }

        // Look for mp4 if no m3u8 found
        if (!found) {
            val mp4Regex = Regex("""(https?://[^\s"'<>]+\.mp4[^\s"'<>]*)""")
            for (match in mp4Regex.findAll(html)) {
                val url = match.groupValues[1]
                if (url.isNotBlank()) {

                    callback(
                        ExtractorLink(
                            name, name, url, serverUrl,
                            Qualities.Unknown.value, false,
                            headers = mapOf("Referer" to serverUrl)
                        )
                    )
                    found = true
                }
            }
        }

        return found
    }

}
