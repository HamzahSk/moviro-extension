package com.moviro.lib.vidlandextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import com.moviro.lib.unpacker.jsunpacker.JsUnpacker
import okhttp3.OkHttpClient

class VidLandExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "VidLand"
    override val mainUrl = "https://vidland.co"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        VidLandExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    private val videoRegex by lazy { Regex("""hls[34]":\s*"([^"]*)"""") }

    private val playlistUtils by lazy { PlaylistUtils(client) }

    fun resolveStreams(url: String): List<StreamResult> {
        val document = client.newCall(getRequest(url)).execute().asJsoup()
        val script = document.selectFirst("script:containsData(eval)")
            ?.data()
            ?.let(JsUnpacker::unpackAndCombine)
            ?: return emptyList()

        return videoRegex.find(script)?.groupValues?.get(1)?.let {
            playlistUtils.extractFromHls(it, url, videoNameGen = { quality -> "VidLand: $quality" })
        } ?: emptyList()
    }
}
