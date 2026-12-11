package com.moviro.lib.vodu

import android.widget.Toast
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import org.jsoup.nodes.Element
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.net.URLEncoder
import com.lagradost.cloudstream3.utils.*

class VoduProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val siteHeaders = mapOf(
        "Referer" to "https://movie.vodu.me/",
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    )

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(data, headers = siteHeaders).document
        val html = document.html()
        val qualitiesMatch = Regex("""const\s+qualitiesRaw\s*=\s*(\{.*?\});""").find(html)?.groupValues?.get(1)
        if (!qualitiesMatch.isNullOrBlank()) {
            val qualitiesJson = tryParseJson<Map<String, QualityItem>>(qualitiesMatch)

            qualitiesJson?.forEach { (label, info) ->
                val videoUrl = info.url?.replace("\\/", "/") ?: return@forEach
                val qualityInt = label.toIntOrNull() ?: Qualities.P720.value

                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name $label" + "p",
                        url = videoUrl,
                    ) {
                        this.referer = "$mainUrl/"
                        this.quality = qualityInt
                    }
                )
            }
        } else {
            val fallbackMatch = Regex("""const\s+fallbackUrl\s*=\s*"([^"]+)"""").find(html)?.groupValues?.get(1)
            fallbackMatch?.let { rawUrl ->
                val videoUrl = rawUrl.replace("\\/", "/")
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name Standard",
                        url = videoUrl,
                    ) {
                        referer = "$mainUrl/"
                        quality = Qualities.P720.value
                    }
                )
            }
        }

        val subtitlesMatch = Regex("""const\s+subtitlesRaw\s*=\s*(\[\{.*?\}\]);""").find(html)?.groupValues?.get(1)
        if (!subtitlesMatch.isNullOrBlank()) {
            val subsJson = tryParseJson<List<SubtitleItem>>(subtitlesMatch)

            subsJson?.forEach { sub ->
                val subUrl = sub.path?.replace("\\/", "/") ?: return@forEach
                subtitleCallback.invoke(
                    SubtitleFile(
                        lang = sub.label ?: "Arabic",
                        url = subUrl
                    )
                )
            }
        }

        return true
    }

data class QualityItem(
        @JsonProperty("url") val url: String?,
        @JsonProperty("type") val type: String?
    )

data class SubtitleItem(
        @JsonProperty("lang_code") val langCode: String?,
        @JsonProperty("label") val label: String?,
        @JsonProperty("format") val format: String?,
        @JsonProperty("path") val path: String?
    )
}
