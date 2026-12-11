package com.moviro.lib.viu

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import java.util.UUID
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.AppUtils
import android.R.attr.mimeType
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.*

class ViuPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val mobileApiUrl = "https://api-gateway-global.viu.com/api/mobile"

 val tokenUrl = "https://api-gateway-global.viu.com/api/auth/token"

 val playbackUrl = "https://api-gateway-global.viu.com/api/playback/distribute"

 val areaId = "1004"

 val countryCode = "IQ"

 val languageId = "6"

 var cachedToken: String? = null

 var tokenExpiry: Long = 0

 val deviceId = UUID.randomUUID().toString()

 val baseHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 12)",
        "Accept" to "application/json",
        "Referer" to "https://www.viu.com/",
        "Origin" to "https://www.viu.com"
    )

 suspend fun getAuthToken(): String {
        val currentTime = System.currentTimeMillis() / 1000
        if (cachedToken != null && currentTime < tokenExpiry) {
            return cachedToken!!
        }

        val payload = mapOf(
            "countryCode" to countryCode,
            "platform" to "android",
            "platformFlagLabel" to "phone",
            "language" to languageId,
            "deviceId" to deviceId,
            "dataTrackingDeviceId" to UUID.randomUUID().toString(),
            "osVersion" to "33",
            "appVersion" to "2.23.0",
            "buildVersion" to "790",
            "carrierId" to "0",
            "carrierName" to "null",
            "appBundleId" to "com.vuclip.viu",
            "flavour" to "all"
        )

        val response = app.post(
            tokenUrl,
            headers = baseHeaders + mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            data = payload
        ).parsedSafe<TokenResponse>()

        val token = response?.token ?: response?.data?.token
        ?: throw Error("Failed to get Auth Token")

        val expiresIn = response?.expiresIn ?: response?.data?.expiresIn ?: 3600

        cachedToken = token
        tokenExpiry = currentTime + expiresIn

        return token
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val json = AppUtils.parseJson<Map<String, String>>(data)
            val ccsId = json["ccs"] ?: return false.also { Unit }
            val productId = json["pid"] ?: return false.also { Unit }

            val headers = mapOf(
                "Authorization" to "Bearer ${getAuthToken()}",
                "User-Agent" to "okhttp/4.12.0",
                "Accept" to "application/json",
                "Referer" to "https://www.viu.com/"
            )
            val detailUrl = "$mobileApiUrl?r=/vod/detail" +
                    "&product_id=$productId" +
                    "&platform_flag_label=phone" +
                    "&language_flag_id=$languageId" +
                    "&area_id=$areaId" +
                    "&os_flag_id=2" +
                    "&countryCode=$countryCode"

            val rawResponse = app.get(detailUrl, headers = headers).text

            val detailResp = AppUtils.parseJson<ViuDetailResponse>(rawResponse)
            val currentProduct = detailResp.data?.currentProduct

            if (currentProduct == null) {
            } else {
                val subsList = currentProduct.subtitles

                subsList?.forEachIndexed { index, sub ->
                    val subUrl = sub.url ?: sub.subtitleUrl
                    val subName = sub.name ?: "Unknown"
                    val subCode = sub.isoCode ?: sub.code ?: "und"

                    if (!subUrl.isNullOrEmpty()) {
                        subtitleCallback(
                            newSubtitleFile(
                                lang = subCode,
                                url = subUrl
                            )
                        )
                    } else {
                    }
                }
            }
            val playUrl = "$playbackUrl?ccs_product_id=$ccsId" +
                    "&platform_flag_label=phone" +
                    "&language_flag_id=$languageId" +
                    "&area_id=$areaId"

            val playResp = app.get(playUrl, headers = headers).parsedSafe<ViuPlaybackResponse>()
            val streams = playResp?.data?.stream?.url

            if (streams.isNullOrEmpty()) {
            } else {
                streams.forEach { (q, url) ->
                    callback(
                        newExtractorLink(
                            source = name,
                            name = "Viu ${q.uppercase()}",
                            url = url
                        ) {
                            referer = "https://www.viu.com/"
                            quality = when {
                                q.contains("1080") -> Qualities.P1080.value
                                q.contains("720") -> Qualities.P720.value
                                q.contains("480") -> Qualities.P480.value
                                q.contains("240") -> 240
                                else -> Qualities.Unknown.value
                            }
                        }
                    )
                }

            }

            true
        } catch (e: Exception) {
            false
        }
    }

data class ViuDetailResponse(
        @JsonProperty("data") val data: ViuDetailData?
    )

data class ViuDetailData(
        @JsonProperty("current_product") val currentProduct: ViuProductDetail?
    )

data class ViuProductDetail(
        @JsonProperty("product_id") val productId: String?,
        @JsonProperty("subtitle") val subtitles: List<ViuSubtitle>?
    )

data class ViuSubtitle(
        @JsonProperty("name") val name: String?,
        @JsonProperty("code") val code: String?,
        @JsonProperty("iso_code") val isoCode: String?,
        @JsonProperty("url") val url: String?,
        @JsonProperty("subtitle_url") val subtitleUrl: String?
    )

data class TokenResponse(
        @JsonProperty("token") val token: String?,
        @JsonProperty("expires_in") val expiresIn: Long?,
        @JsonProperty("data") val data: TokenData?
    )

data class TokenData(
        @JsonProperty("token") val token: String?,
        @JsonProperty("expires_in") val expiresIn: Long?
    )

data class ViuPlaybackResponse(
        @JsonProperty("data") val data: PlaybackData?
    )

data class PlaybackData(
        @JsonProperty("stream") val stream: PlaybackStream?
    )

data class PlaybackStream(
        @JsonProperty("url") val url: Map<String, String>?
    )
}
