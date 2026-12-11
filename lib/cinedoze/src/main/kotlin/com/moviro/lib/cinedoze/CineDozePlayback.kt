package com.moviro.lib.cinedoze

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.moviro.lib.bdhosts.*

class CineDozePlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val rawLinks = data.split(";")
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
                val resolvedUrl = resolveRedirectIfNeeded(rawUrl)
                if (resolvedUrl.contains("savelinks.me", ignoreCase = true)) {
                    val providerUrls = DownloadNavigation.saveLinks(resolvedUrl, headers)
                    providerUrls.amap { providerUrl ->
                        runCatching {
                            dispatchProviderUrl(providerUrl, resolvedUrl, subtitleCallback, safeCallback)
                        }
                    }
                } else {
                    dispatchProviderUrl(resolvedUrl, rawUrl, subtitleCallback, safeCallback)
                }
            }
        }

        return foundAny
    }

    private suspend fun resolveRedirectIfNeeded(url: String): String {
        if (!url.contains("/links/")) return url
        val resp = app.get(url, allowRedirects = false, cacheTime = 60, timeout = 30, headers = headers)
        val location = resp.headers["Location"]?.trim()
        if (!location.isNullOrEmpty() && location.startsWith("http")) return location

        val doc = resp.document
        return doc.selectFirst("a#link[href], .boton a[href], a.btn[href]")
            ?.attr("href")
            ?.trim()
            ?.takeIf { it.startsWith("http") && !it.contains("cinedoze.me/links/") }
            ?: url
    }

    private suspend fun dispatchProviderUrl(
        url: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        when {
            url.contains("gdflix", ignoreCase = true) ->
                GDFlix().getUrl(url, referer, subtitleCallback, callback)

            url.contains("multicloudlinks", ignoreCase = true) ->
                MultiCloudLinks().getUrl(url, referer, subtitleCallback, callback)

            url.contains("gdxfiles", ignoreCase = true) ->
                GDxFiles().getUrl(url, referer, subtitleCallback, callback)

            url.contains("filepress", ignoreCase = true) ->
                DownloadNavigation.filePress(url, subtitleCallback, callback)

            else ->
                loadExtractor(url, referer, subtitleCallback, callback)
        }
    }

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    )
}
