package com.moviro.lib.castextractor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CastPageScanTest {
    @Test fun extractsJwSetupSourcesMasterFirst() {
        val html = """
            <script>
              jwplayer.setup({ file: "https://cdn.example/hls/720.m3u8?sig=abc",
                               sources: [{file:'https://cdn.example/hls/master.m3u8?sig=abc'}] });
            </script>
        """.trimIndent()
        val urls = CastPageScan.extractStreamUrls(html, "https://embed.example/watch/xyz")
        assertEquals("https://cdn.example/hls/master.m3u8?sig=abc", urls.first())
        assertTrue(urls.contains("https://cdn.example/hls/720.m3u8?sig=abc"))
    }

    @Test fun unescapesJsonSlashesAndResolvesRelativeUrls() {
        val html = """{"file":"https:\/\/cdn.example\/hls\/master.m3u8","poster":"https:\/\/img.example\/p.jpg"}"""
        assertEquals(
            listOf("https://cdn.example/hls/master.m3u8"),
            CastPageScan.extractStreamUrls(html, "https://embed.example/watch/xyz"),
        )
        assertEquals(
            listOf("https://embed.example/hls/master.m3u8"),
            CastPageScan.extractStreamUrls("""var src = "/hls/master.m3u8";""", "https://embed.example/watch/xyz"),
        )
    }

    @Test fun ignoresNonStreamAndChallengePages() {
        assertTrue(CastPageScan.extractStreamUrls("<html><body>Just a moment...</body></html>", "https://embed.example/").isEmpty())
        assertTrue(CastPageScan.extractStreamUrls("", "https://embed.example/").isEmpty())
        // Dedupe: same URL referenced twice (assignment + bare) appears once.
        val dup = """file: "https://cdn.example/a/master.m3u8" https://cdn.example/a/master.m3u8"""
        assertEquals(1, CastPageScan.extractStreamUrls(dup, "https://embed.example/").size)
    }

    @Test fun extractsScriptSrcsAndApiPaths() {
        val html = """
            <script src="/js/init.min.js?t=29"></script>
            <script src="https://cdn.example/js/player.js"></script>
            <script>this.post('api2.php', {}); var x = "api.php";</script>
        """.trimIndent()
        assertEquals(
            listOf("/js/init.min.js?t=29", "https://cdn.example/js/player.js"),
            CastPageScan.extractScriptSrcs(html),
        )
        val paths = CastPageScan.extractApiPaths(html)
        assertEquals("api2.php", paths.first())
        assertTrue(paths.contains("api.php"))
    }

    @Test fun byseCodeOnlyFromSlashEEmbeds() {
        assertEquals("qzmkqdn8vsfz", CastPageScan.byseCodeFromEmbed("https://mfw09.org/e/qzmkqdn8vsfz"))
        assertEquals("abc-123_X", CastPageScan.byseCodeFromEmbed("https://embed.example/e/abc-123_X/"))
        assertEquals(null, CastPageScan.byseCodeFromEmbed("https://embed.example/watch/xyz9"))
        assertEquals(null, CastPageScan.byseCodeFromEmbed("https://embed.example/e/"))
        assertEquals(null, CastPageScan.byseCodeFromEmbed("https://embed.example/e/a/b"))
        assertEquals(null, CastPageScan.byseCodeFromEmbed("not a url"))
    }

    @Test fun videoIdComesFromQueryElseLastSegment() {
        assertEquals("a1b2c3", CastPageScan.videoIdFromEmbed("https://embed.example/v?id=a1b2c3&x=1"))
        assertEquals("xyz9", CastPageScan.videoIdFromEmbed("https://embed.example/watch/xyz9"))
        assertEquals(null, CastPageScan.videoIdFromEmbed("https://embed.example/"))
    }
}
