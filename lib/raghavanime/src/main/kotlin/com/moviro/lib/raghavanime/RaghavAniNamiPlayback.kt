package com.moviro.lib.raghavanime

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.CancellationException




    data class EpisodesResponse(
        @JsonProperty("success") val success: Boolean? = null,
        @JsonProperty("results") val results: EpisodesResultData? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class EpisodesResultData(
        @JsonProperty("providers") val providers: Map<String, ProviderData>? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class ProviderData(
        @JsonProperty("episodes") val episodes: EpisodeCategories? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class EpisodeCategories(
        @JsonProperty("sub") val sub: List<EpisodeItem>? = null,
        @JsonProperty("dub") val dub: List<EpisodeItem>? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class EpisodeItem(
        @JsonProperty("id") val id: String? = null,
        @JsonProperty("number") val number: Int? = null,
        @JsonProperty("title") val title: String? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class StreamResponse(
        @JsonProperty("success") val success: Boolean? = null,
        @JsonProperty("results") val results: StreamResultData? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class StreamResultData(
        @JsonProperty("streams") val streams: List<Stream>? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)

    data class Stream(
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("type") val type: String? = null,
        @JsonProperty("quality") val quality: String? = null,
        @JsonProperty("server") val server: String? = null,
        @JsonProperty("referer") val referer: String? = null
    )


class RaghavAniNamiPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val apiHeaders = mapOf(
        "Accept" to "application/json",
        "Referer" to "$mainUrl/"
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val pipeIdx = data.indexOf("|")
        if (pipeIdx < 0) {
            return false
        }
        val requestedAudio = data.substring(0, pipeIdx).substringAfterLast("/")
        val epIds = data.substring(pipeIdx + 1).split(";;").filter { it.isNotEmpty() }
        if (epIds.isEmpty()) {
            return false
        }

        var found = false
        val seenUrls = mutableSetOf<String>()

        for (epId in epIds) {
            val parts = epId.split("/")
            if (parts.size < 5 || parts[0] != "watch") {
                continue
            }
            val provider = parts[1]
            val anilistId = parts[2]
            val audioType = parts[3]
            val slug = parts.drop(4).joinToString("/")
            if (provider.isEmpty() || slug.isEmpty()) continue

            val watchUrl = "$mainUrl/api/watch/$provider/$anilistId/$audioType/$slug"
            val streamsText = try {
                app.get(watchUrl, headers = apiHeaders).text
            } catch (e: Exception) {
                continue
            }
            val streams = try {
                parseJson<StreamResponse>(streamsText).results?.streams
            } catch (e: Exception) {
                continue
            } ?: continue

            for (stream in streams) {
                val streamUrl = stream.url ?: continue
                if (streamUrl.isBlank() || !seenUrls.add(streamUrl)) continue
                val referer = stream.referer?.takeIf { it.isNotBlank() } ?: "$mainUrl/"
                val qualityLabel = stream.quality?.takeIf { it.isNotBlank() } ?: "Auto"
                val serverTag = stream.server?.takeIf { it.isNotBlank() }

                when (stream.type?.lowercase()) {
                    "hls" -> {
                        val label = listOfNotNull("AniNami", serverTag, qualityLabel).joinToString(" ")
                        val host = try {
                            java.net.URL(streamUrl).host
                        } catch (e: Exception) {
                            ""
                        }
                        if ((host.endsWith("vivibebe.site") || host.endsWith("bibiemb.xyz")) &&
                            !RaghavEmbeds.streamPlayable(streamUrl, referer)
                        ) {
                            continue
                        }
                        callback.invoke(
                            newExtractorLink(label, label, streamUrl, ExtractorLinkType.M3U8) {
                                this.quality = parseQuality(stream.quality)
                                this.headers = mapOf("Referer" to referer)
                            }
                        )
                        found = true
                    }
                    "mp4", "video" -> {
                        val label = listOfNotNull("AniNami", serverTag, qualityLabel).joinToString(" ")
                        callback.invoke(
                            newExtractorLink(label, label, streamUrl, ExtractorLinkType.VIDEO) {
                                this.quality = parseQuality(stream.quality)
                                this.headers = mapOf("Referer" to referer)
                            }
                        )
                        found = true
                    }
                    else -> {
                        try {
                            val label = listOfNotNull("AniNami", serverTag).joinToString(" ")
                            if (RaghavEmbeds.resolveEmbed(streamUrl, referer, label, "AniNami", requestedAudio, subtitleCallback, callback)) {
                                found = true
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                        }
                    }
                }
            }
        }

        return found
    }

    fun parseQuality(q: String?): Int {
        if (q.isNullOrBlank() || q == "auto" || q == "Hls") return Qualities.Unknown.value
        val h = Regex("(\\d{3,4})").find(q)?.groupValues?.get(1)?.toIntOrNull()
            ?: return Qualities.Unknown.value
        return when {
            h >= 1080 -> Qualities.P1080.value
            h >= 720 -> Qualities.P720.value
            h >= 480 -> Qualities.P480.value
            else -> Qualities.Unknown.value
        }
    }

}
