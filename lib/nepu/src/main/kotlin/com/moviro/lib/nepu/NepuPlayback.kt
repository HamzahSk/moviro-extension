package com.moviro.lib.nepu

import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder

const val NepuPlaybackTAG = "Nepu"

@JsonIgnoreProperties(ignoreUnknown = true)
data class SearchPayload(
    @JsonProperty("data") val data: List<SearchItem>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SearchItem(
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("image") val image: String? = null,
    @JsonProperty("url") val url: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SubtitlePayload(
    @JsonProperty("ok") val ok: Boolean? = null,
    @JsonProperty("results") val results: List<SubtitleItem>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SubtitleItem(
    @JsonProperty("language") val language: String? = null,
    @JsonProperty("language_name") val languageName: String? = null,
    @JsonProperty("release_name") val releaseName: String? = null,
    @JsonProperty("url") val url: String? = null
)





class NepuPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun absolute(href: String): String? {
        if (href.isBlank()) return null
        return when {
            href.startsWith("http") -> href
            href.startsWith("/") -> mainUrl + href
            else -> "$mainUrl/$href"
        }
    }

    fun qualityFromLabel(label: String): Int = when {
        label.contains("4K", true) || label.contains("Ultra HD", true) -> Qualities.P2160.value
        label.contains("Full HD", true) -> Qualities.P1080.value
        label.contains("HD", true) -> Qualities.P720.value
        label.contains("SD", true) -> Qualities.P480.value
        label.contains("CAM", true) -> Qualities.P360.value
        else -> Qualities.Unknown.value
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val pageResponse = try {
            nepuGet(data)
        } catch (e: Exception) {
            Log.d(NepuPlaybackTAG, "loadLinks page: ${e.message}")
            return false
        }
        if (pageResponse.code != 200) return false
        val doc = Jsoup.parse(pageResponse.text, data)

        val sources = doc.select("a[data-embed]").mapNotNull { el ->
            val id = el.attr("data-embed").trim()
            if (id.isEmpty()) return@mapNotNull null
            val label = el.selectFirst(".name")?.text()?.trim()
                ?: el.selectFirst(".source-selected")?.text()?.trim()
                ?: "Source"
            id to label
        }.distinctBy { it.first }

        var found = false
        for ((id, label) in sources) {
            try {
                val embedResponse = nepuPostForm(
                    "$mainUrl/ajax/embed",
                    mapOf("id" to id),
                    headers = mapOf(
                        "X-Requested-With" to "XMLHttpRequest",
                        "Referer" to data
                    )
                )
                if (embedResponse.code != 200) continue
                val relay = Regex("relayManifestUrl\\s*=\\s*\"([^\"]+)\"")
                    .find(embedResponse.text)?.groupValues?.get(1) ?: continue
                val manifestUrl = absolute(relay.replace("\\u0026", "&")) ?: continue

                val playbackHeaders = buildMap {
                    put("Origin", mainUrl)
                    put("Referer", "$mainUrl/")
                    put("User-Agent", NepuSession.userAgent())
                    NepuSession.cookies()?.let { put("Cookie", it) }
                }
                callback.invoke(
                    newExtractorLink(source = name, name = label, url = manifestUrl, type = ExtractorLinkType.M3U8) {
                        this.referer = "$mainUrl/"
                        this.headers = playbackHeaders
                        this.quality = qualityFromLabel(label)
                    }
                )
                found = true
            } catch (e: Exception) {
                Log.d(NepuPlaybackTAG, "source $label: ${e.message}")
            }
        }

        loadCachedSubtitles(doc, sources.firstOrNull()?.first, subtitleCallback)
        return found
    }

    suspend fun loadCachedSubtitles(
        doc: Document,
        videoId: String?,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        val panel = doc.selectFirst("#nepuSubtitlePanel") ?: return
        val contentId = panel.attr("data-content-id").trim().toIntOrNull() ?: return
        val episodeId = panel.attr("data-episode-id").trim().toIntOrNull() ?: 0
        try {
            val response = nepuPostForm(
                "$mainUrl/ajax/subtitlecached",
                mapOf(
                    "content_id" to contentId.toString(),
                    "episode_id" to episodeId.toString(),
                    "video_id" to (videoId ?: "0")
                ),
                headers = mapOf(
                    "Accept" to "application/json, text/javascript, */*; q=0.01",
                    "X-Requested-With" to "XMLHttpRequest",
                    "Referer" to mainUrl
                )
            )
            if (response.code != 200) return
            val payload = parseJson<SubtitlePayload>(response.text)
            if (payload.ok != true) return
            payload.results.orEmpty().forEach { item ->
                val path = item.url?.takeIf { it.startsWith("/") } ?: return@forEach
                val language = item.language?.trim().orEmpty().ifBlank { "en" }
                val label = listOfNotNull(
                    item.languageName?.trim()?.takeIf { it.isNotBlank() },
                    item.releaseName?.trim()?.takeIf { it.isNotBlank() }
                ).joinToString(" · ").ifBlank { "Subtitle" }
                subtitleCallback.invoke(
                    newSubtitleFile(label, mainUrl + path) {
                        this.lang = language
                        this.headers = buildMap {
                            put("Referer", "$mainUrl/")
                            put("User-Agent", NepuSession.userAgent())
                            NepuSession.cookies()?.let { put("Cookie", it) }
                        }
                    }
                )
            }
        } catch (e: Exception) {
            Log.d(NepuPlaybackTAG, "subtitles: ${e.message}")
        }
    }

}
