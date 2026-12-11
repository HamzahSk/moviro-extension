package com.moviro.lib.mp4moviez

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.moviro.lib.bdhosts.*

class Mp4MoviezPlayback(private val getMainUrl: () -> String, private val getName: () -> String) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = app.get(data).document
        val links = doc.select("div[style=\"text-align:left;\"]")
        links.forEach { item ->
            val link = item.select("a").attr("href")
            if (!link.contains("links4mad.online")) {
                callback.invoke(
                    newExtractorLink(
                        "FastxMp4",
                        "FastxMp4",
                        url = link,
                    ) {
                        quality = getVideoQuality(link)
                    }
                )
            } else if (link.contains("links4mad.online")) {
                val shortLinkUrl = item.select("a").attr("href")
                val sDoc = app.post(shortLinkUrl).document
                val links1 = sDoc.select(".col-sm-8.col-sm-offset-2.well.view-well a")
                links1.forEach {
                    loadExtractor(it.attr("href"), subtitleCallback, callback)
                }
            }
        }

        return true
    }

    private fun getVideoQuality(string: String?): Int {
        return Regex("(\\d{3,4})[pP]").find(string ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Qualities.Unknown.value
}
}
