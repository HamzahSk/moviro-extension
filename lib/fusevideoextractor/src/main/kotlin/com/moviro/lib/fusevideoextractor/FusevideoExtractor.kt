package com.moviro.lib.fusevideoextractor

import android.util.Base64
import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class FusevideoExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Fusevideo"
    override val mainUrl = "https://fusevideo.io"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        FusevideoExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> = runCatching {
        val newHeaders = headers.newBuilder()
            .set("Accept", "*/*")
            .set("Host", url.toHttpUrl().host)
            .set("Accept-Language", "en-US,en;q=0.5")
            .build()
        val document = client.newCall(getRequest(url, newHeaders)).execute().asJsoup()
        val dataUrl = document.selectFirst("script[src~=f/u/u/u/u]")?.attr("src")!!
        val dataDoc = client.newCall(getRequest(dataUrl, newHeaders)).execute().body.string()
        val encoded = Regex("atob\\(\"(.*?)\"\\)").find(dataDoc)?.groupValues?.get(1)!!
        val data = Base64.decode(encoded, Base64.DEFAULT).toString(Charsets.UTF_8)
        val jsonData = data.split("|||")[1].replace("\\", "")
        val videoUrl = Regex("\"(https://.*?/m/.*)\"").find(jsonData)?.groupValues?.get(1)!!
        PlaylistUtils(client, newHeaders).extractFromHls(videoUrl, videoNameGen = { "${prefix}Fusevideo - $it" })
    }.getOrDefault(emptyList())
}
