package com.moviro.lib.dimatoon

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URLEncoder

data class TemplateInfo(
    @JsonProperty("dir") val dir: String? = null,
    @JsonProperty("file_name") val fileName: String? = null,
    @JsonProperty("name") val name: String? = null
)

data class LoadMoreData(
    val widgetId: String,
    val pageId: String,
    val args: String,
    val clazz: String,
    val maxPage: Int,
    val nonce: String,
    val templateInfo: TemplateInfo?
)
class DimaToonProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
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

        val doc = app.get(data).document
        val videoSource = doc.selectFirst("video.easy-video-player > source")
            ?.attr("src")
            ?.takeIf { it.isNotBlank() }
            ?: return false

        if (videoSource.endsWith(".mp4") || videoSource.endsWith(".m3u8")) {
            callback.invoke(
                newExtractorLink(
                    source = this.name,
                    name = this.name,
                    url = videoSource,
                ) {
                    referer = mainUrl
                    quality = Qualities.Unknown.value
                }
            )
        } else {
            loadExtractor(videoSource, data, subtitleCallback, callback)
        }

        return true
    }
}
