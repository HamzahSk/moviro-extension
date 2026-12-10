package com.moviro.lib.fireplayerextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.asJsoup
import com.moviro.lib.unpacker.jsunpacker.JsUnpacker
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class FireplayerExtractor(
    private val client: OkHttpClient = com.moviro.lib.core.extractorClient,
    private val defaultHost: String? = null,
) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Fireplayer"
    override val mainUrl = "https://fireplayer.cc"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        FireplayerExtractor(com.moviro.lib.core.withReferer(client, referer), defaultHost).resolveStreams(url)

    fun resolveStreams(
        url: String,
        videoNameGen: (String) -> String = { quality -> quality },
        videoHost: String? = null,
    ): List<StreamResult> {
        val host = videoHost ?: defaultHost ?: "https://${url.toHttpUrl().host}"

        val headers = Headers.Builder()
            .set("X-Requested-With", "XMLHttpRequest")
            .set("Referer", host)
            .set("Origin", "https://${host.toHttpUrl().host}")
            .set("X-Requested-With", "XMLHttpRequest")
            .build()

        var id = url.substringAfterLast("/")

        if (id.length < 32) {
            val doc = client.newCall(getRequest(url, headers)).execute().asJsoup()

            val script =
                doc.selectFirst("script:containsData(eval):containsData(p,a,c,k,e,d)")?.data()
                    ?.replace(Regex("[\\u00E0-\\u00FC]"), "-") // Fix a bug in JsUnpacker with accents
                    ?.let(JsUnpacker::unpackAndCombine)
                    ?: doc.selectFirst("script:containsData(FirePlayer)")?.data()

            if (script?.contains("FirePlayer(") == true) {
                id = script.substringAfter("FirePlayer(\"").substringBefore('"')
            }
        }

        val postUrl = "$host/player/index.php?data=$id&do=getVideo"
        val body = FormBody.Builder()
            .add("hash", id)
            .add("r", "")
            .build()

        val masterUrl = client.newCall(postRequest(postUrl, headers, body = body)).execute()
            .body.string()
            .substringAfter("securedLink\":\"")
            .substringBefore('"')
            .replace("\\", "")

        val playlistUtils = PlaylistUtils(client, headers)

        return playlistUtils.extractFromHls(masterUrl, videoNameGen = videoNameGen)
    }
}
