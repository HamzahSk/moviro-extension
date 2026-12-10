package com.moviro.lib.luluextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.unpacker.autoUnpacker
import com.moviro.lib.core.bodyString
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.regex.Pattern

class LuluExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Lulu"
    override val mainUrl = "https://luluvdo.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        LuluExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url, "")

    private val headers = headers.newBuilder()
        .add("Referer", "https://luluvdo.com/")
        .add("Origin", "https://luluvdo.com")
        .build()

    // Credit: https://github.com/skoruppa/docchi-stremio-addon/blob/main/app/players/lulustream.py
    fun resolveStreams(url: String, prefix: String): List<StreamResult> {
        val videos = mutableListOf<StreamResult>()

        try {
            val html = client.newCall(getRequest(url, headers)).execute().bodyString()
            val m3u8Url = extractM3u8Url(html) ?: return emptyList()
            val fixedUrl = fixM3u8Link(m3u8Url)
            val quality = getResolution(fixedUrl)

            videos.add(StreamResult(videoUrl = fixedUrl, videoTitle = "${prefix}Lulu - $quality", headers = headers))
        } catch (e: Exception) {
            e.printStackTrace()
        }

        return videos
    }

    private fun extractM3u8Url(html: String): String? {
        return when {
            html.contains("eval(function(p,a,c,k,e") -> {
                val unpacked = autoUnpacker(html) ?: return null
                Pattern.compile("sources:\\[\\{file:\"([^\"]+)\"")
                    .matcher(unpacked)
                    .takeIf { it.find() }
                    ?.group(1)
            }
            else -> {
                Pattern.compile("sources: \\[\\{file:\"(https?://[^\"]+)\"")
                    .matcher(html)
                    .takeIf { it.find() }
                    ?.group(1)
            }
        }
    }

    private fun fixM3u8Link(link: String): String {
        val paramOrder = listOf("t", "s", "e", "f")
        val params = Pattern.compile("[?&]([^=]*)=([^&]*)").matcher(link).let { matcher ->
            generateSequence { if (matcher.find()) matcher.group(1) to matcher.group(2) else null }.toList()
        }

        val paramDict = mutableMapOf<String, String>()
        val extraParams = mutableMapOf<String, String>()

        params.forEachIndexed { index, (key, value) ->
            if (key.isNullOrEmpty()) {
                if (index < paramOrder.size) {
                    if (value != null) {
                        paramDict[paramOrder[index]] = value
                    }
                }
            } else {
                if (value != null) {
                    extraParams[key] = value
                }
            }
        }

        extraParams["i"] = "0.3"
        extraParams["sp"] = "0"

        val baseUrl = link.split("?")[0]

        val fixedLink = baseUrl.toHttpUrl().newBuilder()
        paramOrder.filter { paramDict.containsKey(it) }.forEach { key ->
            fixedLink.addQueryParameter(key, paramDict[key])
        }
        extraParams.forEach { (key, value) ->
            fixedLink.addQueryParameter(key, value)
        }

        return fixedLink.build().toString()
    }

    private fun getResolution(m3u8Url: String): String = try {
        val content = client.newCall(getRequest(m3u8Url, headers)).execute()
            .bodyString()

        Pattern.compile("RESOLUTION=\\d+x(\\d+)")
            .matcher(content)
            .takeIf { it.find() }
            ?.group(1)
            ?.let { "${it}p" }
            ?: "Unknown"
    } catch (_: Exception) {
        "Unknown"
    }
}
