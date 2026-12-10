package com.moviro.lib.netnaija

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.newSubtitleFile
import android.os.Looper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit




data class NetNaijaDub(
    @JsonProperty("subjectId") val subjectId: String? = null,
    @JsonProperty("detailPath") val detailPath: String? = null,
    @JsonProperty("lanName") val lanName: String? = null,
    @JsonProperty("lanCode") val lanCode: String? = null,
    @JsonProperty("type") val type: Int? = null,
    @JsonProperty("original") val original: Boolean? = null
)

data class NetNaijaEpisodeData(
    val dubs: List<NetNaijaDub>,
    val season: Int,
    val episode: Int
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaCover(
    @JsonProperty("url") val url: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaSubject(
    @JsonProperty("subjectId") val subjectId: String? = null,
    @JsonProperty("subjectType") val subjectType: Int? = null,
    @JsonProperty("title") val title: String? = null,
    @JsonProperty("description") val description: String? = null,
    @JsonProperty("releaseDate") val releaseDate: String? = null,
    @JsonProperty("duration") val duration: Int? = null,
    @JsonProperty("genre") val genre: String? = null,
    @JsonProperty("cover") val cover: NetNaijaCover? = null,
    @JsonProperty("countryName") val countryName: String? = null,
    @JsonProperty("dubs") val dubs: List<NetNaijaDub>? = null,
    @JsonProperty("imdbRatingValue") val imdbRatingValue: String? = null,
    @JsonProperty("trailer") val trailer: NetNaijaTrailer? = null,
    @JsonProperty("detailPath") val detailPath: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaTrailer(
    @JsonProperty("videoAddress") val videoAddress: NetNaijaTrailerVideo? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaTrailerVideo(
    @JsonProperty("url") val url: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaStaff(
    @JsonProperty("staffId") val staffId: String? = null,
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("character") val character: String? = null,
    @JsonProperty("avatarUrl") val avatarUrl: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaPager(
    @JsonProperty("hasMore") val hasMore: Boolean? = null,
    @JsonProperty("page") val page: String? = null,
    @JsonProperty("perPage") val perPage: Int? = null,
    @JsonProperty("totalCount") val totalCount: Int? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaTrendingData(
    @JsonProperty("subjectList") val subjectList: List<NetNaijaSubject>? = null,
    @JsonProperty("pager") val pager: NetNaijaPager? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaTrendingResponse(
    @JsonProperty("code") val code: Int? = null,
    @JsonProperty("data") val data: NetNaijaTrendingData? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaHomeSection(
    @JsonProperty("type") val type: String? = null,
    @JsonProperty("title") val title: String? = null,
    @JsonProperty("subjects") val subjects: List<NetNaijaSubject>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaHomeData(
    @JsonProperty("operatingList") val operatingList: List<NetNaijaHomeSection>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaHomeResponse(
    @JsonProperty("code") val code: Int? = null,
    @JsonProperty("data") val data: NetNaijaHomeData? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaListData(
    @JsonProperty("items") val items: List<NetNaijaSubject>? = null,
    @JsonProperty("pager") val pager: NetNaijaPager? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaListResponse(
    @JsonProperty("code") val code: Int? = null,
    @JsonProperty("data") val data: NetNaijaListData? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaRankingData(
    @JsonProperty("title") val title: String? = null,
    @JsonProperty("subjectList") val subjectList: List<NetNaijaSubject>? = null,
    @JsonProperty("pager") val pager: NetNaijaPager? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaRankingResponse(
    @JsonProperty("code") val code: Int? = null,
    @JsonProperty("data") val data: NetNaijaRankingData? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaResolution(
    @JsonProperty("resolution") val resolution: Int? = null,
    @JsonProperty("epNum") val epNum: Int? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaSeason(
    @JsonProperty("se") val se: Int? = null,
    @JsonProperty("maxEp") val maxEp: Int? = null,
    @JsonProperty("resolutions") val resolutions: List<NetNaijaResolution>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaResource(
    @JsonProperty("seasons") val seasons: List<NetNaijaSeason>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaDetailData(
    @JsonProperty("subject") val subject: NetNaijaSubject? = null,
    @JsonProperty("resource") val resource: NetNaijaResource? = null,
    @JsonProperty("stars") val stars: List<NetNaijaStaff>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaDetailResponse(
    @JsonProperty("code") val code: Int? = null,
    @JsonProperty("data") val data: NetNaijaDetailData? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaStream(
    @JsonProperty("format") val format: String? = null,
    @JsonProperty("id") val id: String? = null,
    @JsonProperty("url") val url: String? = null,
    @JsonProperty("resolutions") val resolutions: String? = null,
    @JsonProperty("size") val size: String? = null,
    @JsonProperty("duration") val duration: Int? = null,
    @JsonProperty("codecName") val codecName: String? = null,
    @JsonProperty("vipLocked") val vipLocked: Boolean? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaPlayData(
    @JsonProperty("streams") val streams: List<NetNaijaStream>? = null,
    @JsonProperty("hls") val hls: List<NetNaijaStream>? = null,
    @JsonProperty("dash") val dash: List<NetNaijaStream>? = null,
    @JsonProperty("limited") val limited: Boolean? = null,
    @JsonProperty("hasResource") val hasResource: Boolean? = null,
    @JsonProperty("vipLocked") val vipLocked: Boolean? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaPlayResponse(
    @JsonProperty("code") val code: Int? = null,
    @JsonProperty("data") val data: NetNaijaPlayData? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaCaption(
    @JsonProperty("id") val id: String? = null,
    @JsonProperty("lan") val lan: String? = null,
    @JsonProperty("lanName") val lanName: String? = null,
    @JsonProperty("url") val url: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaCaptionData(
    @JsonProperty("captions") val captions: List<NetNaijaCaption>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetNaijaCaptionResponse(
    @JsonProperty("code") val code: Int? = null,
    @JsonProperty("data") val data: NetNaijaCaptionData? = null
)


class NetNaijaPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val apiUrl = "https://h5-api.aoneroom.com"
    val bff = "$apiUrl/wefeed-h5api-bff"

    val ua = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    val baseHeaders = mapOf(
        "User-Agent" to ua,
        "Accept" to "application/json",
        "Origin" to mainUrl,
        "Referer" to "$mainUrl/",
        "X-Request-Lang" to "en",
        "X-Client-Info" to """{"timezone":"Asia/Kolkata"}"""
    )

    val playHeaders = mapOf(
        "Referer" to "$mainUrl/",
        "Origin" to mainUrl,
        "User-Agent" to ua
    )

    // browse channels used by the site's movies / tv-series / animated-series pages
    val mapper: ObjectMapper = jacksonObjectMapper()

    var jwtToken: String? = null
    val tokenMutex = Mutex()

    fun generateXClientToken(): String {
        val ts = System.currentTimeMillis() / 1000
        val reversed = ts.toString().reversed()
        val md5 = MessageDigest.getInstance("MD5").digest(reversed.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "$ts,$md5"
    }

    fun extractTokenFromResponse(response: com.lagradost.nicehttp.NiceResponse): String? {
        try {
            val xUser = response.headers?.get("x-user") ?: return null
            if (xUser.isBlank()) return null
            val token = mapper.readTree(xUser)["token"]?.asText()
            if (!token.isNullOrBlank()) {
                jwtToken = token
                return token
            }
        } catch (_: Exception) {}
        return null
    }

    // rows all want a token at once, single flight on the lightest list endpoint
    suspend fun ensureToken(): String {
        jwtToken?.let { return it }
        return tokenMutex.withLock {
            jwtToken?.let { return@withLock it }
            try {
                val headers = baseHeaders.toMutableMap()
                headers["X-Client-Token"] = generateXClientToken()
                val response = app.get("$bff/subject/trending?page=1&perPage=1", headers = headers)
                extractTokenFromResponse(response) ?: ""
            } catch (_: Exception) {
                ""
            }
        }
    }

    // play calls need the cookie, list calls need the bearer
    suspend fun authHeaders(extra: Map<String, String> = emptyMap()): Map<String, String> {
        val token = ensureToken()
        val headers = baseHeaders.toMutableMap()
        if (token.isNotEmpty()) {
            headers["Cookie"] = "token=$token"
            headers["Authorization"] = "Bearer $token"
        } else {
            headers["X-Client-Token"] = generateXClientToken()
        }
        headers.putAll(extra)
        return headers
    }

    // one /home response holds every section and the rows load in parallel,
    // so cache it behind the mutex and share across them
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val epData = try {
            parseJson<NetNaijaEpisodeData>(data)
        } catch (_: Exception) {
            return false
        }

        NetNaijaSources.register(epData.dubs.mapNotNull { sourceLabel(it) })

        // a source turned off in the settings is skipped entirely, its play
        // endpoint is never touched
        val dubs = epData.dubs.filter { dub ->
            sourceLabel(dub)?.let { NetNaijaSources.isEnabled(it) } == true
        }
        var found = false

        // soft subs only hang off the original audio stream, pull them once at the end
        var captionStream: Triple<String, String, String>? = null

        // one source per audio track, cloudstream's audioTracks can't handle dash manifests
        dubs.forEach { dub ->
            val dubSubjectId = dub.subjectId ?: return@forEach
            val dubDetailPath = dub.detailPath ?: return@forEach
            val label = sourceLabel(dub)
            if (label == null) return@forEach

            val playReferer = "$mainUrl/videoPlayPage/$dubDetailPath"
            val headers = authHeaders(mapOf(
                "X-Source" to "webNetnaijaSite",
                "Referer" to playReferer
            ))

            val playUrl = "$bff/subject/play?subjectId=$dubSubjectId" +
                "&se=${epData.season}&ep=${epData.episode}&detailPath=$dubDetailPath"

            val playData = try {
                val resp = app.get(playUrl, headers = headers)
                extractTokenFromResponse(resp)
                parseJson<NetNaijaPlayResponse>(resp.text).data
            } catch (_: Exception) {
                return@forEach
            } ?: return@forEach

            val mp4Streams = playData.streams ?: emptyList()
            mp4Streams.forEach { stream ->
                val url = stream.url ?: return@forEach
                val resolution = stream.resolutions ?: return@forEach
                if (stream.vipLocked == true) return@forEach

                val qualityInt = resolution.toIntOrNull()
                val qualityLabel = when (qualityInt) {
                    360 -> Qualities.P360.value
                    480 -> Qualities.P480.value
                    720 -> Qualities.P720.value
                    1080 -> Qualities.P1080.value
                    else -> Qualities.Unknown.value
                }
                val sizeBytes = stream.size?.toLongOrNull() ?: 0
                val sizeLabel = if (sizeBytes > 0) " (${sizeBytes / (1024 * 1024)}MB)" else ""

                callback.invoke(
                    newExtractorLink(
                        "NetNaija $label",
                        "$label ${resolution}p${sizeLabel}",
                        url,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "$mainUrl/"
                        this.quality = qualityLabel
                        this.headers = playHeaders
                    }
                )
                found = true
            }

            if ((dub.original == true || captionStream == null) && mp4Streams.isNotEmpty()) {
                mp4Streams.first().id?.let { streamId ->
                    captionStream = Triple(streamId, dubSubjectId, dubDetailPath)
                }
            }

            playData.dash?.forEach { dashStream ->
                val url = dashStream.url ?: return@forEach
                callback.invoke(
                    newExtractorLink(
                        "NetNaija $label",
                        "$label DASH (Adaptive)",
                        url,
                        type = ExtractorLinkType.DASH
                    ) {
                        this.referer = "$mainUrl/"
                        this.headers = playHeaders
                    }
                )
                found = true
            }

            playData.hls?.forEach { hlsStream ->
                val url = hlsStream.url ?: return@forEach
                val resolution = hlsStream.resolutions ?: "0"
                try {
                    M3u8Helper.generateM3u8(
                        "NetNaija $label HLS ${resolution}p",
                        url,
                        "$mainUrl/",
                        headers = playHeaders
                    ).forEach(callback)
                    found = true
                } catch (e: Exception) {
                    callback.invoke(
                        newExtractorLink(
                            "NetNaija $label",
                            "$label HLS ${resolution}p",
                            url,
                            type = ExtractorLinkType.M3U8
                        ) {
                            this.referer = "$mainUrl/"
                            this.headers = playHeaders
                        }
                    )
                    found = true
                }
            }
        }

        captionStream?.let { (streamId, subjectId, detailPath) ->
            fetchSubtitles(streamId, subjectId, detailPath, subtitleCallback)
        }

        return found
    }

    // "English dub" -> English Dub, "Arabic sub" -> Arabic Hardsub
    fun sourceLabel(dub: NetNaijaDub): String? {
        val lanName = dub.lanName ?: return null
        if (dub.original == true) return "Original"
        val base = lanName.substringBefore(" dub").substringBefore(" sub").trim()
        if (base.isEmpty()) return null
        val pretty = when (base.lowercase()) {
            "ptbr" -> "PT-BR"
            "esla" -> "ES-LA"
            else -> base.replaceFirstChar { it.uppercase() }
        }
        return if (dub.type == 1) "$pretty Hardsub" else "$pretty Dub"
    }

    suspend fun fetchSubtitles(
        streamId: String,
        subjectId: String,
        detailPath: String,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        try {
            val captionUrl = "$bff/subject/caption" +
                "?format=MP4&id=$streamId&subjectId=$subjectId&detailPath=$detailPath"
            val response = app.get(captionUrl, headers = authHeaders(mapOf("X-Source" to "webNetnaijaSite")))
            val data = parseJson<NetNaijaCaptionResponse>(response.text).data
            data?.captions?.forEach { caption ->
                val url = caption.url ?: return@forEach
                val lang = caption.lanName ?: caption.lan ?: "Unknown"
                subtitleCallback.invoke(newSubtitleFile(lang, url))
            }
        } catch (_: Exception) {}
    }


}
