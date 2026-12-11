package com.moviro.lib.xvideosextractor

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XvideosCookieJarTest {
    private val now = 1_700_000_000_000L
    private val site = "https://www.xvideos.com/"

    @Test
    fun keepsTheWholeExpiresAttributeAndScopesTheCookie() {
        val jar = XvideosCookieJar()
        jar.absorb(
            "session_token=abc123; expires=Fri, 12 Mar 2027 13:32:35 GMT; Max-Age=7884000; " +
                "path=/; domain=.xvideos.com; secure; HttpOnly; SameSite=None",
            site,
            now,
        )
        assertTrue(jar.has("session_token", now))
        assertEquals("session_token=abc123", jar.headerFor("https://www.xvideos.com/gay", now))
        assertEquals("session_token=abc123", jar.headerFor("https://xvideos.com/video.1/x", now))
        // Cookies never go to the media CDN or an unrelated host.
        assertEquals("", jar.headerFor("https://hls-cdn77.xvideos-cdn.com/a/hls.m3u8", now))
        assertEquals("", jar.headerFor("https://example.com/", now))
        // A secure cookie is not sent over plain HTTP.
        assertEquals("", jar.headerFor("http://www.xvideos.com/gay", now))
    }

    @Test
    fun deletesOnExpiryAndEmptyValue() {
        val jar = XvideosCookieJar()
        jar.absorb("session_token=abc; path=/; domain=.xvideos.com", site, now)
        jar.absorb("session_token=abc; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/; domain=.xvideos.com", site, now)
        assertFalse(jar.has("session_token", now))

        jar.absorb("xv=1; path=/; domain=.xvideos.com; Max-Age=60", site, now)
        assertTrue(jar.has("xv", now))
        assertEquals("", jar.headerFor(site, now + 61_000))
    }

    @Test
    fun absorbsSeveralSetCookieLinesWithoutCommaSplitting() {
        val jar = XvideosCookieJar()
        jar.absorbAll(
            listOf(
                "session_token=one; expires=Fri, 12 Mar 2027 13:32:35 GMT; path=/; domain=.xvideos.com",
                "xv=two; expires=Sat, 13 Mar 2027 10:00:00 GMT; path=/; domain=.xvideos.com",
            ),
            site,
            now,
        )
        assertEquals("session_token=one; xv=two", jar.headerFor(site, now))
    }

    @Test
    fun serializationRoundTripsScopesAndExpiry() {
        val jar = XvideosCookieJar()
        jar.absorb(
            "session_token=a=b%3D%3D; expires=Fri, 12 Mar 2027 13:32:35 GMT; path=/; domain=.xvideos.com; secure",
            site,
            now,
        )
        val restored = XvideosCookieJar.parse(jar.serialize())
        assertEquals("session_token=a=b%3D%3D", restored.headerFor(site, now))
        assertTrue(restored.has("session_token"))
        assertEquals(jar.snapshot(now).single().expiresAt, restored.snapshot(now).single().expiresAt)
    }

    @Test
    fun lesbianPreferenceNeverPostsTheOrientationEndpoint() = runBlocking {
        // No server is reachable here: the call must complete without any request.
        val session = XvideosSession(OkHttpClient(), XvideosMode.LESBIAN)
        session.ensureMode(XvideosMode.LESBIAN)
        assertEquals(XvideosMode.LESBIAN, session.mode)
        assertFalse(XvideosMode.LESBIAN.switchesOrientation)
        assertTrue(XvideosMode.GAY.switchesOrientation)
        assertTrue(XvideosMode.TRANS.switchesOrientation)
        assertTrue(XvideosMode.STRAIGHT.switchesOrientation)
    }

    @Test
    fun modeAliasesResolveToTheSiteModes() {
        assertEquals(XvideosMode.STRAIGHT, XvideosMode.fromId("hetero"))
        assertEquals(XvideosMode.LESBIAN, XvideosMode.fromId(" Lez "))
        assertEquals(XvideosMode.TRANS, XvideosMode.fromId("shemale"))
        assertEquals(XvideosMode.GAY, XvideosMode.fromId("gay"))
        assertEquals(XvideosMode.STRAIGHT, XvideosMode.fromId("unknown"))
        assertEquals(XvideosMode.STRAIGHT, XvideosMode.fromId(null))
    }
}
