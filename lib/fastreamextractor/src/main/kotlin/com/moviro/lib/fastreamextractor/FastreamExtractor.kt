package com.moviro.lib.fastreamextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.asJsoup
import com.moviro.lib.unpacker.jsunpacker.JsUnpacker
import com.moviro.lib.core.commonEmptyHeaders
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.OkHttpClient

class FastreamExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Fastream"
    override val mainUrl = "https://fastream.to"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        FastreamExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    private val videoHeaders by lazy {
        headers.newBuilder()
            .set("Referer", "$FASTREAM_URL/")
            .set("Origin", FASTREAM_URL)
            .build()
    }

    private val playlistUtils by lazy { PlaylistUtils(client, videoHeaders) }

    fun resolveStreams(url: String, prefix: String = "Fastream:", needsSleep: Boolean = true): List<StreamResult> {
        return runCatching {
            val firstDoc = client.newCall(getRequest(url, videoHeaders)).execute().asJsoup()

            if (needsSleep) Thread.sleep(5100L) // 5s is the minimum

            val scriptElement = if (firstDoc.select("input[name]").any()) {
                val form = FormBody.Builder().apply {
                    firstDoc.select("input[name]").forEach {
                        add(it.attr("name"), it.attr("value"))
                    }
                }.build()
                val doc = client.newCall(postRequest(url, videoHeaders, body = form)).execute().asJsoup()
                doc.selectFirst("script:containsData(jwplayer):containsData(vplayer)") ?: return emptyList()
            } else {
                firstDoc.selectFirst("script:containsData(jwplayer):containsData(vplayer)") ?: return emptyList()
            }

            val scriptData = scriptElement.data().let {
                when {
                    it.contains("eval(function(") -> JsUnpacker.unpackAndCombine(it)
                    else -> it
                }
            } ?: return emptyList()

            val videoUrl = scriptData.substringAfter("file:\"").substringBefore("\"").trim()

            return when {
                videoUrl.contains(".m3u8") -> {
                    playlistUtils.extractFromHls(videoUrl, videoNameGen = { "$prefix$it" })
                }
                else -> listOf(StreamResult(videoUrl = videoUrl, videoTitle = prefix, headers = videoHeaders))
            }
        }.getOrElse { emptyList() }
    }
}

private const val FASTREAM_URL = "https://fastream.to"
