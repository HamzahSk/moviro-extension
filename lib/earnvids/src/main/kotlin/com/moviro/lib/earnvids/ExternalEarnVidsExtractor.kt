package com.moviro.lib.earnvids

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.moviro.lib.unpacker.autoUnpacker
import java.net.URI
import java.net.URL

/** FastVid and FastVed share player syntax, but require the page's final referer. */
open class ExternalEarnVidsExtractor : ExtractorApi() {
    override val name = "EarnVids / FastVid"
    override val mainUrl = "https://fastvid.cam"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val pageReferer = if (url.contains("fdewsdc", true)) "https://shhahid4u.cam" else referer ?: mainUrl
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36",
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language" to "en-US,en;q=0.5",
            "Connection" to "keep-alive",
            "Referer" to safeEncodeUrl(pageReferer)
        )
        val response = app.get(url, headers = headers)
        var script = response.text
        var stream = EarnVidsParser.findStream(script, response.url)
        repeat(4) {
            if (stream == null && script.contains("eval(function")) {
                script = autoUnpacker(script) ?: return@repeat
                stream = EarnVidsParser.findStream(script, response.url)
            }
        }
        val link = stream ?: return
        val type = if (link.contains(".m3u8", true) || link.contains("/hls/", true)) {
            ExtractorLinkType.M3U8
        } else ExtractorLinkType.VIDEO
        callback(newExtractorLink(name, name, link, type) {
            this.referer = response.url
            this.quality = Qualities.Unknown.value
        })
    }

    private fun safeEncodeUrl(url: String): String = try {
        val parsed = URL(url)
        URI(parsed.protocol, parsed.userInfo, parsed.host, parsed.port, parsed.path, parsed.query, parsed.ref).toASCIIString()
    } catch (_: Exception) {
        url
    }
}

class ExternalFastVedExtractor : ExternalEarnVidsExtractor() {
    override val name = "EarnVids / FastVed"
    override val mainUrl = "https://fastved.cam"
}

internal object EarnVidsParser {
    fun findStream(html: String, pageUrl: String): String? {
        val script = html.replace("\\/", "/")
        val links = Regex("""var\s+links\s*=\s*\{(.*?)\}""", RegexOption.DOT_MATCHES_ALL)
            .find(script)?.groupValues?.get(1)
        val preferred = links?.let { block ->
            listOf("hls4", "hls", "hls2", "hls3", "file").firstNotNullOfOrNull { key ->
                Regex("""["']?$key["']?\s*:\s*["']([^"']+)["']""")
                    .find(block)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            }
        }
        val candidate = preferred
            ?: Regex("""https?://[^'"\s>]+?\.m3u8[^'"\s>]*""", RegexOption.IGNORE_CASE).find(script)?.value
            ?: Regex("""https?://[^'"\s>]+?\.(?:mp4|mkv|webm|avi)(?:\?[^'"\s>]*)?""", RegexOption.IGNORE_CASE).find(script)?.value
            ?: Regex("""["']?file["']?\s*:\s*["']([^"']+)["']""").find(script)?.groupValues?.get(1)
                ?.takeIf { it.contains(".m3u8", true) || it.contains("/hls/", true) || it.endsWith(".mp4", true) || it.endsWith(".mkv", true) }
            ?: return null
        return runCatching { URI(pageUrl).resolve(candidate).toString() }.getOrNull()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }
}
