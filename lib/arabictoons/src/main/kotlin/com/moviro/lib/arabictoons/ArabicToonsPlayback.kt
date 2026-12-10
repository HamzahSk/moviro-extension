@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package com.moviro.lib.arabictoons

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities

class ArabicToonsPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    fun buildHeaders(): Map<String, String> = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36",
        "Accept-Language" to "ar,en-US;q=0.9,en;q=0.8",
        "Referer" to "$mainUrl/",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    // ─── Main page sections ───────────────────────────────────────────────────
    // The mainPage keys are page URLs (or identifiers) used in getMainPage().
    // We use the "page" parameter to drive pagination for listing pages.

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        return try {
            val doc = app.get(data, headers = buildHeaders()).document
            val html = doc.html()
            var found = false

            // 1) Try <video src="..."> or <source src="...">
            val videoEls = doc.select("video[src], source[src]")
            for (el in videoEls) {
                val src = el.attr("src").trim()
                if (src.startsWith("http") && (src.contains(".mp4") || src.contains(".m3u8"))) {
                    val isM3u8 = src.contains(".m3u8")

                    callback(
                        ExtractorLink(
                            source = name,
                            name = "$name ${if (isM3u8) "HLS" else "MP4"}",
                            url = src,
                            referer = mainUrl,
                            quality = Qualities.Unknown.value,
                            isM3u8 = isM3u8
                        )
                    )
                    found = true
                }
            }

            // 2) Regex scan page HTML for foupix/stream MP4 or m3u8 links
            if (!found) {
                val mp4Regex = Regex("""https://[^"'\s]+\.(?:mp4|m3u8)(?:\?[^"'\s]*)?""")
                mp4Regex.findAll(html).forEach { m ->
                    val src = m.value
                    if (src.contains("foupix") || src.contains("stream") || src.contains("anime")) {
                        val isM3u8 = src.contains(".m3u8")

                        callback(
                            ExtractorLink(
                                source = name,
                                name = "$name ${if (isM3u8) "HLS" else "Stream"}",
                                url = src,
                                referer = mainUrl,
                                quality = Qualities.Unknown.value,
                                isM3u8 = isM3u8
                            )
                        )
                        found = true
                    }
                }
            }

            // 3) Try to find iframe src that might be a video host
            if (!found) {
                doc.select("iframe[src]").forEach { iframe ->
                    val src = iframe.attr("src").trim()
                    if (src.startsWith("http") && src.isNotBlank()) {

                        // Recurse into iframe
                        try {
                            val iDoc = app.get(src, headers = buildHeaders()).document
                            val iHtml = iDoc.html()
                            val mp4In = Regex("""https://[^"'\s]+\.(?:mp4|m3u8)(?:\?[^"'\s]*)?""")
                            mp4In.findAll(iHtml).forEach { mm ->
                                val isM3u8 = mm.value.contains(".m3u8")
                                callback(
                                    ExtractorLink(
                                        source = name,
                                        name = "$name Iframe",
                                        url = mm.value,
                                        referer = src,
                                        quality = Qualities.Unknown.value,
                                        isM3u8 = isM3u8
                                    )
                                )
                                found = true
                            }
                        } catch (_: Throwable) {}
                    }
                }
            }

            found
        } catch (t: Throwable) {

            false
        }
    }

}
