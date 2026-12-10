package com.moviro.lib.vidhideextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.awaitSuccess
import com.moviro.lib.unpacker.autoUnpacker
import com.moviro.lib.core.UrlUtils
import com.moviro.lib.core.parallelCatchingFlatMap
import com.moviro.lib.core.useAsJsoup
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.core.JsonProcessingException
import okhttp3.Headers
import okhttp3.OkHttpClient

class VidHideExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "VidHide"
    override val mainUrl = "https://vidhide.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        VidHideExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client, headers) }
    private val json = com.moviro.lib.core.StreamJson

    suspend fun resolveStreams(url: String, videoNameGen: (String) -> String = { quality -> "VidHide - $quality" }): List<StreamResult> {
        val script = fetchAndExtractScript(url) ?: return emptyList()
        val playlists = extractVideoUrl(script, url)
        val subtitleList = extractSubtitles(script, url)

        return playlists.parallelCatchingFlatMap { videoUrl ->
            playlistUtils.extractFromHls(
                videoUrl,
                referer = url,
                videoNameGen = videoNameGen,
                subtitleList = subtitleList,
            )
        }
    }

    private suspend fun fetchAndExtractScript(url: String): String? = client.newCall(getRequest(url, headers)).awaitSuccess()
        .useAsJsoup()
        .select("script")
        .find { it.html().contains("eval(function(p,a,c,k,e,d)") }
        ?.html()
        ?.let(::autoUnpacker)

    private fun extractVideoUrl(script: String, baseUrl: String): List<String> = sourceRegex
        .findAll(script).mapNotNull {
            UrlUtils.fixUrl(it.groupValues[1], baseUrl)
        }.toList()

    private fun extractSubtitles(script: String, baseUrl: String): List<MediaTrack> = try {
        val subtitleStr = script
            .substringAfter("tracks")
            .substringAfter("[")
            .substringBefore("]")
        json.decodeFromString<List<TrackDto>>("[$subtitleStr]")
            .filter { it.kind.equals("captions", true) }
            .mapNotNull {
                UrlUtils.fixUrl(it.file, baseUrl)?.let { url ->
                    MediaTrack(url, it.label ?: "")
                }
            }
    } catch (_: JsonProcessingException) {
        emptyList()
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class TrackDto(
        val file: String,
        val kind: String,
        val label: String? = null,
    )

    companion object {
        // Capture both `https://domain/master.m3u8?query` and `/domain/master.m3u8?query`
        private val sourceRegex = Regex(""""((?:https?:/)?/[^"]*m3u8[^"]*)"""")
    }
}
