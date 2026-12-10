package com.moviro.lib.vidoextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import okhttp3.OkHttpClient

class VidoExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Vido"
    override val mainUrl = "https://vido.lol"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        VidoExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    companion object {
        private const val VIDO_URL = "https://pink.vido.lol"
        private val REGEX_ID = Regex("master\\|(.*?)\\|")
    }

    private val playlistUtils by lazy { PlaylistUtils(client) }

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val document = client.newCall(getRequest(url)).execute().body.string()
        val id = REGEX_ID.find(document)?.groupValues?.get(1)
        val masterUrl = "$VIDO_URL/hls/$id/master.m3u8"
        return playlistUtils.extractFromHls(masterUrl, videoNameGen = { "${prefix}Vido - ($it)" })
    }
}
