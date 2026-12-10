package com.moviro.lib.buzzheavierextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import com.moviro.lib.core.parseAs
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

class BuzzheavierExtractor(
    private val client: OkHttpClient = com.moviro.lib.core.extractorClient,
    private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders,
) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Buzzheavier"
    override val mainUrl = "https://buzzheavier.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        BuzzheavierExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    companion object {
        private val SIZE_REGEX = Regex("""Size\s*-\s*([0-9.]+\s*[GMK]B)""")
    }

        fun resolveStreams(url: String, prefix: String = "Buzzheavier - ", proxyUrl: String? = null): List<StreamResult> {
        val httpUrl = url.toHttpUrl()
        val id = httpUrl.pathSegments.first()

        val dlHeaders = headers.newBuilder().apply {
            add("Accept", "*/*")
            add("HX-Current-URL", url)
            add("HX-Request", "true")
            add("Priority", "u=1, i")
            add("Referer", url)
        }.build()

        val videoHeaders = headers.newBuilder().apply {
            add("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7")
            add("Priority", "u=0, i")
            add("Referer", url)
        }.build()

        val siteRequest = client.newCall(getRequest(url)).execute()
        val parsedHtml = siteRequest.asJsoup()
        val detailsText = parsedHtml.selectFirst("li:contains(Details:)")?.text() ?: ""
        val size = SIZE_REGEX.find(detailsText)?.groupValues?.getOrNull(1)?.trim() ?: "Unknown"

        val downloadRequest = getRequest("https://${httpUrl.host}/$id/download", dlHeaders)
        val path = client.executeWithRetry(downloadRequest, 5, 204).use { response ->
            response.header("hx-redirect").orEmpty()
        }

        val videoUrl = if (path.isNotEmpty()) {
            if (path.startsWith("http")) path else "https://${httpUrl.host}$path"
        } else if (proxyUrl?.isNotEmpty() == true) {
            client.executeWithRetry(getRequest(proxyUrl + id), 5, 200).parseAs<UrlDto>().url
        } else {
            return emptyList()
        }

        return listOf(StreamResult(videoUrl = videoUrl, videoTitle = "${prefix}$size", headers = videoHeaders))
    }

    private fun OkHttpClient.executeWithRetry(request: Request, maxRetries: Int, validCode: Int): Response {
        var response: Response? = null
        for (attempt in 0 until maxRetries) {
            response?.close()
            response = this.newCall(request).execute()
            if (response.code == validCode) {
                return response
            }
            if (attempt < maxRetries - 1) {
                Thread.sleep(1000)
            }
        }
        return response ?: throw IOException("Failed to execute request after $maxRetries attempts")
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class UrlDto(val url: String)
}
