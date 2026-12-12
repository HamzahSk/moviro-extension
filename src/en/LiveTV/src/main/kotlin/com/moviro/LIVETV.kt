package com.moviro

import com.moviro.lib.livetv.*

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.CLEARKEY_UUID
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newDrmExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.nio.charset.StandardCharsets
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class LIVETV(
    private val customName: String = "IPTV Player",
    private val customMainUrl: String = "https://fifabd.site/OPLLX7/LIVE2.m3u",
) : MainAPI() {
    private val playback = LIVETVPlayback()
    companion object {
        var context: android.content.Context? = null
        const val EXT_M3U = "#EXTM3U"
        const val EXT_INF = "#EXTINF"
        const val EXT_VLC_OPT = "#EXTVLCOPT"
    }

    override var lang = "en"
    override var mainUrl = customMainUrl
    override var name = customName
    override val hasMainPage = true
    override val hasChromecastSupport = true
    override val supportedTypes = setOf(
        TvType.Live,
    )
    private val headers = mapOf(
        "accept" to "*/*",
        "Cache-Control" to "no-cache, no-store",
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; rv:78.0) Gecko/20100101 Firefox/78.0",
    )

    private val customHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(HeaderReplacementInterceptor(headers))
            .build()
    }

    private suspend fun getWithCustomHeaders(url: String): String {
        val dynamicHeaders = headers.toMutableMap()
        var hasCustomHeaders = false
        val finalUrl: String

        if (!url.contains("|")) {
            finalUrl = url
        } else {
            val parts = url.split("|", limit = 2)
            finalUrl = parts[0]
            val headersPart = parts[1]
            val headerPairs = headersPart.split("&")
            for (pair in headerPairs) {
                val kv = pair.split("=", limit = 2)
                if (kv.size == 2) {
                    val key = kv[0].trim()
                    val value = kv[1].trim()
                    val existingKey = dynamicHeaders.keys.firstOrNull { it.equals(key, ignoreCase = true) }
                    if (existingKey != null) {
                        dynamicHeaders.remove(existingKey)
                    }
                    dynamicHeaders[key] = value
                    hasCustomHeaders = true
                }
            }
        }

        val request = Request.Builder()
            .url(finalUrl)
            .build()

        val client = if (hasCustomHeaders) {
            OkHttpClient.Builder()
                .addInterceptor(HeaderReplacementInterceptor(dynamicHeaders))
                .build()
        } else {
            customHttpClient
        }

        return client.newCall(request).execute().use { response ->
            response.body.string()
        }
    }

    private fun decryptContent(content: String): String {
        return try {
            if (content.startsWith(EXT_M3U) || content.startsWith(EXT_INF) || content.startsWith("#KODIPROP")) {
                return content
            }

            val trimmedContent = content.trim()

            if (trimmedContent.length < 79) {
                return trimmedContent
            }

            val prefix = trimmedContent.substring(0, 3)
            val suffix = trimmedContent.substring(trimmedContent.length - 3)
            val shift = trimmedContent[3].digitToIntOrNull(16)

            if (prefix.reversed() == suffix && shift != null) {
                val hexStr = trimmedContent.substring(4, trimmedContent.length - 3)
                if (hexStr.length >= 64 && hexStr.length % 2 == 0 && hexStr.matches(Regex("^[0-9a-fA-F]+$"))) {
                    val decrypted = decryptHexPayload(hexStr, shift)
                    if (decrypted != null) {
                        val extIndex = decrypted.indexOf("#EXT")
                        return if (extIndex != -1) decrypted.substring(extIndex) else decrypted
                    }
                }
            }

            val part1 = trimmedContent.substring(0, 10)
            val part2 = trimmedContent.substring(34, trimmedContent.length - 54)
            val part3 = trimmedContent.substring(trimmedContent.length - 10)
            val encryptedData = part1 + part2 + part3

            val ivBase64 = trimmedContent.substring(10, 34)
            val keyBase64 = trimmedContent.substring(trimmedContent.length - 54, trimmedContent.length - 10)

            val iv = Base64.decode(ivBase64, Base64.DEFAULT)
            val key = Base64.decode(keyBase64, Base64.DEFAULT)
            val encrypted = Base64.decode(encryptedData, Base64.DEFAULT)

            val cipher = Cipher.getInstance("AES/CBC/PKCS5PADDING")
            val secretKey = SecretKeySpec(key, "AES")
            val ivSpec = IvParameterSpec(iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, ivSpec)
            val decrypted = cipher.doFinal(encrypted)

            String(decrypted, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            content
        }
    }

    // the rotation moves every hex character by the shift amount, then the
    // first 16 bytes become the key, the next 16 the iv and the rest the payload
    private fun decryptHexPayload(hexStr: String, shift: Int): String? {
        return try {
            val hexChar = { idx: Int ->
                if (shift == 0) hexStr[idx] else hexStr[(shift + idx) % hexStr.length]
            }
            val getByte = { idx: Int ->
                ((Character.digit(hexChar(idx * 2), 16) shl 4) or
                    Character.digit(hexChar(idx * 2 + 1), 16)).toByte()
            }

            val key = ByteArray(16) { getByte(it) }
            val iv = ByteArray(16) { getByte(it + 16) }
            val ct = ByteArray(hexStr.length / 2) { getByte(it) }

            val cipher = Cipher.getInstance("AES/CBC/PKCS5PADDING")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest,
    ): HomePageResponse {
        LIVETVProviderManager.refreshFromFirebase()

        val rawContent = getWithCustomHeaders(mainUrl)
        val decryptedContent = decryptContent(rawContent)
        val data = IptvPlaylistParser().parseM3U(decryptedContent)
        return newHomePageResponse(
            data.items.groupBy { it.attributes["group-title"] }.map { group ->
                val title = group.key ?: ""
                val show = group.value.map { channel ->
                    val streamurl = channel.url.toString()
                    val channelname = channel.title.toString()
                    val posterurl = channel.attributes["tvg-logo"].toString()
                    val nation = channel.attributes["group-title"].toString()
                    val key = channel.key ?: ""
                    val keyid = channel.keyid ?: ""
                    val userAgent = channel.userAgent ?: ""
                    val cookie = channel.cookie ?: ""
                    val licenseUrl = channel.licenseUrl ?: ""
                    val headers = channel.headers
                    newLiveSearchResponse(
                        channelname,
                        LoadData(streamurl, channelname, posterurl, nation, key, keyid, userAgent, cookie, licenseUrl, channel.drmKeys, headers).toJson(),
                        TvType.Live,
                    )
                    {
                        this.posterUrl = posterurl
                        this.lang = channel.attributes["group-title"]
                    }
                }
                HomePageList(
                    title,
                    show,
                    isHorizontalImages = true,
                )
            },
            false,
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val rawContent = getWithCustomHeaders(mainUrl)
        val decryptedContent = decryptContent(rawContent)
        val data = IptvPlaylistParser().parseM3U(decryptedContent)
        return data.items.filter { it.title?.contains(query, ignoreCase = true) ?: false }.map { channel ->
            val streamurl = channel.url.toString()
            val channelname = channel.title.toString()
            val posterurl = channel.attributes["tvg-logo"].toString()
            val nation = channel.attributes["group-title"].toString()
            val key = channel.key ?: ""
            val keyid = channel.keyid ?: ""
            val userAgent = channel.userAgent ?: ""
            val cookie = channel.cookie ?: ""
            val licenseUrl = channel.licenseUrl ?: ""
            newLiveSearchResponse(
                channelname,
                LoadData(streamurl, channelname, posterurl, nation, key, keyid, userAgent, cookie, licenseUrl, channel.drmKeys, this.headers).toJson(),
                TvType.Live,
            )
            {
                this.posterUrl = posterurl
                this.lang = channel.attributes["group-title"]
            }
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val data = parseJson<LoadData>(url)
        return newLiveStreamLoadResponse(data.title, url, url)
        {
            this.posterUrl = data.poster
            this.plot = data.nation
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        return playback.apply {
            mainUrl = this@LIVETV.mainUrl
            name = this@LIVETV.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
