package com.moviro.lib.streamplayextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.awaitSuccess
import com.moviro.lib.unpacker.jsunpacker.JsUnpacker
import com.moviro.lib.core.UrlUtils
import com.moviro.lib.core.parallelCatchingFlatMap
import com.moviro.lib.core.parseAs
import com.moviro.lib.core.useAsJsoup
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody

class StreamPlayExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "StreamPlay"
    override val mainUrl = "https://streamplay.to"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        StreamPlayExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client, headers) }

    suspend fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val document = client.newCall(
            getRequest(url, headers),
        ).awaitSuccess().useAsJsoup()

        return document.select("#servers a").parallelCatchingFlatMap { element ->
            extractAndDecodeFromDocument(element.attr("abs:href"), "$prefix ${element.text()}")
        }
    }

    private val kakenRegex by lazy { Regex("window\\.kaken ?= ?\"([^\"]+)\";") }

    /**
     * Server 3 has issue with playlist compatibility, it only plays the first segment
     */
    private suspend fun extractAndDecodeFromDocument(url: String, prefix: String): List<StreamResult> {
        val document = client.newCall(
            getRequest(url, headers),
        ).awaitSuccess().useAsJsoup()

        // Find script containing the packed code
        val packedScript = document.selectFirst("script:containsData(function(p,a,c,k,e,d))")

        val kaken = if (packedScript != null) {
            val scriptContent = packedScript.data()
            JsUnpacker.unpackAndCombine(scriptContent)?.let {
                kakenRegex.find(it)?.groupValues?.get(1)
            }
        } else {
            // For mobile UA, it's non-packed
            document.selectFirst("script:containsData(window.kaken)")
                ?.data()?.let {
                    // Extract kaken
                    kakenRegex.find(it)?.groupValues?.get(1)
                }
        } ?: return emptyList()

        val httpUrl = url.toHttpUrlOrNull() ?: return emptyList()

        val apiHeaders = headers.newBuilder().apply {
            add("Accept", "application/json, text/javascript, */*; q=0.01")
            add("Origin", "${httpUrl.scheme}://${httpUrl.host}")
            add("Referer", url)
            add("X-Requested-With", "XMLHttpRequest")
        }.build()

        val apiResponse = client.newCall(
            postRequest(
                "https://play.streamplay.co.in/api/",
                headers = apiHeaders,
                body = kaken.toRequestBody("text/plain".toMediaType()),
            ),
        ).awaitSuccess().parseAs<APIResponse>()

        val subtitleList = apiResponse.tracks?.let { t ->
            t.map { MediaTrack(it.file, it.label) }
        } ?: emptyList()

        val videos = apiResponse.sources.parallelCatchingFlatMap { source ->
            val sourceUrl = UrlUtils.fixUrl(source.videoUrl) ?: return@parallelCatchingFlatMap emptyList()
            if (source.type == "hls" && sourceUrl.endsWith("master.m3u8")) {
                playlistUtils.extractFromHls(
                    playlistUrl = sourceUrl,
                    referer = url,
                    subtitleList = subtitleList,
                    videoNameGen = { q -> "$prefix $q (StreamPlay)" },
                )
            } else {
                listOf(
                    StreamResult(
                        videoUrl = sourceUrl,
                        videoTitle = "$prefix (StreamPlay) Original",
                        headers = headers.newBuilder()
                            .set("Referer", url)
                            .build(),
                        subtitleTracks = subtitleList,
                    ),
                )
            }
        }
        return videos
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class APIResponse(
        val sources: List<SourceObject>,
        val tracks: List<TrackObject>? = null,
    ) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        data class SourceObject(
            val file: String,
            val label: String,
            val type: String,
        ) {
            val videoUrl: String
                get() = file.replace("master.txt", "master.m3u8")
        }

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class TrackObject(
            val file: String,
            val label: String,
        )
    }
}
