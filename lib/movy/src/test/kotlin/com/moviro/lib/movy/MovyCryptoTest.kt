package com.moviro.lib.movy

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class MovyCryptoTest {
    @Test fun currentDecoderMatchesSourceWireFormatAndRejectsWrongSeed() {
        val seed = "migration-fixture-seed"
        val id = "550"
        val payload = """{"sources":[{"url":"https://cdn.example/movie.m3u8","quality":"1080p"}],"subtitles":[]}"""
        val oldKey = LegacyMovyCrypto::class.java.getDeclaredMethod("keystream", String::class.java, String::class.java, Int::class.javaPrimitiveType)
        oldKey.isAccessible = true
        val bytes = ("mvm1" + payload).toByteArray()
        val mask = oldKey.invoke(LegacyMovyCrypto, seed, id, bytes.size) as ByteArray
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(bytes.size) { (bytes[it].toInt() xor mask[it].toInt()).toByte() })
        assertEquals(payload, LegacyMovyCrypto.decrypt(encoded, seed, id))
        assertEquals(payload, MovyCipher.decrypt(encoded, seed, id))
        assertNull(LegacyMovyCrypto.decrypt(encoded, "wrong-seed", id))
        try {
            MovyCipher.decrypt(encoded, "wrong-seed", id)
            fail("Expected mvm1 marker validation failure")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("magic mismatch"))
        }
    }
}
