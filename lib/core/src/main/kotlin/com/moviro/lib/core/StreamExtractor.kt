package com.moviro.lib.core

import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.newAudioFile
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.OkHttpClient

/** Parsing result shared by hosts that expand playlists or delegate to other hosts. */
data class StreamResult(
    val videoUrl: String,
    val videoTitle: String = "",
    val headers: Headers? = null,
    val subtitleTracks: List<MediaTrack> = emptyList(),
    val audioTracks: List<MediaTrack> = emptyList(),
    val resolution: Int? = null,
    val bitrate: Int? = null,
)

data class MediaTrack(val url: String, val lang: String)

val extractorClient: OkHttpClient get() = app.baseClient

/** Runs blocking OkHttp/decryption/WebView waits off the UI thread. */
abstract class StreamExtractor : ExtractorApi() {
    protected abstract suspend fun extractStreams(url: String, referer: String?): List<StreamResult>

    protected fun requestHeaders(referer: String?, baseHeaders: Headers = commonEmptyHeaders): Headers = baseHeaders.newBuilder().apply {
        referer?.takeIf(String::isNotBlank)?.let { set("Referer", it) }
    }.build()

    final override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val subtitles = mutableSetOf<String>()
        val links = mutableSetOf<String>()
        extractStreams(url, referer).forEach { stream ->
            stream.subtitleTracks.forEach { track ->
                val fixed = fixUrl(track.url, url)
                if (subtitles.add(fixed)) subtitleCallback(newSubtitleFile(track.lang, fixed))
            }
            val playable = stream.videoUrl
            if (playable.isBlank()) return@forEach
            val fixed = fixUrl(playable, url)
            if (!links.add(fixed)) return@forEach
            val headers = stream.headers?.toMap().orEmpty()
            val type = when {
                fixed.substringBefore('?').endsWith(".m3u8", true) -> ExtractorLinkType.M3U8
                fixed.substringBefore('?').endsWith(".mpd", true) -> ExtractorLinkType.DASH
                else -> ExtractorLinkType.VIDEO
            }
            callback(newExtractorLink(name, stream.videoTitle.ifBlank { name }, fixed, type) {
                this.referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value ?: referer.orEmpty()
                this.headers = headers
                this.audioTracks = stream.audioTracks.map { audio ->
                    newAudioFile(fixUrl(audio.url, url)) { this.headers = headers }
                }
                this.quality = stream.resolution ?: Regex("(\\d{3,4})[pP]?").find(stream.videoTitle)?.groupValues?.get(1)?.toIntOrNull()
                    ?: Qualities.Unknown.value
            })
        }
    }
}
