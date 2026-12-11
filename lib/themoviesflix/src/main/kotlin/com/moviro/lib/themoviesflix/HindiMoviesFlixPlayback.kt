package com.moviro.lib.themoviesflix

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import okhttp3.FormBody
import org.jsoup.nodes.Document
import com.moviro.lib.bdhosts.*

class HindiMoviesFlixPlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val rawLinks = data.split("+", ";")
            .mapNotNull { sanitizeDownloadHref(it) }
            .distinct()
        if (rawLinks.isEmpty()) return false

        var foundAny = false
        val safeCallback: (ExtractorLink) -> Unit = { link ->
            foundAny = true
            callback.invoke(link)
        }

        rawLinks.amap { rawLink ->
            runCatching {
                if (rawLink.contains("mobilejsr.com", ignoreCase = true)) {
                    val unlockedUrls = extractMobileJsrLinks(rawLink)
                    unlockedUrls.amap { unlocked ->
                        runCatching {
                            dispatchProviderUrl(unlocked, rawLink, subtitleCallback, safeCallback)
                        }
                    }
                } else {
                    dispatchProviderUrl(rawLink, mainUrl, subtitleCallback, safeCallback)
                }
            }
        }

        return foundAny
    }

    private suspend fun extractMobileJsrLinks(url: String): List<String> {
        val initialResp = app.get(url, allowRedirects = true, timeout = 30, headers = headers)
        val initialDoc = initialResp.document

        val preUnlocked = extractExternalHrefs(initialDoc)
        if (preUnlocked.isNotEmpty()) return preUnlocked

        val csrf = initialDoc.selectFirst("form input[name=_csrf]")?.attr("value")?.trim() ?: return emptyList()
        val postResp = app.post(
            initialResp.url,
            requestBody = FormBody.Builder().add("_csrf", csrf).build(),
            cookies = initialResp.cookies,
            headers = headers + mapOf("Referer" to initialResp.url),
            allowRedirects = true,
            timeout = 30
        )

        return extractExternalHrefs(postResp.document)
    }

    private fun extractExternalHrefs(doc: Document): List<String> {
        return doc.select("a[href]")
            .mapNotNull { anchor ->
                val href = anchor.attr("href").trim()
                if (!href.startsWith("http")) return@mapNotNull null
                if (
                    href.contains("mobilejsr.com", ignoreCase = true) ||
                    href.contains("is.gd/", ignoreCase = true) ||
                    href.contains("google.com", ignoreCase = true)
                ) return@mapNotNull null
                href
            }
            .distinct()
    }

    private suspend fun dispatchProviderUrl(
        link: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        when {
            link.contains("veryfastdownload", ignoreCase = true) -> {
                val downloadLink = link.replace("watch2", "download2")
                val html = app.get(downloadLink, timeout = 30, headers = headers).document.html()
                val gLink = """openInNewTab\('([^']+)'\);""".toRegex().find(html)?.groupValues?.getOrNull(1)
                if (!gLink.isNullOrBlank()) {
                    callback.invoke(newExtractorLink("G-Direct", "G-Direct", url = gLink))
                }
            }

            link.contains("hubcloud", ignoreCase = true) -> {
                HubCloud().getUrl(link, referer, subtitleCallback, callback)
            }

            link.contains("gdflix", ignoreCase = true) -> {
                GDFlix().getUrl(link, referer, subtitleCallback, callback)
            }

            link.contains("filepress", ignoreCase = true) -> {
                DownloadNavigation.filePress(link, subtitleCallback, callback)
            }

            else -> {
                loadExtractor(link, referer, subtitleCallback, callback)
            }
        }
    }

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    )
    private fun sanitizeDownloadHref(raw: String?): String? {
        val cleaned = raw?.trim()
            ?.substringBefore("%20target=")
            ?.substringBefore(" target=")
            ?.trim()
            ?: return null
        return cleaned.takeIf { it.startsWith("http") }
    }
}
