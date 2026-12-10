package com.moviro.lib.chillxextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.unescapeUnicode
import okhttp3.Headers
import okhttp3.OkHttpClient

class ChillxExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Chillx"
    override val mainUrl = "https://chillx.top"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        ChillxExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStream(url)

    private val playlistUtils by lazy { PlaylistUtils(client, headers) }
    private val webViewResolver by lazy { WebViewResolver(client, headers) }

    companion object {
        private val REGEX_SOURCES = Regex("""sources:\s*\[\{"file":"([^"]+)""")
        private val REGEX_FILE = Regex("""file: ?"([^"]+)"""")
        private val REGEX_SOURCE = Regex("""source = ?"([^"]+)"""")
        private val REGEX_SUBS = Regex("""\{"file":"([^"]+)","label":"([^"]+)","kind":"captions","default":\w+\}""")
    }

    fun resolveStream(url: String, prefix: String = "Chillx - "): List<StreamResult> {
        val data = webViewResolver.getDecryptedData(url) ?: return emptyList()

        val masterUrl = REGEX_SOURCES.find(data)?.groupValues?.get(1)
            ?: REGEX_FILE.find(data)?.groupValues?.get(1)
            ?: REGEX_SOURCE.find(data)?.groupValues?.get(1)
            ?: return emptyList()

        val subtitleList = buildList {
            val subtitles = REGEX_SUBS.findAll(data)
            subtitles.forEach {
                add(MediaTrack(it.groupValues[1], it.groupValues[2].unescapeUnicode()))
            }
        }

        val videoList = playlistUtils.extractFromHls(
            playlistUrl = masterUrl,
            referer = url,
            videoNameGen = { "$prefix$it" },
            subtitleList = subtitleList,
        )

        return videoList.map {
            it.copy(
                subtitleTracks = playlistUtils.fixSubtitles(it.subtitleTracks),
            )
        }
    }
}
