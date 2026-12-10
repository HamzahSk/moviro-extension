package com.moviro.lib.core

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import org.junit.Assert.*
import org.junit.Test

class StreamExtractorTest {
    private class Fixture : StreamExtractor() {
        override val name = "Fixture"
        override val mainUrl = "https://fixture.example"
        override val requiresReferer = true
        override suspend fun extractStreams(url: String, referer: String?) = listOf(
            StreamResult(videoUrl = "../master.m3u8?token=a%2Fb", videoTitle = "Fixture 720p",
                headers = Headers.headersOf("Referer", "https://player.example/", "Origin", "https://player.example"),
                subtitleTracks = listOf(MediaTrack("../subs/id.vtt", "Indonesian")),
                audioTracks = listOf(MediaTrack("../audio.m3u8", "English"))),
            StreamResult(videoUrl = "../master.m3u8?token=a%2Fb", subtitleTracks = listOf(MediaTrack("../subs/id.vtt", "Indonesian"))),
            StreamResult(videoUrl = "https://cdn.example/video.mp4?signature=a%2Bb", videoTitle = "Fixture 1080p"),
        )
    }

    @Test fun emitsCloudStreamLinksWithSubtitlesAudioHeadersAndTypes() = runBlocking {
        val links = mutableListOf<ExtractorLink>()
        val subtitles = mutableListOf<SubtitleFile>()
        Fixture().getUrl("https://fixture.example/embed/abc", "https://provider.example/", subtitles::add, links::add)
        assertEquals(2, links.size)
        assertEquals(1, subtitles.size)
        assertEquals("https://fixture.example/master.m3u8?token=a%2Fb", links[0].url)
        assertEquals(ExtractorLinkType.M3U8, links[0].type)
        assertEquals(720, links[0].quality)
        assertEquals("https://player.example/", links[0].referer)
        assertEquals("https://player.example", links[0].headers["Origin"])
        assertEquals("https://fixture.example/audio.m3u8", links[0].audioTracks.single().url)
        assertEquals("https://fixture.example/subs/id.vtt", subtitles.single().url)
        assertEquals("https://cdn.example/video.mp4?signature=a%2Bb", links[1].url)
        assertEquals(ExtractorLinkType.VIDEO, links[1].type)
        assertEquals("https://provider.example/", links[1].referer)
    }

    private data class AliasedRequest(@JsonProperty("a") val action: String)

    @Test fun jacksonPreservesRequestFieldNames() {
        assertEquals("{\"a\":\"g\"}", jsonInstance.writeValueAsString(AliasedRequest("g")))
    }

    @Test fun resolvesProtocolRelativeAndSignedUrlsWithoutChangingTokens() {
        assertEquals("https://cdn.example/a%2Fb?x=a%2Bb", fixUrl("//cdn.example/a%2Fb?x=a%2Bb", "https://player.example/e/1"))
        assertEquals("https://cdn.example/a%2Fb?x=a%2Bb", fixUrl("https://cdn.example/a%2Fb?x=a%2Bb", "https://player.example/"))
    }
}
