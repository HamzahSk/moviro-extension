package com.moviro.lib.spacetoongo

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class SpaceToonEnvelopeTest {
    @Test fun decryptsBackendEnvelopeWithoutChangingSignedUrlOrArabicMetadata() {
        val plaintext = """{"link":"https://cdn.example/master.m3u8?token=a%2Fb&expires=42","title":"حلقة"}"""
        val iv = ByteArray(16) { it.toByte() }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec("7annaba3l_loves_crypto_safe_key!".toByteArray(), "AES"), IvParameterSpec(iv))
        fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        val fixture = """{"encryptedData":"${cipher.doFinal(plaintext.toByteArray()).hex()}","iv":"${iv.hex()}"}"""
        assertEquals(plaintext, SpaceToonEnvelope.decode(fixture))
    }

    @Test fun preservesLegacyPlainArraysAndObjects() {
        assertEquals("[{\"id\":1}]", SpaceToonEnvelope.decode("  [{\"id\":1}]  "))
        assertEquals("{\"link\":\"/video.m3u8\"}", SpaceToonEnvelope.decode("{\"link\":\"/video.m3u8\"}"))
    }

    @Test fun malformedCipherAndNonJsonDoNotProducePlaybackPayloads() {
        assertNull(SpaceToonEnvelope.decode("""{"encryptedData":"zz","iv":"0011"}"""))
        assertNull(SpaceToonEnvelope.decode("""{"encryptedData":"abc","iv":"00"}"""))
        assertNull(SpaceToonEnvelope.decode("<html>challenge</html>"))
        assertNull(SpaceToonEnvelope.decode(""))
    }
}
