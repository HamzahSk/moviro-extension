package com.moviro.lib.streamhubextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import okhttp3.OkHttpClient

class StreamHubExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "StreamHub"
    override val mainUrl = "https://streamhub.gg"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        StreamHubExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client) }

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val document = client.newCall(getRequest(url)).execute().body.string()
        val id = REGEX_ID.find(document)?.groupValues?.get(1)
        val sub = REGEX_SUB.find(document)?.groupValues?.get(1)
        val masterUrl = "https://$sub.streamhub.ink/hls/,$id,.urlset/master.m3u8"
        return playlistUtils.extractFromHls(masterUrl, videoNameGen = { "${prefix}StreamHub - ($it)" })
    }

    companion object {
        private val REGEX_ID = Regex("urlset\\|(.*?)\\|")
        private val REGEX_SUB = Regex("width\\|(.*?)\\|")
    }
}
