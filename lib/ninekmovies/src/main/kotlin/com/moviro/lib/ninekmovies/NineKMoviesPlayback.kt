package com.moviro.lib.ninekmovies

import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import okhttp3.FormBody
import org.jsoup.nodes.Document
import com.moviro.lib.bdhosts.*

class NineKMoviesPlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val rawLinks = data.split("+")
            .map { it.trim() }
            .filter { it.startsWith("http") }
            .distinct()
        if (rawLinks.isEmpty()) return false

        var foundAny = false
        val safeCallback: (ExtractorLink) -> Unit = { link ->
            foundAny = true
            callback.invoke(link)
        }

        rawLinks.amap { rawUrl ->
            runCatching {
                when {
                    "linkszilla." in rawUrl -> {
                        val unlocked = extractLinkszillaLinks(rawUrl)
                        unlocked.amap { mirror ->
                            runCatching { dispatchLink(mirror, rawUrl, subtitleCallback, safeCallback) }
                        }
                    }

                    "mobilejsr." in rawUrl -> {
                        val unlocked = extractMobileJsrLinks(rawUrl)
                        unlocked.amap { mirror ->
                            runCatching { dispatchLink(mirror, rawUrl, subtitleCallback, safeCallback) }
                        }
                    }

                    else -> dispatchLink(rawUrl, "$mainUrl/", subtitleCallback, safeCallback)
                }
            }
        }

        return foundAny
    }

    private suspend fun extractLinkszillaLinks(url: String): List<String> {
        val resp = app.get(url, allowRedirects = true, headers = requestHeaders, timeout = 20L)
        return resp.document.select("a[href]")
            .mapNotNull { a ->
                val href = a.attr("href").trim()
                if (!href.startsWith("http")) return@mapNotNull null
                if ("linkszilla." in href || ignoredAssetRegex.containsMatchIn(href)) return@mapNotNull null
                href
            }
            .distinct()
    }

    private suspend fun extractMobileJsrLinks(url: String): List<String> {
        val initialResp = app.get(url, allowRedirects = true, headers = requestHeaders, timeout = 20L)
        val preUnlocked = extractExternalHrefs(initialResp.document)
        if (preUnlocked.isNotEmpty()) return preUnlocked

        val csrf = initialResp.document.selectFirst("form input[name=_csrf]")?.attr("value")?.trim()
            ?: return emptyList()
        val postResp = app.post(
            initialResp.url,
            requestBody = FormBody.Builder().add("_csrf", csrf).build(),
            cookies = initialResp.cookies,
            headers = requestHeaders + mapOf("Referer" to initialResp.url),
            allowRedirects = true,
            timeout = 20L
        )
        return extractExternalHrefs(postResp.document)
    }

    private fun extractExternalHrefs(doc: Document): List<String> {
        return doc.select("a[href]")
            .mapNotNull { a ->
                val href = a.attr("href").trim()
                if (!href.startsWith("http")) return@mapNotNull null
                if (
                    "mobilejsr." in href ||
                    "is.gd/" in href ||
                    "google.com" in href ||
                    "favicon.cc" in href ||
                    ignoredAssetRegex.containsMatchIn(href)
                ) {
                    return@mapNotNull null
                }
                href
            }
            .distinct()
    }

    private suspend fun dispatchLink(
        url: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        when {
            "uploadflix." in url -> UploadFlix().getUrl(url, referer, subtitleCallback, callback)
            "watch-online.mom" in url -> WatchOnlineMom().getUrl(url, referer, subtitleCallback, callback)
            "hubcloud." in url -> SeekableHubCloud().getUrl(url, referer, subtitleCallback, callback)
            "gdflix." in url -> SeekableGDFlix().getUrl(url, referer, subtitleCallback, callback)
            "streamtape." in url || "dood." in url || "voe.sx" in url || "luluvdo." in url ->
                loadExtractor(url, referer, subtitleCallback, callback)
        }
    }

    protected val requestHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9"
    )

    private val ignoredAssetRegex = Regex("""(?i)\.(?:css|js|png|jpe?g|gif|svg|webp|ico|woff2?)(?:$|\?)""")
}
