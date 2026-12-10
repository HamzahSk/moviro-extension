package com.moviro.lib.livetv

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




data class Playlist(
    val items: List<PlaylistItem> = emptyList(),
)

data class PlaylistItem(
    val title: String? = null,
    val attributes: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
    val url: String? = null,
    val userAgent: String? = null,
    val key: String? = null,
    val keyid: String? = null,
    val cookie: String? = null,
    val licenseUrl: String? = null,
    val drmKeys: Map<String, String> = emptyMap(),
)

    data class LoadData(
        val url: String,
        val title: String,
        val poster: String,
        val nation: String,
        val key: String,
        val keyid: String,
        val userAgent: String,
        val cookie: String,
        val licenseUrl: String,
        val drmKeys: Map<String, String> = emptyMap(),
        val headers: Map<String, String>,
    )


class LIVETVPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    companion object {
        var context: android.content.Context? = null
        const val EXT_M3U = "#EXTM3U"
        const val EXT_INF = "#EXTINF"
        const val EXT_VLC_OPT = "#EXTVLCOPT"
    }

    val headers = mapOf(
        "accept" to "*/*",
        "Cache-Control" to "no-cache, no-store",
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; rv:78.0) Gecko/20100101 Firefox/78.0",
    )

    fun String.base64ToHexOrNull(): String? {
        val raw = trim()
        val normalizedHex = raw.replace("-", "")
        if (normalizedHex.isNotEmpty() && normalizedHex.length % 2 == 0 && normalizedHex.matches(Regex("^[0-9a-fA-F]+$"))) {
            return normalizedHex.lowercase()
        }

        return try {
            val normalized = raw
                .replace('-', '+')
                .replace('_', '/')
                .let { value ->
                    val padding = (4 - (value.length % 4)) % 4
                    value + "=".repeat(padding)
                }
            val decoded = Base64.decode(normalized, Base64.DEFAULT)
            decoded.joinToString(separator = "") { byte -> "%02x".format(byte) }
        } catch (_: Exception) {
            null
        }
    }

    fun String.hexToBase64UrlOrNull(): String? {
        val normalizedHex = trim().replace("-", "")
        if (normalizedHex.isEmpty() || normalizedHex.length % 2 != 0 || !normalizedHex.matches(Regex("^[0-9a-fA-F]+$"))) {
            return null
        }

        return try {
            val bytes = normalizedHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    // playlists arrive in three shapes: plain m3u, a hex blob rotated by the
    // digit at index 3, or base64 with the key and iv embedded at fixed offsets
    fun getMpdStream(url: String, customHeaders: Map<String, String>): String {
        val client = OkHttpClient.Builder()
            .addInterceptor(HeaderReplacementInterceptor(customHeaders))
            .build()

        val request = Request.Builder()
            .url(url)
            .build()

        return client.newCall(request).execute().use { response ->
            response.body.string()
        }
    }

    fun getDRMKeysFromLicenseServer(url: String, kid: String): String {
        val userAgent = "Dalvik/2.1.0 (Linux; U; Android)"
        val client = OkHttpClient.Builder()
            .addInterceptor(
                HeaderReplacementInterceptor(
                    mapOf(
                        "User-Agent" to userAgent,
                        "Content-Type" to "application/json;charset=UTF-8",
                    )
                )
            )
            .build()

        val json = "{\"kids\":[\"$kid\"],\"type\":\"temporary\"}"
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body = json.toRequestBody(mediaType)

        val request = Request.Builder()
            .url(url)
            .post(body)
            .build()

        return client.newCall(request).execute().use { response ->
            val response = response.body.string()
            val jsonResponse = parseJson<Map<String, Any>>(response)
            @Suppress("UNCHECKED_CAST")
            val keys = jsonResponse["keys"] as? List<Map<String, String>> ?: return ""
            val matchedKey = keys.firstOrNull { it["kid"] == kid } ?: keys.firstOrNull() ?: return ""
            matchedKey["k"] ?: ""
        }
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val loadData = parseJson<LoadData>(data)
        if (loadData.url.contains("mpd")) {
            val headers = mutableMapOf<String, String>()
            headers.putAll(loadData.headers)
            if (loadData.userAgent.isNotEmpty()) {
                headers["User-Agent"] = loadData.userAgent
            }
            if (loadData.cookie.isNotEmpty()) {
                headers["Cookie"] = loadData.cookie
            }

            val hasValidKeys = loadData.key.isNotEmpty() && loadData.keyid.isNotEmpty() &&
                loadData.key.trim() != "null" && loadData.keyid.trim() != "null"
            val hasLicenseUrl = loadData.licenseUrl.isNotEmpty() && loadData.licenseUrl.trim() != "null"

            if (hasValidKeys) {
                var normalizedKey = loadData.key.base64ToHexOrNull() ?: loadData.key.trim()
                var normalizedKid = loadData.keyid.base64ToHexOrNull() ?: loadData.keyid.trim()

                if (loadData.drmKeys.isNotEmpty()) {
                    val mpdStr = getMpdStream(
                        url = loadData.url,
                        customHeaders = headers,
                    )
                    val regex = Regex("""cenc:default_KID=["']([0-9a-fA-F\-]{36})["']""")
                    val mpdKidHex = regex.find(mpdStr)
                        ?.groups
                        ?.get(1)
                        ?.value
                        ?.replace("-", "")
                        ?.lowercase()

                    if (!mpdKidHex.isNullOrEmpty()) {
                        val mappedKey = loadData.drmKeys[mpdKidHex]
                        if (!mappedKey.isNullOrEmpty()) {
                            normalizedKid = mpdKidHex
                            normalizedKey = mappedKey
                        }
                    }
                }

                val playerKey = normalizedKey.hexToBase64UrlOrNull() ?: normalizedKey
                val playerKid = normalizedKid.hexToBase64UrlOrNull() ?: normalizedKid

                callback.invoke(
                    newDrmExtractorLink(
                        this.name,
                        this.name,
                        loadData.url,
                        INFER_TYPE,
                        CLEARKEY_UUID,
                    )
                    {
                        this.quality = Qualities.Unknown.value
                        if (headers.isNotEmpty()) {
                            this.headers = headers
                        }
                        this.key = playerKey
                        this.kid = playerKid
                    }
                )
            } else if (hasLicenseUrl) {
                val mpdStr = getMpdStream(
                    url = loadData.url,
                    customHeaders = headers,
                )
                val regex = Regex("""cenc:default_KID=["']([0-9a-fA-F\-]{36})["']""")
                val matchResult = regex.find(mpdStr)
                val drmKid = matchResult?.groups?.get(1)?.value ?: UUID.randomUUID().toString()

                val drmKidBytes = drmKid.replace("-", "").chunked(2)
                    .map { it.toInt(16).toByte() }
                    .toByteArray()
                val drmKidBase64 = Base64.encodeToString(drmKidBytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

                val keyBase64 = getDRMKeysFromLicenseServer(
                    url = loadData.licenseUrl,
                    kid = drmKidBase64,
                )
                if (keyBase64.isNotEmpty()) {
                    callback.invoke(
                        newDrmExtractorLink(
                            this.name,
                            this.name,
                            loadData.url,
                            INFER_TYPE,
                            CLEARKEY_UUID,
                        )
                        {
                            this.quality = Qualities.Unknown.value
                            if (headers.isNotEmpty()) {
                                this.headers = headers
                            }
                            this.key = keyBase64.trim()
                            this.kid = drmKidBase64.trim()
                        }
                    )
                    return true
                }

                callback.invoke(
                    newDrmExtractorLink(
                        this.name,
                        this.name,
                        loadData.url,
                        INFER_TYPE,
                        CLEARKEY_UUID,
                    )
                    {
                        this.quality = Qualities.Unknown.value
                        if (headers.isNotEmpty()) {
                            this.headers = headers
                        }
                        this.licenseUrl = loadData.licenseUrl.trim()
                    }
                )
            } else {
                callback.invoke(
                    newExtractorLink(
                        this.name,
                        this.name,
                        url = loadData.url,
                        ExtractorLinkType.DASH,
                    ) {
                        this.referer = ""
                        this.quality = Qualities.Unknown.value
                        if (headers.isNotEmpty()) {
                            this.headers = headers
                        }
                    }
                )
            }
        } else if (loadData.url.contains("&e=.m3u")) {
            val headers = mutableMapOf<String, String>()
            headers.putAll(loadData.headers)
            if (loadData.userAgent.isNotEmpty()) {
                headers["User-Agent"] = loadData.userAgent
            }
            if (loadData.cookie.isNotEmpty()) {
                headers["Cookie"] = loadData.cookie
            }
            callback.invoke(
                newExtractorLink(
                    this.name,
                    this.name,
                    url = loadData.url,
                    ExtractorLinkType.M3U8,
                ) {
                    this.referer = ""
                    this.quality = Qualities.Unknown.value
                    if (headers.isNotEmpty()) {
                        this.headers = headers
                    }
                }
            )
        } else if (loadData.url.contains("play.php?")) {
            val headers = mutableMapOf("User-Agent" to loadData.userAgent)
            headers.putAll(loadData.headers)
            if (loadData.cookie.isNotEmpty()) {
                headers["Cookie"] = loadData.cookie
            }
            callback.invoke(
                newExtractorLink(
                    this.name,
                    this.name,
                    url = loadData.url,
                    ExtractorLinkType.M3U8,
                ) {
                    this.referer = ""
                    this.quality = Qualities.Unknown.value
                    this.headers = headers
                }
            )
        } else {
            val headers = mutableMapOf<String, String>()
            headers.putAll(loadData.headers)
            if (loadData.userAgent.isNotEmpty()) {
                headers["User-Agent"] = loadData.userAgent
            }
            if (loadData.cookie.isNotEmpty()) {
                headers["Cookie"] = loadData.cookie
            }
            callback.invoke(
                newExtractorLink(
                    this.name,
                    loadData.title,
                    url = loadData.url,
                    INFER_TYPE,
                ) {
                    this.referer = ""
                    this.quality = Qualities.Unknown.value
                    if (headers.isNotEmpty()) {
                        this.headers = headers
                    }
                }
            )
        }
        return true
    }

}
