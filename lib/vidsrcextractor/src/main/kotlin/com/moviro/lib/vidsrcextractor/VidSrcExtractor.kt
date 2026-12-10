package com.moviro.lib.vidsrcextractor

import android.util.Base64
import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.vidsrcextractor.MediaResponseBody.Result
import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.parseAs
import com.moviro.lib.core.rc4
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.net.URLDecoder

class VidsrcExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Vidsrc"
    override val mainUrl = "https://vidsrc.to"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        VidsrcExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url, name)

    private val playlistUtils by lazy { PlaylistUtils(client, headers) }
    private val json = com.moviro.lib.core.StreamJson

    fun resolveStreams(
        embedLink: String,
        hosterName: String,
        type: String = "",
        subtitleList: List<MediaTrack> = emptyList(),
    ): List<StreamResult> {
        val host = embedLink.toHttpUrl().host
        val apiUrl = getApiUrl(embedLink)

        val response = client.newCall(getRequest(apiUrl)).execute()
        val data = response.parseAs<MediaResponseBody>()

        val decrypted = vrfDecrypt(data.result)
        val result = json.decodeFromString<Result>(decrypted)

        return playlistUtils.extractFromHls(
            playlistUrl = result.sources.first().file,
            referer = "https://$host/",
            videoNameGen = { q -> hosterName + (if (type.isBlank()) "" else " - $type") + " - $q" },
            subtitleList = subtitleList + result.tracks.toTracks(),
        )
    }

    private fun getApiUrl(embedLink: String): String {
        val host = embedLink.toHttpUrl().host
        val params = embedLink.toHttpUrl().let { url ->
            url.queryParameterNames.map {
                Pair(it, url.queryParameter(it) ?: "")
            }
        }
        val vidId = embedLink.substringAfterLast("/").substringBefore("?")
        val apiSlug = encodeID(vidId, ENCRYPTION_KEY1)
        val h = encodeID(vidId, ENCRYPTION_KEY2)

        return buildString {
            append("https://")
            append(host)
            append("/mediainfo/")
            append(apiSlug)
            if (params.isNotEmpty()) {
                append("?")
                append(
                    params.joinToString("&") {
                        "${it.first}=${it.second}"
                    },
                )
                append("&h=$h")
            }
        }
    }

    private fun encodeID(videoID: String, key: String): String {
        val encrypted = rc4(key.toByteArray(), videoID.toByteArray())
        return Base64.encode(encrypted, Base64.DEFAULT)
            .toString(Charsets.UTF_8)
            .replace("+", "-")
            .replace("/", "_")
            .trim()
    }

    private fun List<Result.SubTrack>.toTracks(): List<MediaTrack> = filter {
        it.kind == "captions"
    }.mapNotNull {
        runCatching {
            MediaTrack(
                it.file,
                it.label,
            )
        }.getOrNull()
    }

    private fun vrfDecrypt(input: String): String {
        val vrf = rc4(DECRYPTION_KEY.toByteArray(), Base64.decode(input.toByteArray(), Base64.URL_SAFE))
        return URLDecoder.decode(vrf.toString(Charsets.UTF_8), "utf-8")
    }

    companion object {
        private const val ENCRYPTION_KEY1 = "8Qy3mlM2kod80XIK"
        private const val ENCRYPTION_KEY2 = "BgKVSrzpH2Enosgm"
        private const val DECRYPTION_KEY = "9jXDYBZUcTcTZveM"
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class MediaResponseBody(
    val status: Int,
    val result: String,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Result(
        val sources: List<Source>,
        val tracks: List<SubTrack> = emptyList(),
    ) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        data class Source(
            val file: String,
        )

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class SubTrack(
            val file: String,
            val label: String = "",
            val kind: String,
        )
    }
}
