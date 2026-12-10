package com.moviro.lib.upstreamextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import com.moviro.lib.unpacker.jsunpacker.JsUnpacker
import okhttp3.OkHttpClient

class UpstreamExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Upstream"
    override val mainUrl = "https://upstream.to"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        UpstreamExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> = runCatching {
        val jsE = client.newCall(getRequest(url)).execute().asJsoup().selectFirst("script:containsData(eval)")!!.data()
        val masterUrl = JsUnpacker.unpackAndCombine(jsE)!!.substringAfter("{file:\"").substringBefore("\"}")
        PlaylistUtils(client).extractFromHls(masterUrl, videoNameGen = { "${prefix}Upstream - $it" })
    }.getOrDefault(emptyList())
}
