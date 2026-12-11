package com.moviro.lib.roarzone

import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.AppUtils
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import com.lagradost.nicehttp.Requests

class RoarZonePlayback(private val getMainUrl: () -> String, private val getName: () -> String, private val http: Requests = app) {
    private val mainUrl get() = getMainUrl()
    private val name get() = getName()
    private data class EmbySession(val userId: String, val token: String)

    private val authMutex = Mutex()
    private val deviceId = "cloudstream-roarzone-${UUID.randomUUID()}"
    private val embyAuthHeader =
        "MediaBrowser Client=\"CloudStream\", Device=\"Android\", DeviceId=\"$deviceId\", Version=\"1.0.0\""

    @Volatile
    private var cachedSession: EmbySession? = null

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val itemIdQueryRegex = Regex("""[?&]id=([A-Za-z0-9_-]+)""")

    private suspend fun getSession(forceRefresh: Boolean = false): EmbySession {
        if (!forceRefresh) {
            cachedSession?.let { return it }
        }
        return authMutex.withLock {
            if (!forceRefresh) {
                cachedSession?.let { return@withLock it }
            }
            val session = authenticateGuest()
            cachedSession = session
            session
        }
    }

    private suspend fun authenticateGuest(): EmbySession {
        val primary = tryAuthenticate("RoarZone_Guest")
        if (primary != null) return primary

        val publicUsersResp = http.get(
            "$mainUrl/Users/Public",
            headers = mapOf("X-Emby-Authorization" to embyAuthHeader),
            cacheTime = 0
        )
        if (publicUsersResp.code in 200..299) {
            val users = AppUtils.parseJson<Array<EmbyUser>>(publicUsersResp.text)
            val guestUser = users.firstOrNull { !it.hasPassword } ?: users.firstOrNull()
            if (guestUser != null) {
                tryAuthenticate(guestUser.name)?.let { return it }
            }
        }

        throw ErrorLoadingException("Failed to authenticate with RoarZone Emby server")
    }

    private suspend fun tryAuthenticate(username: String): EmbySession? {
        val payload = """{"Username":"${escapeJson(username)}","Pw":""}"""
        val resp = http.post(
            "$mainUrl/Users/AuthenticateByName",
            headers = mapOf(
                "X-Emby-Authorization" to embyAuthHeader,
                "Content-Type" to "application/json"
            ),
            requestBody = payload.toRequestBody(jsonMediaType)
        )
        if (resp.code !in 200..299) return null
        val auth = AppUtils.parseJson<EmbyAuthResponse>(resp.text)
        val token = auth.accessToken?.takeIf { it.isNotBlank() } ?: return null
        val userId = auth.user?.id?.takeIf { it.isNotBlank() } ?: return null
        return EmbySession(userId, token)
    }

    suspend fun embyRequest(
        pathBuilder: (userId: String) -> String,
        postJsonBody: String? = null,
        cacheTimeMinutes: Int = 10
    ): NiceResponse {
        var session = getSession()
        repeat(2) { attempt ->
            val path = pathBuilder(session.userId)
            val fullUrl = if (path.startsWith("http")) path else "$mainUrl$path"
            val headers = buildMap {
                put("X-Emby-Token", session.token)
                put("X-Emby-Authorization", embyAuthHeader)
                if (postJsonBody != null) put("Content-Type", "application/json")
            }
            val resp = if (postJsonBody != null) {
                http.post(
                    fullUrl,
                    headers = headers,
                    requestBody = postJsonBody.toRequestBody(jsonMediaType)
                )
            } else {
                http.get(
                    fullUrl,
                    headers = headers,
                    cacheTime = cacheTimeMinutes
                )
            }
            if (resp.code == 401 && attempt == 0) {
                session = getSession(forceRefresh = true)
            } else {
                return resp
            }
        }
        throw ErrorLoadingException("Unauthorized response from RoarZone Emby server")
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val itemId = extractItemId(data) ?: data.trim()
        if (itemId.isEmpty()) return false

        val playbackProfile = """
            {
              "DeviceProfile": {
                "MaxStreamingBitrate": 120000000,
                "DirectPlayProfiles": [
                  {"Container": "mp4,m4v,mkv,webm,mov,avi,ts", "Type": "Video"}
                ],
                "TranscodingProfiles": [
                  {
                    "Container": "ts",
                    "Type": "Video",
                    "AudioCodec": "aac,mp3,ac3,eac3",
                    "VideoCodec": "h264,hevc",
                    "Protocol": "hls"
                  }
                ]
              }
            }
        """.trimIndent()

        var mediaSources: List<EmbyMediaSource> = emptyList()
        val pbResp = embyRequest(
            pathBuilder = { userId -> "/Items/$itemId/PlaybackInfo?UserId=$userId" },
            postJsonBody = playbackProfile,
            cacheTimeMinutes = 0
        )
        if (pbResp.code in 200..299) {
            mediaSources = AppUtils.parseJson<EmbyPlaybackInfoResponse>(pbResp.text).mediaSources
        }

        if (mediaSources.isEmpty()) {
            val itemResp = embyRequest(
                pathBuilder = { userId -> "/Users/$userId/Items/$itemId" },
                cacheTimeMinutes = 0
            )
            if (itemResp.code in 200..299) {
                mediaSources = AppUtils.parseJson<EmbyItem>(itemResp.text).mediaSources
            }
        }

        if (mediaSources.isEmpty()) return false
        val token = getSession().token
        var emitted = false

        mediaSources.forEachIndexed { index, ms ->
            val sourceId = ms.id.ifBlank { "mediasource_$itemId" }
            emitSubtitles(itemId, sourceId, ms.mediaStreams, token, subtitleCallback)

            val videoStream = ms.mediaStreams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
            val quality = inferQualityValue(videoStream)
            val labelSuffix = buildMediaSourceLabel(ms, videoStream, index, mediaSources.size)

            val directUrl = buildDirectStreamUrl(itemId, sourceId, ms, token)
            callback.invoke(
                newExtractorLink(
                    source = this.name,
                    name = "${this.name} [Direct$labelSuffix]",
                    url = directUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.quality = quality
                }
            )
            emitted = true

            val hlsUrl = buildHlsUrl(itemId, sourceId, ms, token)
            callback.invoke(
                newExtractorLink(
                    source = this.name,
                    name = "${this.name} [HLS$labelSuffix]",
                    url = hlsUrl,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.quality = quality
                }
            )
        }

        return emitted
    }

