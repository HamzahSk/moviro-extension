package com.moviro.lib.mlsbd

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.moviro.lib.bdhosts.*

class MlsbdPlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val inputLinks = data.split(" ; ").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        inputLinks.amap { link ->
            runCatching {
                if (link.contains("savelinks", ignoreCase = true)) {
                    val providerUrls = DownloadNavigation.saveLinks(link, headers)
                    providerUrls.amap { providerUrl ->
                        runCatching {
                            dispatchProviderUrl(providerUrl, link, subtitleCallback, callback)
                        }
                    }
                } else {
                    dispatchProviderUrl(link, mainUrl, subtitleCallback, callback)
                }
            }
        }
        return true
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

    private val headers =
        mapOf("user-agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Safari/537.36")

}
