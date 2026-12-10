package com.moviro.lib.lycorisextractor

import android.util.Base64
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.await
import com.moviro.lib.core.awaitSuccess
import com.moviro.lib.core.bodyString
import com.moviro.lib.core.parseAs
import com.moviro.lib.core.toJsonRequestBody
import com.moviro.lib.core.useAsJsoup
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.json.JSONObject

class LycorisExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Lycoris"
    override val mainUrl = "https://www.lycoris.cafe"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        LycorisExtractor(com.moviro.lib.core.withReferer(client, referer)).getStreamsFromUrl(url, requestHeaders(referer), "")

    companion object {
        private const val GETLNKURL = "https://www.lycoris.cafe/api/watch/getVideoLink"

        private const val DECRYPTURL = "https://www.lycoris.cafe/api/watch/decryptVideoLink"

        private const val DECRYPT_API_KEY = "303a897d-sd12-41a8-84d1-5e4f5e208878"
    }

    // Credit: https://github.com/skoruppa/docchi-stremio-addon/blob/main/app/players/lycoris.py
    suspend fun getStreamsFromUrl(url: String, headers: Headers, prefix: String): List<StreamResult> {
        val videos = mutableListOf<StreamResult>()

        val document = client.newCall(
            getRequest(url, headers = headers),
        ).awaitSuccess().useAsJsoup()

        val script =
            document.selectFirst("script[type='application/json']")?.data() ?: return emptyList()

        val scriptData = script.parseAs<ScriptBody>()

        val data = scriptData.body.parseAs<ScriptEpisode>()

        val linkList = fetchAndDecodeVideo(client, headers, data.episodeInfo.id.toString())

        linkList.FHD?.takeIf { checkLinks(client, it) }?.let {
            videos.add(StreamResult(videoUrl = it, videoTitle = "${prefix}lycoris.cafe - 1080p"))
        }
        linkList.HD?.takeIf { checkLinks(client, it) }?.let {
            videos.add(StreamResult(videoUrl = it, videoTitle = "${prefix}lycoris.cafe - 720p"))
        }
        linkList.SD?.takeIf { checkLinks(client, it) }?.let {
            videos.add(StreamResult(videoUrl = it, videoTitle = "${prefix}lycoris.cafe - 480p"))
        }
        return videos
    }

    private suspend fun fetchAndDecodeVideo(client: OkHttpClient, headers: Headers, episodeId: String): VideoLinksApi {
        val decryptHeaders = headers.newBuilder()
            .add("x-api-key", DECRYPT_API_KEY)
            .add("Content-Type", "application/json")
            .build()

        val url: HttpUrl = GETLNKURL.toHttpUrl().newBuilder()
            .addQueryParameter("id", episodeId)
            .build()

        val encryptedText = client.newCall(getRequest(url))
            .awaitSuccess().bodyString()

        val textByte = encryptedText.toByteArray(Charsets.ISO_8859_1)

        val base64Data = Base64.encodeToString(textByte, Base64.DEFAULT)

        val jsonObject = JSONObject()
        jsonObject.put("encoded", base64Data)

        return client.newCall(postRequest(DECRYPTURL, headers = decryptHeaders, body = jsonObject.toJsonRequestBody()))
            .awaitSuccess()
            .parseAs<VideoLinksApi>()
    }

    private suspend fun checkLinks(client: OkHttpClient, link: String): Boolean {
        if (!link.contains("https://")) return false

        client.newCall(getRequest(link)).await().use { response ->
            return response.code == 200
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ScriptBody(
        val body: String,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ScriptEpisode(
        val episodeInfo: EpisodeInfo,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class EpisodeInfo(
        val id: Int? = null,
        val FHD: String? = null,
        val HD: String? = null,
        val SD: String? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VideoLinksApi(
        val HD: String? = null,
        val SD: String? = null,
        val FHD: String? = null,
        val Source: String? = null,
        val SourceMKV: String? = null,
    )
}