    private suspend fun emitSubtitles(
        itemId: String,
        mediaSourceId: String,
        streams: List<EmbyMediaStream>,
        token: String,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        val textCodecs = setOf("srt", "subrip", "vtt", "webvtt", "ass", "ssa")
        streams
            .filter { stream ->
                stream.type.equals("Subtitle", ignoreCase = true) && (
                    stream.isTextSubtitleStream ||
                        stream.supportsExternalStream ||
                        stream.codec?.lowercase() in textCodecs
                    )
            }
            .forEach { sub ->
                val ext = when (sub.codec?.lowercase()) {
                    "vtt", "webvtt" -> "vtt"
                    else -> "srt"
                }
                val subUrl =
                    "$mainUrl/Videos/$itemId/$mediaSourceId/Subtitles/${sub.index}/Stream.$ext?api_key=$token"
                val langBase = sub.displayLanguage?.takeIf { it.isNotBlank() }
                    ?: sub.language?.takeIf { it.isNotBlank() }
                    ?: "Subtitle"
                val titleExtra = sub.title?.trim()?.takeIf {
                    it.isNotEmpty() && !it.equals(langBase, ignoreCase = true)
                }
                val label = if (titleExtra != null) "$langBase ($titleExtra)" else langBase
                subtitleCallback.invoke(newSubtitleFile(label, subUrl))
            }
    }

    private fun buildDirectStreamUrl(
        itemId: String,
        mediaSourceId: String,
        ms: EmbyMediaSource,
        token: String
    ): String {
        val rawDirect = ms.directStreamUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (rawDirect != null) {
            val full = if (rawDirect.startsWith("http")) rawDirect else "$mainUrl$rawDirect"
            return if ("api_key=" in full) full else appendQueryParam(full, "api_key=$token")
        }
        val ext = ms.container?.trim()?.takeIf { it.isNotEmpty() }?.let { ".$it" } ?: ""
        return "$mainUrl/Videos/$itemId/stream$ext?Static=true&MediaSourceId=$mediaSourceId&api_key=$token"
    }

    private fun buildHlsUrl(
        itemId: String,
        mediaSourceId: String,
        ms: EmbyMediaSource,
        token: String
    ): String {
        val rawTranscode = ms.transcodingUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (rawTranscode != null) {
            val full = if (rawTranscode.startsWith("http")) rawTranscode else "$mainUrl$rawTranscode"
            return if ("api_key=" in full) full else appendQueryParam(full, "api_key=$token")
        }
        return "$mainUrl/Videos/$itemId/master.m3u8" +
            "?MediaSourceId=$mediaSourceId" +
            "&api_key=$token" +
            "&VideoCodec=h264,hevc" +
            "&AudioCodec=aac,mp3,ac3,eac3" +
            "&MaxStreamingBitrate=20000000"
    }

    private fun buildMediaSourceLabel(
        ms: EmbyMediaSource,
        videoStream: EmbyMediaStream?,
        index: Int,
        total: Int
    ): String {
        val parts = buildList {
            if (total > 1) add("#${index + 1}")
            videoStream?.height?.let { h ->
                when {
                    h >= 2160 -> add("4K")
                    h >= 1080 -> add("1080p")
                    h >= 720 -> add("720p")
                    h >= 480 -> add("480p")
                    else -> add("${h}p")
                }
            }
            ms.container?.uppercase()?.takeIf { it.isNotBlank() }?.let { add(it) }
            ms.size?.takeIf { it > 0 }?.let { bytes ->
                val gb = bytes / (1024.0 * 1024.0 * 1024.0)
                if (gb >= 1.0) {
                    add(String.format("%.2f GB", gb))
                } else {
                    val mb = bytes / (1024.0 * 1024.0)
                    add(String.format("%.0f MB", mb))
                }
            }
        }
        return if (parts.isNotEmpty()) " ${parts.joinToString(" · ")}" else ""
    }

    private fun inferQualityValue(videoStream: EmbyMediaStream?): Int {
        val height = videoStream?.height ?: return Qualities.Unknown.value
        return when {
            height >= 2160 -> Qualities.P2160.value
            height >= 1440 -> Qualities.P1440.value
            height >= 1080 -> Qualities.P1080.value
            height >= 720 -> Qualities.P720.value
            height >= 480 -> Qualities.P480.value
            height >= 360 -> Qualities.P360.value
            else -> Qualities.Unknown.value
        }
    }
    fun extractItemId(urlOrId: String): String? {
        val trimmed = urlOrId.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.startsWith("http", ignoreCase = true)) {
            return trimmed
        }
        itemIdQueryRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        return trimmed.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() }
    }
    private fun appendQueryParam(url: String, param: String): String {
        val sep = if ('?' in url) '&' else '?'
        return "$url$sep$param"
    }

    private fun escapeJson(value: String): String {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
    }
}
