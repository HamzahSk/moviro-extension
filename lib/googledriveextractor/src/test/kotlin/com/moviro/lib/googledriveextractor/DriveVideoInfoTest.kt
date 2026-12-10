package com.moviro.lib.googledriveextractor

import java.net.URLEncoder
import org.junit.Assert.*
import org.junit.Test

class DriveVideoInfoTest {
    @Test fun signatureCipherDecodesExactlyOnce() {
        val expected = "https://cdn.example/video.mp4?sig=a%2Fb+c%3D&token=x%25y"
        val cipher = "sp=sig&url=" + URLEncoder.encode(expected, "UTF-8")
        assertEquals(expected, DriveVideoInfo.urlFromCipher(cipher))
    }

    @Test fun videoInfoKeepsNestedPlayerResponseAndIgnoresMalformedFields() {
        val response = """{"streamingData":{"hlsManifestUrl":"https://cdn.example/master.m3u8?sig=a%2Fb"}}"""
        val form = "broken=%ZZ&player_response=" + URLEncoder.encode(response, "UTF-8") + "&empty="
        assertEquals(response, DriveVideoInfo.parseFormEncoded(form)["player_response"])
        assertEquals("", DriveVideoInfo.parseFormEncoded(form)["empty"])
        assertFalse(DriveVideoInfo.parseFormEncoded(form).containsKey("broken"))
    }

    @Test fun missingOrNonHttpCipherDoesNotBecomeStream() {
        assertNull(DriveVideoInfo.urlFromCipher("s=encrypted-signature"))
        assertNull(DriveVideoInfo.urlFromCipher("url=javascript%3Abad"))
        assertNull(DriveVideoInfo.urlFromCipher("url="))
    }
}
