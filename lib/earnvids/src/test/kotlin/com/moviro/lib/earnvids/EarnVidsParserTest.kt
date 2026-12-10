package com.moviro.lib.earnvids

import com.moviro.lib.unpacker.autoUnpacker
import org.junit.Assert.*
import org.junit.Test

class EarnVidsParserTest {
    @Test fun rankedLinksPreferHls4AndResolveRelativeSignedPaths() {
        val script = """var links = {'hls':'https://cdn.example/low.m3u8','hls4':'../high.m3u8?token=a%2Fb&expires=3'};"""
        assertEquals("https://host.example/high.m3u8?token=a%2Fb&expires=3", EarnVidsParser.findStream(script, "https://host.example/embed/id"))
    }

    @Test fun escapedSourcesAndProtocolRelativeMp4RemainPlayable() {
        assertEquals("https://cdn.example/main.m3u8?sig=x%2Fy", EarnVidsParser.findStream("""{file:"https:\/\/cdn.example\/main.m3u8?sig=x%2Fy"}""", "https://host.example/e/1"))
        assertEquals("https://cdn.example/video.mp4", EarnVidsParser.findStream("""{'file':'//cdn.example/video.mp4'}""", "https://host.example/e/1"))
        assertNull(EarnVidsParser.findStream("<img src='https://cdn.example/poster.jpg'>", "https://host.example/e/1"))
        assertNull(EarnVidsParser.findStream("var links={'hls4':'javascript:bad'};", "https://host.example/e/1"))
    }

    @Test fun existingUnpackerHandlesLegacyPackedPlayer() {
        val packed = """eval(function(p,a,c,k,e,d){return p;}('0:1',2,2,'file|"https://cdn.example/master.m3u8?token=keep"'.split('|'),0,{}))"""
        val unpacked = autoUnpacker(packed)
        assertNotNull(unpacked)
        assertEquals("https://cdn.example/master.m3u8?token=keep", EarnVidsParser.findStream(unpacked!!, "https://host.example/e/1"))
    }
}
