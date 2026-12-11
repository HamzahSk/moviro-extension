package com.moviro.lib.bdix

import org.junit.Assert.*
import org.junit.Test
import okio.ByteString.Companion.encodeUtf8

class CloudTVPageTest {
    @Test fun decodesRelativeEmbedWithoutChangingSignedQuery() {
        val encoded = "//live.example/channel/embed.html?sig=a%2Fb+x".encodeUtf8().base64()
        assertEquals("https://live.example/channel/index.fmp4.m3u8?sig=a%2Fb+x", CloudTVPage.streamUrl("""const encodedUrl = "$encoded";""", "https://player.example/play.php?id=1"))
    }
    @Test fun malformedPlayerDoesNotCreateAStream() {
        assertNull(CloudTVPage.streamUrl("const encodedUrl = \"!!!\"", "https://player.example/"))
        assertNull(CloudTVPage.streamUrl("<html></html>", "https://player.example/"))
    }
}
