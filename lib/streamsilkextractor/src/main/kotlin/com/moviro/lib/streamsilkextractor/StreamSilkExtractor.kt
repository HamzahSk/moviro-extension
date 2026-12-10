package com.moviro.lib.streamsilkextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import com.moviro.lib.core.commonEmptyHeaders
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import okhttp3.Headers
import okhttp3.OkHttpClient

class StreamSilkExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "StreamSilk"
    override val mainUrl = "https://streamsilk.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        StreamSilkExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    private val srcRegex = Regex("var urlPlay =\\s*\"(.*?m3u8.*?)\"")

    private val subsRegex = Regex("jsonUrl = `([^`]*)`")

    private val videoHeaders by lazy {
        headers.newBuilder()
            .set("Referer", "$STREAM_SILK_URL/")
            .set("Origin", STREAM_SILK_URL)
            .build()
    }

    private val json = com.moviro.lib.core.StreamJson

    private val playlistUtils by lazy { PlaylistUtils(client, videoHeaders) }

    fun resolveStreams(url: String, prefix: String) = resolveStreams(url) { "${prefix}StreamSilk:$it" }

    fun resolveStreams(url: String, videoNameGen: (String) -> String = { quality -> "StreamSilk:$quality" }): List<StreamResult> {
        val document = client.newCall(getRequest(url)).execute().asJsoup()
        val scriptData = document.select("script").firstOrNull { it.html().contains("h,u,n,t,e,r") }?.data() ?: return emptyList()
        val deHunt = JsHunter(scriptData).dehunt() ?: return emptyList()
        val link = extractLink(deHunt) ?: return emptyList()

        val subs = buildList {
            val subUrl = extractSubs(deHunt)
            if (!subUrl.isNullOrEmpty()) {
                runCatching {
                    client.newCall(getRequest(subUrl, videoHeaders)).execute().body.string()
                        .let { json.decodeFromString<List<SubtitleDto>>(it) }
                        .forEach { add(MediaTrack(it.file, it.label)) }
                }
            }
        }

        return playlistUtils.extractFromHls(link, videoNameGen = videoNameGen, subtitleList = subs)
    }

    private fun extractLink(script: String) = srcRegex.find(script)?.groupValues?.get(1)?.trim()

    private fun extractSubs(script: String) = subsRegex.find(script)?.groupValues?.get(1)?.trim()

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SubtitleDto(val file: String, val label: String)
}

private const val STREAM_SILK_URL = "https://streamsilk.com"
