package com.moviro.lib.arabichosts

import org.junit.Assert.*
import org.junit.Test

class ArabicHostsTest {
    @Test fun explicitQualityWinsOverUrlNumbers() {
        assertEquals(720, ArabicExtractorUtils.parseQuality("HD", "https://cdn/1080/video"))
        assertEquals(1080, ArabicExtractorUtils.parseQuality("FHD"))
        assertEquals(1440, ArabicExtractorUtils.parseQuality("QHD"))
        assertEquals(2160, ArabicExtractorUtils.parseQuality("2160p"))
    }
    @Test fun signedMediaUrlAndProtocolRelativeArePreserved() {
        assertEquals("https://cdn/file.m3u8?sig=a%2Fb+z&x=%25", ArabicExtractorUtils.fixMediaUrl("//cdn/file.m3u8?sig=a%2Fb+z&x=%25", "https://page"))
        assertEquals("https://page/a.mp4", ArabicExtractorUtils.fixMediaUrl("/a.mp4", "https://page"))
        assertNull(ArabicExtractorUtils.fixMediaUrl("javascript:alert(1)", "https://page"))
    }
    @Test fun legacyPackerRetainsMissingDictionaryWords() {
        val packed = "eval(function(p,a,c,k,e,d){return p}('0 1 2',36,4,'file|video'.split('|')))"
        assertEquals("file video 2", LegacyPacker.unpack(packed))
    }
    @Test fun malformedPackerReturnsEmpty() {
        assertEquals("", LegacyPacker.unpack("plain page"))
    }
    @Test fun cbcCipherFixturePreservesUnicodeAndSignedQuery() {
        val ciphertext = "bfd25dc327b81819210490886e91f58ff46908df72615eda1eb747b53bbeeb7d861eb7fa38d258a308b6a5e02339692f"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val decoded = ArabicExtractorUtils.aesCbcDecrypt(ByteArray(16) { it.toByte() }, ByteArray(16) { (it+16).toByte() }, ciphertext)
        assertEquals("""{"file":"/فيلم.m3u8?token=a%2Fb+z"}""", decoded)
        assertNull(ArabicExtractorUtils.aesCbcDecrypt(ByteArray(16), ByteArray(16), byteArrayOf(1)))
    }
}
