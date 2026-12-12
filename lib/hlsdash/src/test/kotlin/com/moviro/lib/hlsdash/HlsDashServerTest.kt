package com.moviro.lib.hlsdash

import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import javax.xml.parsers.DocumentBuilderFactory

class HlsDashServerTest {
    private val downstream = OkHttpClient()
    private val requests = CopyOnWriteArrayList<Request>()
    private val masterUrl = "https://cdn.example/master.m3u8?token=master%2Ftoken&fixture=${UUID.randomUUID()}"
    private val headers = Headers.headersOf(
        "Referer", "https://www.dailymotion.com/",
        "Origin", "https://www.dailymotion.com",
        "Cookie", "fixture=session",
    )

    @After
    fun tearDown() {
        HlsDashServer.stop()
        downstream.connectionPool.evictAll()
        downstream.dispatcher.executorService.shutdown()
    }

    private fun upstream(audioCodec: String = "mp4a.40.2", withAudio: Boolean = true): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            assertEquals("https://www.dailymotion.com/", request.header("Referer"))
            assertEquals("https://www.dailymotion.com", request.header("Origin"))
            assertEquals("fixture=session", request.header("Cookie"))
            val body = when (request.url.encodedPath) {
                "/master.m3u8" -> """
                    #EXTM3U
                    #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",DEFAULT=YES,URI="audio.m3u8?token=audio%2Btoken"
                    #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,CODECS="avc1.64001f${if (withAudio) ",$audioCodec" else ""}",AUDIO="audio"
                    video.m3u8?token=video%2Ftoken
                """.trimIndent()
                "/video.m3u8", "/audio.m3u8" -> """
                    #EXTM3U
                    #EXT-X-MAP:URI="${request.url.encodedPath.removePrefix("/").substringBefore('.')}.mp4?signature=a%2Fb",BYTERANGE="4@0"
                    #EXTINF:4.0,
                    #EXT-X-BYTERANGE:4@4
                    ${request.url.encodedPath.removePrefix("/").substringBefore('.')}.mp4?signature=a%2Fb
                    #EXTINF:4.0,
                    #EXT-X-BYTERANGE:4
                    ${request.url.encodedPath.removePrefix("/").substringBefore('.')}.mp4?signature=a%2Fb
                    #EXT-X-ENDLIST
                """.trimIndent()
                "/audio.mp4", "/video.mp4" -> "initseg1seg2"
                else -> error("Unexpected fixture URL: ${request.url}")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("Fixture").body(body.toResponseBody()).build()
        }.build()

    private fun manifest(client: OkHttpClient, withAudio: Boolean = true): Pair<String, List<Element>> {
        val url = HlsDashServer.register(
            client, headers,
            "https://cdn.example/video.m3u8?token=video%2Ftoken",
            if (withAudio) "https://cdn.example/audio.m3u8?token=audio%2Btoken" else null,
            masterUrl,
        )
        val document = downstream.newCall(Request.Builder().url(url).build()).execute().use { response ->
            assertEquals(200, response.code)
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(response.body.byteStream())
        }
        val representations = document.getElementsByTagName("Representation")
        return url to (0 until representations.length).map { representations.item(it) as Element }
    }

    @Test
    fun declaresAudioCodecForCloudStreamAndPreservesSignedRequestsAndRanges() {
        val (url, representations) = manifest(upstream())
        val video = representations.single { it.getAttribute("id") == "video" }
        val audio = representations.single { it.getAttribute("id") == "audio" }
        assertEquals("avc1.64001f", video.getAttribute("codecs"))
        assertEquals("1280", video.getAttribute("width"))
        assertEquals("720", video.getAttribute("height"))
        assertEquals("mp4a.40.2", audio.getAttribute("codecs"))
        val adaptation = audio.parentNode as Element
        assertEquals("audio", adaptation.getAttribute("contentType"))
        assertEquals("audio/mp4", adaptation.getAttribute("mimeType"))
        assertTrue(requests.any { it.url.toString() == masterUrl })
        assertTrue(requests.any { it.url.toString() == "https://cdn.example/audio.m3u8?token=audio%2Btoken" })

        val initialization = audio.getElementsByTagName("Initialization").item(0) as Element
        downstream.newCall(Request.Builder().url(initialization.getAttribute("sourceURL")).build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("init", it.body.string())
        }
        downstream.newCall(Request.Builder().url(url.removeSuffix(".mpd") + "/audio/0")
            .header("Range", "bytes=1-2").build()).execute().use {
            assertEquals(206, it.code)
            assertEquals("bytes 1-2/4", it.header("Content-Range"))
            assertEquals("eg", it.body.string())
        }
        assertTrue(requests.any {
            it.url.toString() == "https://cdn.example/audio.mp4?signature=a%2Fb" && it.header("Range") == "bytes=4-7"
        })
    }

    @Test
    fun keepsHeAacCodecInsteadOfAssumingAacLc() {
        val (_, representations) = manifest(upstream(audioCodec = "mp4a.40.5"))
        assertEquals("mp4a.40.5", representations.single { it.getAttribute("id") == "audio" }.getAttribute("codecs"))
    }

    @Test
    fun doesNotInventAnAudioAdaptationSetForVideoWithoutSeparateAudio() {
        val (_, representations) = manifest(upstream(withAudio = false), withAudio = false)
        assertEquals(1, representations.size)
        assertEquals("video", representations.single().getAttribute("id"))
    }
}
