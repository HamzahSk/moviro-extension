package com.moviro.lib.gogostreamextractor

import android.util.Base64
import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Element
import java.lang.Exception
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class GogoStreamExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "GogoStream"
    override val mainUrl = "https://gogostream.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        GogoStreamExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    private val json = com.moviro.lib.core.StreamJson
    private val playlistUtils by lazy { PlaylistUtils(client) }

    private fun Element.getBytesAfter(item: String) = className()
        .substringAfter(item)
        .filter(Char::isDigit)
        .toByteArray()

    fun resolveStreams(serverUrl: String): List<StreamResult> = runCatching {
        val document = client.newCall(getRequest(serverUrl)).execute().asJsoup()
        val iv = document.selectFirst("div.wrapper")!!.getBytesAfter("container-")
        val secretKey = document.selectFirst("body[class]")!!.getBytesAfter("container-")
        val decryptionKey = document.selectFirst("div.videocontent")!!.getBytesAfter("videocontent-")

        val decryptedAjaxParams = cryptoHandler(
            document.selectFirst("script[data-value]")!!.attr("data-value"),
            iv,
            secretKey,
            encrypt = false,
        ).substringAfter("&")

        val httpUrl = serverUrl.toHttpUrl()
        val host = "https://" + httpUrl.host
        val id = httpUrl.queryParameter("id") ?: throw Exception("error getting id")
        val encryptedId = cryptoHandler(id, iv, secretKey)
        val token = httpUrl.queryParameter("token")
        val qualityPrefix = if (token != null) "Gogostream - " else "Vidstreaming - "

        val jsonResponse = client.newCall(
            getRequest(
                "$host/encrypt-ajax.php?id=$encryptedId&$decryptedAjaxParams&alias=$id",
                Headers.headersOf(
                    "X-Requested-With",
                    "XMLHttpRequest",
                ),
            ),
        ).execute().body.string()

        val data = json.decodeFromString<EncryptedDataDto>(jsonResponse).data
        val sourceList = cryptoHandler(data, iv, decryptionKey, false)
            .let { json.decodeFromString<DecryptedDataDto>(it) }
            .source

        when {
            sourceList.size == 1 && sourceList.first().type == "hls" -> {
                val playlistUrl = sourceList.first().file
                playlistUtils.extractFromHls(playlistUrl, serverUrl, videoNameGen = { qualityPrefix + it })
            }
            else -> {
                val headers = Headers.headersOf("Referer", serverUrl)
                sourceList.map { video ->
                    StreamResult(videoUrl = video.file, videoTitle = qualityPrefix + video.label, headers = headers)
                }
            }
        }
    }.getOrElse { emptyList() }

    private fun cryptoHandler(
        string: String,
        iv: ByteArray,
        secretKeyString: ByteArray,
        encrypt: Boolean = true,
    ): String {
        val ivParameterSpec = IvParameterSpec(iv)
        val secretKey = SecretKeySpec(secretKeyString, "AES")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        return if (!encrypt) {
            cipher.init(Cipher.DECRYPT_MODE, secretKey, ivParameterSpec)
            String(cipher.doFinal(Base64.decode(string, Base64.DEFAULT)))
        } else {
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, ivParameterSpec)
            Base64.encodeToString(cipher.doFinal(string.toByteArray()), Base64.NO_WRAP)
        }
    }
}
