package com.moviro.lib.bdix

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink

class BdixDirectPlayback(
    private val getName: () -> String,
    private val type: ExtractorLinkType = ExtractorLinkType.VIDEO,
    private val sourceFromData: Boolean = false,
) {
    suspend fun resolve(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        if (data.isBlank()) return false
        callback(newExtractorLink(if (sourceFromData) data else getName(), getName(), data, type))
        return true
    }
}
