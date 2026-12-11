package com.moviro.lib.roarzone

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.nicehttp.Requests
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class RoarZonePlaybackTest {
    @Test(timeout = 15000) fun sessionRefreshAndPlaybackFallbackKeepSignedMediaAndSubtitles() = runBlocking {
        val auths = AtomicInteger()
        var itemFallback = false
        val http = Requests(OkHttpClient.Builder().addInterceptor { chain ->
            try {
            val req = chain.request()
            var code = 200
            val json = when {
                req.url.encodedPath == "/Users/AuthenticateByName" -> {
                    val n = auths.incrementAndGet()
                    val buffer = okio.Buffer(); req.body!!.writeTo(buffer)
                    assertEquals("""{"Username":"RoarZone_Guest","Pw":""}""", buffer.readUtf8())
                    assertTrue(req.header("X-Emby-Authorization").orEmpty().contains("DeviceId="))
                    """{"User":{"Id":"guest"},"AccessToken":"fixture$n"}"""
                }
                req.header("X-Emby-Token") == "fixture1" -> { code = 401; "{}" }
                req.url.encodedPath.endsWith("PlaybackInfo") -> {
                    assertEquals("POST", req.method)
                    assertEquals("guest", req.url.queryParameter("UserId"))
                    val buffer = okio.Buffer(); req.body!!.writeTo(buffer)
                    assertTrue(buffer.readUtf8().contains("DirectPlayProfiles"))
                    """{"MediaSources":[]}"""
                }
                else -> {
                    itemFallback = true
                    assertEquals("fixture2", req.header("X-Emby-Token"))
                    """{"Id":"item1","MediaSources":[{"Id":"ms1","Container":"mkv","DirectStreamUrl":"/video.mkv?sig=a%2Fb","TranscodingUrl":"/hls/master.m3u8?sig=x%2By","MediaStreams":[{"Type":"Video","Height":1080},{"Type":"Subtitle","Index":2,"Codec":"vtt","Language":"bn","DisplayLanguage":"Bengali","IsTextSubtitleStream":true}]}]}"""
                }
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("fixture").body(json.toResponseBody()).build()
            } catch (e: AssertionError) { throw java.io.IOException(e) }
        }.build())
        val resolver = RoarZonePlayback({ "https://emby.example" }, { "RoarZone" }, http)
        val links = mutableListOf<ExtractorLink>()
        val subtitles = mutableListOf<SubtitleFile>()
        assertTrue(resolver.resolve("https://emby.example/web/index.html#!/item?id=item1", false, subtitles::add, links::add))
        assertEquals(2, auths.get())
        assertTrue(itemFallback)
        assertEquals(listOf(ExtractorLinkType.VIDEO, ExtractorLinkType.M3U8), links.map { it.type })
        assertEquals("https://emby.example/video.mkv?sig=a%2Fb&api_key=fixture2", links[0].url)
        assertEquals("https://emby.example/hls/master.m3u8?sig=x%2By&api_key=fixture2", links[1].url)
        assertTrue(links.all { it.quality == 1080 })
        assertEquals("https://emby.example/Videos/item1/ms1/Subtitles/2/Stream.vtt?api_key=fixture2", subtitles.single().url)
        // Catalog requests use the same instance and refreshed session, without another login.
        resolver.embyRequest({ "/Users/$it/Items/item1" })
        assertEquals(2, auths.get())
    }
}
