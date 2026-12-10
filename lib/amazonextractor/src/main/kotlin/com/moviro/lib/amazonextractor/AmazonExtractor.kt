package com.moviro.lib.amazonextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.OkHttpClient

class AmazonExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Amazon"
    override val mainUrl = "https://www.amazon.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        AmazonExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client) }

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        if (url.contains("disable", true)) return emptyList()

        val document = client.newCall(getRequest(url)).execute().asJsoup()

        val shareIdScript = document.select("script:containsData(var shareId)").firstOrNull()?.data()
        if (shareIdScript.isNullOrBlank()) return emptyList()

        val shareId = shareIdScript.substringAfter("shareId = \"").substringBefore("\"")
        val amazonApiJsonUrl = "https://www.amazon.com/drive/v1/shares/$shareId?resourceVersion=V2&ContentType=JSON&asset=ALL"

        val amazonApiJson = client.newCall(getRequest(amazonApiJsonUrl)).execute().asJsoup()

        val epId = amazonApiJson.toString().substringAfter("\"id\":\"").substringBefore("\"")
        val amazonApiUrl = "https://www.amazon.com/drive/v1/nodes/$epId/children?resourceVersion=V2&ContentType=JSON&limit=200&sort=%5B%22kind+DESC%22%2C+%22modifiedDate+DESC%22%5D&asset=ALL&tempLink=true&shareId=$shareId"

        val amazonApi = client.newCall(getRequest(amazonApiUrl)).execute().asJsoup()

        val videoUrl = amazonApi.toString().substringAfter("\"FOLDER\":").substringAfter("tempLink\":\"").substringBefore("\"")

        val serverName = if (videoUrl.contains("&ext=es")) "AmazonES" else "Amazon"

        return if (videoUrl.contains(".m3u8")) {
            playlistUtils.extractFromHls(videoUrl, videoNameGen = { "${prefix}$serverName:$it" })
        } else {
            listOf(StreamResult(videoUrl = videoUrl, videoTitle = "${prefix}$serverName"))
        }
    }
}
