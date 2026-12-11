package com.moviro.lib.movipk

import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.moviro.lib.bdhosts.*

class MoviPKPlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val links = data.split(";", " + ")
            .map { it.trim() }
            .filter { it.startsWith("http") }
            .distinct()
        if (links.isEmpty()) return false

        var foundAny = false
        val safeCallback: (ExtractorLink) -> Unit = { link ->
            foundAny = true
            callback.invoke(link)
        }

        links.amap { link ->
            runCatching {
                when {
                    link.contains("bbupload", ignoreCase = true) ->
                        BBUpload().getUrl(link, mainUrl, subtitleCallback, safeCallback)

                    else ->
                        loadExtractor(link, mainUrl, subtitleCallback, safeCallback)
                }
            }
        }
        return foundAny
    }

}
