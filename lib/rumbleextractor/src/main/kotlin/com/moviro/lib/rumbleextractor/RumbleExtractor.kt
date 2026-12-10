package com.moviro.lib.rumbleextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import okhttp3.Headers
import okhttp3.OkHttpClient

class RumbleExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Rumble"
    override val mainUrl = "https://rumble.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        RumbleExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client, headers) }

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val apiId = Regex("(?:embed/|[?&]v=)([A-Za-z0-9]+)").find(url)?.groupValues?.get(1)
        val direct = apiId?.let { id ->
            runCatching {
                val response = client.newCall(com.moviro.lib.core.getRequest("https://rumble.com/embedJS/u3/?request=video&v=$id", headers)).execute()
                val root = response.use { com.moviro.lib.core.jsonInstance.readTree(it.body.string()) }
                root.get("ua")?.fields()?.asSequence()?.mapNotNull { (quality, sources) ->
                    val streamUrl = sources.firstOrNull()?.asText()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
                    StreamResult(videoUrl = streamUrl, videoTitle = "${prefix}Rumble ${quality}p", headers = headers)
                }?.toList().orEmpty()
            }.getOrDefault(emptyList())
        }.orEmpty()
        if (direct.isNotEmpty()) return direct
        val id = extractRumbleId(url) ?: return emptyList()
        val sourceUrl = "https://rumble.com/hls-vod/$id/playlist.m3u8"
        return playlistUtils.extractFromHls(sourceUrl, referer = url, subtitleList = emptyList(), videoNameGen = { q -> "$prefix $q" })
    }

    private val regex by lazy { Regex("""rumble\.com/embed/v([a-zA-Z0-9]+)""") }

    private fun extractRumbleId(url: String): String? = regex.find(url)?.groupValues?.get(1)
}
