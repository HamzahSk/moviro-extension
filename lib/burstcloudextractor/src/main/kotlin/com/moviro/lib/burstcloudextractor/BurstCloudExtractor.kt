package com.moviro.lib.burstcloudextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.asJsoup
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.OkHttpClient

class BurstCloudExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "BurstCloud"
    override val mainUrl = "https://www.burstcloud.co"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        BurstCloudExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStream(url, requestHeaders(referer))

    private val json = com.moviro.lib.core.StreamJson

    fun resolveStream(url: String, headers: Headers, name: String = "BurstCloud", prefix: String = ""): List<StreamResult> {
        val newHeaders = headers.newBuilder().set("referer", BURSTCLOUD_URL).build()
        return runCatching {
            val response = client.newCall(getRequest(url, newHeaders)).execute()
            val document = response.asJsoup()
            val videoId = document.selectFirst("div#player")!!.attr("data-file-id")

            val formBody = FormBody.Builder()
                .add("fileId", videoId)
                .build()

            val jsonHeaders = headers.newBuilder().set("referer", document.location()).build()
            val request = postRequest("$BURSTCLOUD_URL/file/play-request/", jsonHeaders, formBody)
            val jsonString = client.newCall(request).execute().body.string()

            val jsonObj = json.decodeFromString<BurstCloudDto>(jsonString)
            val videoUrl = jsonObj.purchase.cdnUrl

            if (videoUrl.isNotEmpty()) {
                val quality = prefix + name
                listOf(StreamResult(videoUrl = videoUrl, videoTitle = quality, headers = newHeaders))
            } else {
                null
            }
        }.getOrNull().orEmpty()
    }
}

private const val BURSTCLOUD_URL = "https://www.burstcloud.co"
