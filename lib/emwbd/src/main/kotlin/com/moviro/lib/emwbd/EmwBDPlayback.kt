package com.moviro.lib.emwbd

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.moviro.lib.bdhosts.*

class EmwBDPlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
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
                when {
                    rawUrl.contains("ecloud.my.id", ignoreCase = true) -> {
                        ECloud().getUrl(rawUrl, mainUrl, subtitleCallback, safeCallback)
                    }

                    else -> {
                        val doc = app.get(rawUrl, headers = headers, timeout = 20).document
                        val buttons = doc.select("button.download-button")
                        if (buttons.isNotEmpty()) {
                            buttons.forEach { button ->
                                if (button.text().contains("Stream", ignoreCase = true)) {
                                    val redirectUrl = redirectRegex.find(button.attr("onclick"))?.groupValues?.getOrNull(1)
                                    if (!redirectUrl.isNullOrBlank()) {
                                        loadExtractor(redirectUrl, rawUrl, subtitleCallback, safeCallback)
                                    }
                                }
                            }
                        } else {
                            loadExtractor(rawUrl, mainUrl, subtitleCallback, safeCallback)
                        }
                    }
                }
            }
        }
        return foundAny
    }

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    )
    private val redirectRegex = "location.href='(.*)'".toRegex()
}
