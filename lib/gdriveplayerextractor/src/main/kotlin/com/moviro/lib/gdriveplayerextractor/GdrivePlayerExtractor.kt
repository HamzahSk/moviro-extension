package com.moviro.lib.gdriveplayerextractor

import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.cryptoaes.CryptoAES.decryptWithSalt
import com.moviro.lib.unpacker.Unpacker
import okhttp3.Headers
import okhttp3.OkHttpClient
import org.jsoup.Jsoup

class GdrivePlayerExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "GdrivePlayer"
    override val mainUrl = "https://gdriveplayer.to"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        GdrivePlayerExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url, name, requestHeaders(referer))

    fun resolveStreams(url: String, name: String, headers: Headers): List<StreamResult> {
        val newUrl = url.replace(".us", ".to").replace(".me", ".to")
        val body = client.newCall(getRequest(newUrl, headers = headers)).execute()
            .body.string()

        val subtitleList = Jsoup.parse(body).selectFirst("div:contains(\\.srt)")
            ?.let { element ->
                val subUrl = "https://gdriveplayer.to/?subtitle=" + element.text()
                listOf(MediaTrack(subUrl, "Subtitles"))
            } ?: emptyList()

        val eval = Unpacker.unpack(body).replace("\\", "")
        val json = com.moviro.lib.core.StreamJson.decodeFromString<com.fasterxml.jackson.databind.node.ObjectNode>(REGEX_DATAJSON.getFirst(eval))
        val sojson = REGEX_SOJSON.getFirst(eval)
            .split(Regex("\\D+"))
            .joinToString("") {
                Char(it.toInt()).toString()
            }
        val password = REGEX_PASSWORD.getFirst(sojson)
        val decrypted = decryptAES(password, json) ?: return emptyList()

        val secondEval = Unpacker.unpack(decrypted).replace("\\", "")
        return REGEX_VIDEOURL.findAll(secondEval)
            .distinctBy { it.groupValues[2] } // remove duplicates by quality
            .map {
                val qualityStr = it.groupValues[2]
                val quality = "$PLAYER_NAME ${qualityStr}p - $name"
                val videoUrl = "https:" + it.groupValues[1] + "&res=$qualityStr"
                StreamResult(videoUrl = videoUrl, videoTitle = quality, subtitleTracks = subtitleList)
            }.toList()
    }

    private fun decryptAES(password: String, json: com.fasterxml.jackson.databind.node.ObjectNode): String? {
        val salt = json["s"]!!.asText()
        val ciphertext = json["ct"]!!.asText()
        return decryptWithSalt(ciphertext, salt, password)
    }

    private fun Regex.getFirst(item: String): String = find(item)?.groups?.elementAt(1)?.value!!

    companion object {
        private const val PLAYER_NAME = "GDRIVE"

        private val REGEX_DATAJSON = Regex("data=\"(\\S+?)\";")
        private val REGEX_PASSWORD = Regex("var pass = \"(\\S+?)\"")
        private val REGEX_SOJSON = Regex("null,['|\"](\\w+)['|\"]")
        private val REGEX_VIDEOURL = Regex("file\":\"(\\S+?)\".*?res=(\\d+)")
    }
}
