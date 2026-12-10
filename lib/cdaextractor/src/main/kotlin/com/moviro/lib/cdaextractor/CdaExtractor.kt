package com.moviro.lib.cdaextractor

import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.asJsoup
import com.moviro.lib.core.toJsonBody
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class CdaExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Cda"
    override val mainUrl = "https://www.cda.pl"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        CdaExtractor(com.moviro.lib.core.withReferer(client, referer)).getStreamsFromUrl(url, requestHeaders(referer), "")

    private val json = com.moviro.lib.core.StreamJson

    fun getStreamsFromUrl(url: String, headers: Headers, prefix: String): List<StreamResult> {
        val embedHeaders = headers.newBuilder()
            .add("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .add("Host", url.toHttpUrl().host)
            .build()

        val document = client.newCall(
            getRequest(url, headers = embedHeaders),
        ).execute().asJsoup()

        // Nic lepszego nie wymyśliłem jak ktoś kto przegląda ten kod znajdzie sposób lepszy to chetnie przyjme radę <3
        // Do you have any idea how to write it differently? I will accept advice!

        val deletedMessage = "Materiał na który wskazywał ten link został usunięty przez jego właściciela lub Administratora!"

        if (document.toString().contains(deletedMessage)) return emptyList()

        val data = json.decodeFromString<PlayerData>(
            document.selectFirst("div[player_data]")!!.attr("player_data"),
        )
        return data.video.qualities.map { quality ->
            if (quality.value == data.video.quality && quality.value != "lq") {
                val videoUrl = decryptFile(data.video.file)
                StreamResult(videoUrl = videoUrl, videoTitle = "${prefix}cda.pl - ${quality.key}")
            } else {
                val jsonBody = """
                    {
                        "jsonrpc": "2.0",
                        "method": "videoGetLink",
                        "id": 1,
                        "params": [
                            "${data.video.id}",
                            "${quality.value}",
                            ${data.video.ts},
                            "${data.video.hash2}",
                            {}
                        ]
                    }
                """.trimIndent().toJsonBody()
                val postHeaders = Headers.headersOf(
                    "Content-Type",
                    "application/json",
                    "X-Requested-With",
                    "XMLHttpRequest",
                )
                val response = client.newCall(
                    postRequest("https://www.cda.pl/", headers = postHeaders, body = jsonBody),
                ).execute()
                val parsed = json.decodeFromString<PostResponse>(
                    response.body.string(),
                )
                StreamResult(videoUrl = parsed.result.resp, videoTitle = "${prefix}cda.pl - ${quality.key}")
            }
        }
    }

    // Credit: https://github.com/yt-dlp/yt-dlp/blob/master/yt_dlp/extractor/cda.py
    private fun decryptFile(a: String): String {
        var decrypted = a
        listOf("_XDDD", "_CDA", "_ADC", "_CXD", "_QWE", "_Q5", "_IKSDE").forEach { p ->
            decrypted = decrypted.replace(p, "")
        }
        decrypted = URLDecoder.decode(decrypted, StandardCharsets.UTF_8.toString())
        val b = mutableListOf<Char>()
        decrypted.forEach { c ->
            val f = c.code
            b.add(if (f in 33..126) (33 + (f + 14) % 94).toChar() else c)
        }
        decrypted = b.joinToString("")
        decrypted = decrypted.replace(".cda.mp4", "")
        listOf(".2cda.pl", ".3cda.pl").forEach { p ->
            decrypted = decrypted.replace(p, ".cda.pl")
        }
        if ("/upstream" in decrypted) {
            decrypted = decrypted.replace("/upstream", ".mp4/upstream")
            return "https://$decrypted"
        }
        return "https://$decrypted.mp4"
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class PlayerData(
        val video: VideoObject,
    ) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        data class VideoObject(
            val id: String,
            val file: String,
            val quality: String,
            val qualities: Map<String, String>,
            val ts: Int,
            val hash2: String,
        )
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class PostResponse(
        val result: ResultObject,
    ) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        data class ResultObject(
            val resp: String,
        )
    }
}
