package com.moviro.lib.googledriveextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class GoogleDriveExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "GoogleDrive"
    override val mainUrl = "https://drive.google.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        GoogleDriveExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(Regex("""/d/([\w-]+)|[?&]id=([\w-]+)""").find(url)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() } ?: url)

    companion object {
        private const val ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
    }

    private val cookieList = client.cookieJar.loadForRequest("https://drive.google.com".toHttpUrl())

    fun resolveStreams(itemId: String, videoName: String = "Video"): List<StreamResult> {
        val url = "https://drive.usercontent.google.com/download?id=$itemId"
        val docHeaders = headers.newBuilder().apply {
            add("Accept", ACCEPT)
            add("Cookie", cookieList.toStr())
        }.build()

        val docResp = client.newCall(
            getRequest(url, docHeaders),
        ).execute()

        if (!docResp.peekBody(15).string().equals("<!DOCTYPE html>", true)) {
            docResp.close()
            return listOf(
                StreamResult(videoUrl = url, videoTitle = videoName, headers = docHeaders),
            )
        }

        val document = docResp.asJsoup()

        val itemSize = document.selectFirst("span.uc-name-size")
            ?.let { " ${it.ownText().trim()} " }
            ?: ""

        val videoUrl = url.toHttpUrl().newBuilder().apply {
            document.select("input[type=hidden]").forEach {
                setQueryParameter(it.attr("name"), it.attr("value"))
            }
        }.build().toString()

        return listOf(
            StreamResult(videoUrl = videoUrl, videoTitle = videoName + itemSize, headers = docHeaders),
        )
    }

    private fun List<Cookie>.toStr(): String = this.joinToString("; ") { "${it.name}=${it.value}" }
}
