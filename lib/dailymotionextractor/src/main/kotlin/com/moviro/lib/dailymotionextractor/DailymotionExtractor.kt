package com.moviro.lib.dailymotionextractor

import com.moviro.lib.hlsdash.HlsDashServer
import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.parseAs
import com.moviro.lib.core.toJsonRequestBody
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class DailymotionExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Dailymotion"
    override val mainUrl = "https://www.dailymotion.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        DailymotionExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    companion object {
        private const val DAILYMOTION_URL = "https://www.dailymotion.com"
        private const val GRAPHQL_URL = "https://graphql.api.dailymotion.com"
    }

    private fun headersBuilder(block: Headers.Builder.() -> Unit = {}) = headers.newBuilder()
        .add("Accept", "*/*")
        .set("Referer", "$DAILYMOTION_URL/")
        .set("Origin", DAILYMOTION_URL)
        .apply { block() }
        .build()

    private val playlistUtils by lazy { PlaylistUtils(client, headers) }

    fun resolveStreams(url: String, prefix: String = "Dailymotion - ", baseUrl: String = "", password: String? = null): List<StreamResult> {
        val id = Regex("(?:video=|dai\\.ly/|/video/)([A-Za-z0-9]+)").find(url)?.groupValues?.get(1)
            ?: url.substringBefore('?').substringAfterLast('/').takeIf { it.isNotBlank() }
        if (id != null) {
            val metadata = runCatching {
                client.newCall(getRequest("$DAILYMOTION_URL/player/metadata/video/$id", headersBuilder {
                    set("Referer", "https://geo.dailymotion.com/")
                })).execute().parseAs<DailyQuality>()
            }.getOrNull()
            if (metadata?.qualities != null && metadata.error == null) {
                val streams = videosFromDailyResponse(metadata, prefix)
                if (streams.isNotEmpty()) return streams
            }
        }
        val htmlString = client.newCall(getRequest(url, headers)).execute().body.string()

        val internalData = htmlString.substringAfter("\"dmInternalData\":").substringBefore("</script>")
        val ts = internalData.substringAfter("\"ts\":").substringBefore(",")
        val v1st = internalData.substringAfter("\"v1st\":\"").substringBefore("\",")

        val videoQuery = url.toHttpUrl().run {
            queryParameter("video") ?: pathSegments.last()
        }

        val jsonUrl = "$DAILYMOTION_URL/player/metadata/video/$videoQuery?locale=en-US&dmV1st=$v1st&dmTs=$ts&is_native_app=0"
        val parsed = client.newCall(getRequest(jsonUrl)).execute().parseAs<DailyQuality>()

        return when {
            parsed.qualities != null && parsed.error == null -> videosFromDailyResponse(parsed, prefix)
            parsed.error?.type == "password_protected" && parsed.id != null -> {
                videosFromProtectedUrl(url, prefix, parsed.id, htmlString, ts, v1st, baseUrl, password)
            }
            else -> emptyList()
        }
    }

    private fun videosFromProtectedUrl(
        url: String,
        prefix: String,
        videoId: String,
        htmlString: String,
        ts: String,
        v1st: String,
        baseUrl: String,
        password: String?,
    ): List<StreamResult> {
        val postUrl = "$GRAPHQL_URL/oauth/token"
        val clientId = htmlString.substringAfter("client_id\":\"").substringBefore('"')
        val clientSecret = htmlString.substringAfter("client_secret\":\"").substringBefore('"')
        val scope = htmlString.substringAfter("client_scope\":\"").substringBefore('"')

        val tokenBody = FormBody.Builder()
            .add("client_id", clientId)
            .add("client_secret", clientSecret)
            .add("traffic_segment", ts)
            .add("visitor_id", v1st)
            .add("grant_type", "client_credentials")
            .add("scope", scope)
            .build()

        val tokenResponse = client.newCall(postRequest(postUrl, headersBuilder(), tokenBody)).execute()
        val tokenParsed = tokenResponse.parseAs<TokenResponse>()

        val idUrl = "$GRAPHQL_URL/"
        val idHeaders = headersBuilder {
            set("Accept", "application/json, text/plain, */*")
            add("Authorization", "${tokenParsed.tokenType} ${tokenParsed.accessToken}")
        }

        val idData = """
            {
               "query":"query playerPasswordQuery(${'$'}videoId:String!,${'$'}password:String!){video(xid:${'$'}videoId,password:${'$'}password){id xid}}",
               "variables":{
                  "videoId":"$videoId",
                  "password":"$password"
               }
            }
        """.trimIndent().toJsonRequestBody()

        val idResponse = client.newCall(postRequest(idUrl, idHeaders, idData)).execute()
        val idParsed = idResponse.parseAs<ProtectedResponse>().data.video

        val dmvk = htmlString.substringAfter("\"dmvk\":\"").substringBefore('"')
        val getVideoIdUrl = "$DAILYMOTION_URL/player/metadata/video/${idParsed.xid}?embedder=${"$baseUrl/"}&locale=en-US&dmV1st=$v1st&dmTs=$ts&is_native_app=0"
        val getVideoIdHeaders = headersBuilder {
            add("Cookie", "dmvk=$dmvk; ts=$ts; v1st=$v1st; usprivacy=1---; client_token=${tokenParsed.accessToken}")
            set("Referer", url)
        }

        val parsed = client.newCall(getRequest(getVideoIdUrl, getVideoIdHeaders)).execute()
            .parseAs<DailyQuality>()

        return videosFromDailyResponse(parsed, prefix, getVideoIdHeaders)
    }

    private fun videosFromDailyResponse(parsed: DailyQuality, prefix: String, playlistHeaders: Headers? = null): List<StreamResult> {
        val masterUrl = parsed.qualities?.auto?.firstOrNull()?.url
            ?: return emptyList()

        val subtitleList = parsed.subtitles?.data?.mapNotNull {
            it.urls.firstOrNull()?.let { url -> MediaTrack(url, it.label) }
        } ?: emptyList()

        val masterHeaders = playlistHeaders ?: headersBuilder()

        val videos = runCatching { playlistUtils.extractFromHls(
            masterUrl,
            masterHeadersGen = { _, _ -> masterHeaders },
            videoHeadersGen = { _, _, _ -> masterHeaders },
            subtitleList = subtitleList,
            videoNameGen = { "$prefix$it" },
        ) }.getOrElse { listOf(StreamResult(videoUrl = masterUrl, videoTitle = "${prefix}Auto", headers = masterHeaders, subtitleTracks = subtitleList)) }

        // Newer uploads are fMP4 HLS with audio in separate `#EXT-X-MEDIA:TYPE=AUDIO` renditions.
        // Serve each video/audio pair as DASH, keeping the default audio first and all renditions selectable.
        if (parsed.isFmp4) {
            return videos.flatMap { video ->
                // Without a separate audio rendition, keep HLS so any embedded audio is preserved.
                if (video.audioTracks.isEmpty()) return@flatMap listOf(video)

                val audios = video.audioTracks
                audios.map { audio ->
                    val dashUrl = HlsDashServer.register(client, masterHeaders, video.videoUrl, audio.url)
                    StreamResult(
                        videoUrl = dashUrl,
                        videoTitle = video.videoTitle + if (audios.size > 1) " - ${audio.lang}" else "",
                        headers = masterHeaders,
                        subtitleTracks = video.subtitleTracks,
                    )
                }
            }
        }

        // Otherwise offer the master playlist first so the player resolves any audio group itself
        // instead of relying on external audio tracks.
        val firstVideo = videos.firstOrNull() ?: return videos
        if (firstVideo.audioTracks.isEmpty()) return videos

        val autoVideo = StreamResult(
            videoTitle = "${prefix}Auto",
            videoUrl = masterUrl,
            headers = masterHeaders,
            subtitleTracks = firstVideo.subtitleTracks,
        )
        return listOf(autoVideo) + videos
    }
}
