package com.moviro.lib.playlistutils

import org.junit.Assert.*
import org.junit.Test

class HlsVariantTest {
    @Test fun preservesSignedUrlsRenditionGroupsAndDefaultAudio() {
        val playlist = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",URI="audio/en.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Indonesian",DEFAULT=YES,URI="audio/id.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="sub",NAME="Indonesian",URI="subs/id.vtt"
            #EXT-X-STREAM-INF:BANDWIDTH=100000,CODECS="mp4a.40.2"
            audio/only.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2",AUDIO="audio",SUBTITLES="sub"
            https://cdn.example/video.m3u8?token=a%2Fb
        """.trimIndent()
        val variant = parseHlsMasterPlaylist("https://host.example/hls/master.m3u8", playlist)!!.single()
        assertEquals("https://cdn.example/video.m3u8?token=a%2Fb", variant.url)
        assertEquals(listOf("Indonesian", "English"), variant.audioTracks.map { it.lang })
        assertEquals("https://host.example/hls/subs/id.vtt", variant.subtitleTracks.single().url)
    }
    @Test fun mediaPlaylistDoesNotInventVariants() {
        assertNull(parseHlsMasterPlaylist("https://host.example/a.m3u8", "#EXTM3U\n#EXTINF:4,\nsegment.ts"))
    }
}
