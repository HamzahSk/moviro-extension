package com.moviro.lib.megaplay

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class MegaPlayTest {
    @Test fun variantsResolveParentAndRootPathsWithoutTreatingIFramesAsVideo() {
        val playlist = """
            #EXTM3U
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=3000,URI="iframe.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720
            ../720/main.m3u8?sig=abc%2Fdef
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1920x1080
            /video/1080.m3u8?token=keep
        """.trimIndent()
        val entries = MegaPlayHelper.parseVariants("https://cdn.example/series/master/index.m3u8?old=1", playlist)
        assertEquals(listOf(720, 1080), entries.map { it.quality })
        assertEquals("https://cdn.example/series/720/main.m3u8?sig=abc%2Fdef", entries[0].url)
        assertEquals("https://cdn.example/video/1080.m3u8?token=keep", entries[1].url)
    }

    @Test fun signingPreservesQueryAndProducesVerifiableHostToken() {
        val original = "https://cdn.example/0123456789abcdef0123456789abcdef/fedcba9876543210fedcba9876543210/master.m3u8?t=dub"
        val signed = MegaPlayHelper.signUrl(original)
        assertTrue(signed.startsWith("$original&token="))
        val (payload, signature) = signed.substringAfter("&token=").split('.')
        val decoded = String(Base64.getUrlDecoder().decode(payload))
        assertTrue(decoded.endsWith("|0123456789abcdef0123456789abcdef/fedcba9876543210fedcba9876543210"))
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec("MpCdnT0k3n!9f2K#xQ7vL5mR8wN1pY4s".toByteArray(), "HmacSHA256"))
        assertArrayEquals(mac.doFinal(decoded.toByteArray()), Base64.getUrlDecoder().decode(signature))
        assertEquals("https://cdn.example/plain.m3u8", MegaPlayHelper.signUrl("https://cdn.example/plain.m3u8"))
    }

    @Test fun cipherReadsUrlSafeUnpaddedTokenAndRejectsWrongKey() {
        val keySeed = "fixture-key-1234"
        val ivSeed = "fixture-iv-12345"
        val key = keySeed.toByteArray().copyOf(32)
        val iv = ivSeed.toByteArray().copyOf(16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val plain = """{"file":"https://cdn.example/master.m3u8"}"""
        val encrypted = Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.doFinal(plain.toByteArray()))
        assertEquals(plain, MegaPlayCipher.decryptToken(encrypted, keySeed, ivSeed))
        assertNull(MegaPlayCipher.decryptToken(encrypted, "invalid-key", ivSeed))
        assertNull(MegaPlayCipher.decryptToken("not valid base64!", keySeed, ivSeed))
    }
}
