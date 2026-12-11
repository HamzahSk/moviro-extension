package com.moviro.lib.banglaplex

import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.moviro.lib.bdhosts.*

class BanglaPlexPlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        data.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .amap { cleanUrl ->
                loadExtractor(cleanUrl, mainUrl, subtitleCallback, callback)
            }

        return true
    }
}
