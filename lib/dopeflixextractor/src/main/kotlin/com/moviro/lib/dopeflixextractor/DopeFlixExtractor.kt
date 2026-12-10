package com.moviro.lib.dopeflixextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.net.URLEncoder

class DopeFlixExtractor(
    private val client: OkHttpClient = com.moviro.lib.core.extractorClient,
    private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders,
    private val megaCloudAPI: String,
) : com.moviro.lib.core.StreamExtractor() {
    override val name = "DopeFlix"
    override val mainUrl = "https://megacloud.tv"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        DopeFlixExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers), megaCloudAPI).getStreamsFromUrl(url, name)

    private val json = com.moviro.lib.core.StreamJson

    private val playlistUtils by lazy { PlaylistUtils(client, headers) }

    companion object {
        private const val SOURCES_URL = "/embed-1/v3/e-1/getSources?id="
        private const val SOURCES_SPLITTER = "/e-1/"
    }

    fun getStreamsFromUrl(url: String, name: String): List<StreamResult> {
        val videos = getVideoDto(url)
        if (videos.isEmpty()) return emptyList()

        val subtitles = videos.first().tracks
            ?.filter { it.kind == "captions" }
            ?.map { MediaTrack(it.file, it.label) }
            .orEmpty()
            .let(playlistUtils::fixSubtitles)

        return videos.flatMap { video ->
            playlistUtils.extractFromHls(
                video.m3u8,
                videoNameGen = { "$name - $it" },
                subtitleList = subtitles,
                referer = "https://${url.toHttpUrl().host}/",
            )
        }
    }

    private fun getVideoDto(url: String): List<VideoDto> {
        val id = url.substringAfter(SOURCES_SPLITTER, "")
            .substringBefore("?", "")
            .ifEmpty { throw Exception("Failed to extract ID from URL") }

        val host = runCatching {
            url.toHttpUrl().host
        }.getOrNull() ?: throw IllegalStateException("MegaCloud host is invalid: $url")

        val megaCloudServerUrl = "https://$host"

        val megaCloudHeaders = headers.newBuilder()
            .add("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7")
            .add("X-Requested-With", "XMLHttpRequest")
            .add("Referer", "$megaCloudServerUrl/")
            .build()

        val responseNonce = client.newCall(getRequest(url, megaCloudHeaders))
            .execute().use { it.body.string() }
        val match1 = Regex("""\b[a-zA-Z0-9]{48}\b""").find(responseNonce)
        val match2 = Regex("""\b([a-zA-Z0-9]{16})\b.*?\b([a-zA-Z0-9]{16})\b.*?\b([a-zA-Z0-9]{16})\b""").find(responseNonce)

        val nonce = match1?.value ?: match2?.let {
            it.groupValues[1] + it.groupValues[2] + it.groupValues[3]
        } ?: throw IllegalStateException("Failed to extract nonce from response")

        val srcRes = client.newCall(getRequest("${megaCloudServerUrl}${SOURCES_URL}$id&_k=$nonce", megaCloudHeaders))
            .execute().use { it.body.string() }
        val data = json.decodeFromString<SourceResponseDto>(srcRes)

        return data.sources.mapNotNull { source ->
            val encoded = source.file

            val m3u8: String = if (!data.encrypted || ".m3u8" in encoded) {
                encoded
            } else {
                val key = requestNewKeyOrNull() ?: run {

                    return@mapNotNull null
                }
                val fullUrl = buildString {
                    append(megaCloudAPI)
                    append("?encrypted_data=").append(URLEncoder.encode(encoded, "UTF-8"))
                    append("&nonce=").append(URLEncoder.encode(nonce, "UTF-8"))
                    append("&secret=").append(URLEncoder.encode(key, "UTF-8"))
                }

                val decryptedResponse = client.newCall(getRequest(fullUrl))
                    .execute().use { it.body.string() }
                Regex("\"file\":\"(.*?)\"")
                    .find(decryptedResponse)
                    ?.groupValues?.getOrNull(1)
                    ?: throw Exception("StreamResult URL not found in decrypted response")
            }

            VideoDto(m3u8, data.tracks)
        }
    }

    private fun requestNewKeyOrNull(): String? = try {
        client.newCall(getRequest("https://raw.githubusercontent.com/yogesh-hacker/MegacloudKeys/refs/heads/main/keys.json"))
            .execute()
            .use { response ->
                if (!response.isSuccessful) {

                    return@use null
                }
                val jsonStr = response.body.string()
                if (jsonStr.isEmpty()) {

                    return@use null
                }
                json.decodeFromString<Map<String, String>>(jsonStr)["mega"]?.also {

                }
            }
    } catch (e: Exception) {

        null
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VideoDto(
        val m3u8: String = "",
        val tracks: List<TrackDto>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SourceResponseDto(
        val sources: List<SourceDto>,
        val encrypted: Boolean = true,
        val tracks: List<TrackDto>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SourceDto(
        val file: String,
        val type: String, // 'hls'
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class TrackDto(val file: String, val kind: String, val label: String = "")
}
