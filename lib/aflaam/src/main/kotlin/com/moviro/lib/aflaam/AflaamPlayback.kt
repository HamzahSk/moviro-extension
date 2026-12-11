package com.moviro.lib.aflaam

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import org.jsoup.nodes.Element

class AflaamPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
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
    val document = app.get(data).document
    val watchPageLinks = document.select("div.qualities a.link-show").map {
        fixUrl(it.attr("href"))
    }

    var linksLoaded = false
    watchPageLinks.amap { watchUrl ->
        try {
            val watchPageDoc = app.get(watchUrl).document
            watchPageDoc.select("video#player source").forEach { source ->
                val src = source.attr("src")
                if (src.isNotBlank()) {
                    val qualityName = source.attr("size").ifEmpty { "720" }
                    callback.invoke(
                        newExtractorLink(
                            source = this.name,
                            name = "${this.name} - ${qualityName}p",
                            url = src,
                        ) {
                            referer = mainUrl
                            quality = qualityName.toIntOrNull() ?: Qualities.Unknown.value
                        }
                    )
                    linksLoaded = true
                }
            }
        } catch (e: Exception) {
        }
    }
    return linksLoaded
}
}
