package com.moviro.lib.cimaclub

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class CimaClubPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val tag = "CimaClub"
        val response = app.get(
            data,
            headers = mapOf("Referer" to data)
        )
        val document = response.document
        document.select("ul#watch li").forEach {
            val embedUrl = it.attr("data-watch")
            if (embedUrl.isNotBlank()) {
                loadExtractor(embedUrl, data, subtitleCallback, callback)
            }
        }
        document.select(".ServersList.Download a").forEach {
            val downloadUrl = it.attr("href")
            if (downloadUrl.isNotBlank()) {
                loadExtractor(downloadUrl, data, subtitleCallback, callback)
            }
        }

        return true
    }
}
