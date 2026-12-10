@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package com.moviro.lib.egibest

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.nicehttp.requestCreator

class EgibestPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    private fun String.toAbs(): String = com.moviro.lib.core.fixUrl(this, mainUrl)

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = app.get(data).document
        var found = false
        val embedUrls = mutableSetOf<String>()

        // Primary: onclick="loadIframe(this, 'URL')" on <li> server buttons
        val loadIframeRegex = Regex("""loadIframe\s*\(\s*this\s*,\s*['"]([^'"]+)['"]""")
        doc.select("[onclick]").forEach { el ->
            loadIframeRegex.find(el.attr("onclick"))
                ?.groupValues?.get(1)?.let { embedUrls.add(it.toAbs()) }
        }

        // Secondary: onclick="window.open('URL',...)" for download/direct links
        val windowOpenRegex = Regex("""window\.open\s*\(\s*['"]([^'"]+)['"]""")
        doc.select("[onclick]").forEach { el ->
            windowOpenRegex.find(el.attr("onclick"))
                ?.groupValues?.get(1)?.let { url ->
                    if (url.startsWith("http")) embedUrls.add(url)
                }
        }

        // Fallback: iframes already rendered
        doc.select("iframe[src]").forEach { iframe ->
            val src = iframe.absUrl("src")
            if (src.isNotBlank() && !src.contains("disqus") && !src.contains("facebook")) embedUrls.add(src)
        }

        // Scan scripts for loadIframe calls and raw embed URLs
        doc.select("script").forEach { script ->
            val html = script.html()
            loadIframeRegex.findAll(html).forEach { embedUrls.add(it.groupValues[1].toAbs()) }
            Regex("""["'](https?://[^"']+\.m3u8[^"']*)["']""").findAll(html)
                .forEach { embedUrls.add(it.groupValues[1]) }
        }

        for (embedUrl in embedUrls.distinct()) {
            if (embedUrl.isBlank()) continue
            try {
                when {
                    embedUrl.contains(".m3u8") -> {
                        M3u8Helper.generateM3u8(name, embedUrl, referer = data).forEach { callback(it); found = true }
                    }
                    else -> {
                        if (loadExtractor(embedUrl, referer = data, subtitleCallback, callback)) found = true
                    }
                }
            } catch (e: Exception) { /* skip failed extractors */ }
        }

        // Last resort: WebView intercept on the page itself
        if (!found) {
            try {
                val resolved = WebViewResolver(
                    interceptUrl = Regex(""".*\.(m3u8|mp4).*""")
                ).resolveUsingWebView(
                    requestCreator("GET", data, referer = mainUrl)
                ).first
                val videoUrl = resolved?.url?.toString()
                if (!videoUrl.isNullOrBlank()) {
                    M3u8Helper.generateM3u8(name, videoUrl, referer = data)
                        .toList().forEach { callback(it); found = true }
                }
            } catch (e: Exception) { /* ignore */ }
        }

        return found
    }

}
