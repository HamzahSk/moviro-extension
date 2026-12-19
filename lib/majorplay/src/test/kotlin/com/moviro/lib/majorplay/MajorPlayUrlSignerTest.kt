package com.moviro.lib.majorplay

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MajorPlayUrlSignerTest {
    @Test
    fun addsMasterQueryToCrossHostMediaWithoutChangingSignedValues() {
        val original = Request.Builder()
            .url("https://cdn.example/v/zone/video/720/index.m3u8?cache=1")
            .build()
        val signed = MajorPlayUrlSigner.addQuery(
            original,
            "t=c2_3%2Fv%2Fzone%2Fvideo%2F.1799999999-sig&pm=browser",
        )

        assertEquals("1", signed.url.queryParameter("cache"))
        assertEquals("c2_3/v/zone/video/.1799999999-sig", signed.url.queryParameter("t"))
        assertEquals("browser", signed.url.queryParameter("pm"))
        assertEquals("https://cdn.example/v/zone/video/720/index.m3u8", original.url.newBuilder().removeAllQueryParameters("cache").build().toString())
    }

    @Test
    fun existingSignedParametersAreNeverOverwritten() {
        val request = Request.Builder()
            .url("https://cdn.example/v/zone/video/segment.ts?t=already-signed&pm=custom")
            .build()
        val signed = MajorPlayUrlSigner.addQuery(request, "t=must-not-replace&pm=browser&extra=1")

        assertEquals("already-signed", signed.url.queryParameter("t"))
        assertEquals("custom", signed.url.queryParameter("pm"))
        assertEquals("1", signed.url.queryParameter("extra"))
    }

    @Test
    fun pathScopeAppliesAcrossHostsButNotOutsideTheVideoDirectory() {
        val prefix = "/v/zone/video/"
        assertTrue(MajorPlayUrlSigner.covers(prefix, "https://g3.example/v/zone/video/p/720/seg.ts".toHttpUrl()))
        assertFalse(MajorPlayUrlSigner.covers(prefix, "https://g3.example/v/zone/other/p/720/seg.ts".toHttpUrl()))
        assertFalse(MajorPlayUrlSigner.covers(prefix, "https://g3.example/v/zone/video/p/720/seg.ts?t=signed".toHttpUrl()))
    }

    @Test
    fun readsExpiryFromEncodedOrDecodedToken() {
        assertEquals(1_799_999_999L, MajorPlayUrlSigner.expiryEpochSeconds("t=c2_3%2Fv%2Fzone%2Fvideo%2F.1799999999-sig&pm=browser"))
        assertEquals(Long.MAX_VALUE, MajorPlayUrlSigner.expiryEpochSeconds("pm=browser"))
    }
}
