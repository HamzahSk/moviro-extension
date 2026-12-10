package com.moviro.lib.bloggerextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.awaitSuccess
import com.moviro.lib.core.bodyString
import com.moviro.lib.core.parseAs
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody

class BloggerExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Blogger"
    override val mainUrl = "https://www.blogger.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        BloggerExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url, requestHeaders(referer))

    suspend fun resolveStreams(url: String, headers: Headers, suffix: String = ""): List<StreamResult> {
        val browserHeaders = headers.newBuilder().apply {
            if (get("User-Agent").isNullOrBlank()) set("User-Agent", BROWSER_UA)
        }.build()
        val body = client.newCall(getRequest(url, browserHeaders)).awaitSuccess().bodyString()
        return getEscapedVideos(body, browserHeaders, suffix)
            .ifEmpty { getStreamVideos(body, browserHeaders, suffix) }
            .ifEmpty { getRpcVideos(url, body, browserHeaders, suffix) }
    }

    internal fun getEscapedVideos(page: String, headers: Headers, suffix: String = ""): List<StreamResult> {
        val text = UNICODE_ESCAPE.replace(org.jsoup.parser.Parser.unescapeEntities(page, false)) {
            it.groupValues[1].toInt(16).toChar().toString()
        }.replace(BACKSLASH + "/", "/")
        return GOOGLEVIDEO_URL.findAll(text).mapNotNull { match ->
            val videoUrl = match.value
            val itag = ITAG.find(videoUrl)?.groupValues?.get(1) ?: return@mapNotNull null
            StreamResult(videoUrl = videoUrl, videoTitle = "Blogger ${qualityFromFormat(itag)} $suffix".trim(), headers = headers)
        }.distinctBy { ITAG.find(it.videoUrl)?.groupValues?.get(1) }.toList()
    }

    private fun getStreamVideos(body: String, headers: Headers, suffix: String = ""): List<StreamResult> {
        if (body.contains("errorContainer")) return emptyList()

        return body
            .substringAfter("\"streams\":[", "")
            .substringBefore("]")
            .split("},")
            .mapNotNull {
                val videoUrl = it.substringAfter("\"play_url\":\"").substringBefore('"')
                    .takeIf(String::isNotBlank)
                    ?: return@mapNotNull null
                val format = it.substringAfter("\"format_id\":").substringBefore('}')
                StreamResult(videoUrl = videoUrl, videoTitle = "Blogger - ${qualityFromFormat(format)} $suffix".trimEnd(), headers = headers)
            }
    }

    /**
     * Extract videos from the RPC URL
     * Based on https://github.com/FightFarewellFearless/AniFlix/blob/4b07254fc0051664691fd2f3c001dbd6b43e18ad/src/utils/scrapers/animeSeries.ts#L445
     */
    private suspend fun getRpcVideos(
        url: String,
        body: String,
        headers: Headers,
        suffix: String = "",
    ): List<StreamResult> {
        val token = url.toHttpUrl().queryParameter("token")?.takeIf(String::isNotBlank) ?: return emptyList()

        val formSessionId = body.substringAfter("FdrFJe\":\"").substringBefore("\"")
        val blogId = body.substringAfter("cfb2h\":\"").substringBefore("\"")
        val requestId = ((System.currentTimeMillis() / 1000L) % 86400L).toString()

        val rpcUrl = BLOGGER_BASE.toHttpUrl().newBuilder()
            .addPathSegments("_/BloggerVideoPlayerUi/data/batchexecute")
            .addQueryParameter("rpcids", "WcwnYd")
            .addQueryParameter("source-path", "/video.g")
            .addQueryParameter("f.sid", formSessionId)
            .addQueryParameter("bl", blogId)
            .addQueryParameter("hl", "en-US")
            .addQueryParameter("_reqid", requestId)
            .addQueryParameter("rt", "c")
            .build()
            .toString()

        val rpcBody =
            "f.req=%5B%5B%5B%22WcwnYd%22%2C%22%5B%5C%22$token%5C%22%2C%5C%22%5C%22%2C0%5D%22%2Cnull%2C%22generic%22%5D%5D%5D&".toRequestBody()
        val rpcHeaders = Headers.headersOf(
            "accept", "*/*",
            "accept-language", "en-US,en;q=0.9",
            "content-type", "application/x-www-form-urlencoded;charset=UTF-8",
            "priority", "u=1, i",
            "sec-fetch-dest", "empty",
            "sec-fetch-mode", "cors",
            "sec-fetch-site", "same-origin",
            "User-Agent", headers["User-Agent"] ?: "",
            "x-same-domain", "1",
            "Referer", BLOGGER_BASE,
        )

        val rpcString = client.newCall(postRequest(rpcUrl, body = rpcBody, headers = rpcHeaders))
            .awaitSuccess().bodyString()

        if (!rpcString.contains("https://")) return emptyList()

        return rpcString
            .substringAfter("[[\\\"", "")
            .substringBefore("]]]")
            .let { "\\\"$it]" }
            .split("],[")
            .mapNotNull {
                val videoUrl = it.substringAfter("\\\"", "")
                    .substringBefore("\\\"")
                    .takeIf(String::isNotBlank)
                    ?.let(::decodeDoubleEscapedJson)
                    ?: return@mapNotNull null

                val format = it.substringAfter("[").substringBefore("]")
                val quality = qualityFromFormat(format)
                StreamResult(videoUrl = videoUrl, videoTitle = "Blogger - $quality $suffix".trimEnd(), headers = headers)
            }
    }

    private fun decodeDoubleEscapedJson(value: String): String? = runCatching {
        // The RPC response wraps the URL in JSON double-escaped strings,
        // so it needs two decoding passes: escaped -> JSON string -> actual value
        val first = "\"$value\"".parseAs<String>()
        "\"$first\"".parseAs<String>()
    }.getOrNull()

    private fun qualityFromFormat(format: String): String = when (format) {
        "7" -> "240p"
        "18" -> "360p"
        "22" -> "720p"
        "37" -> "1080p"
        else -> "Unknown"
    }

    companion object {
        private const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36"

        private val BACKSLASH = 92.toChar().toString()

        // \uXXXX escapes in the JSON that Blogger embeds in its page.
        private val UNICODE_ESCAPE = Regex(Regex.escape(BACKSLASH) + "u([0-9a-fA-F]{4})")

        private val GOOGLEVIDEO_URL =
            Regex("""https://[a-z0-9.-]+\.googlevideo\.com/videoplayback\?[^"'\s<>""" + BACKSLASH + BACKSLASH + "]+")

        private val ITAG = Regex("""[?&]itag=(\d+)""")

        private const val BLOGGER_BASE = "https://www.blogger.com/"
    }
}
