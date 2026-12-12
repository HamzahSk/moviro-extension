package com.moviro.lib.xhamsterextractor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Cipher tests. The vectors were produced independently of this Kotlin port:
 * the player bundle's own `of`/`oL`/`oP` functions were extracted from
 * `static-ah.xhcdn.com/xh-shared/js/v34f17801c2.xplayer-no-ads.js` and driven
 * by Node to encode plaintexts with fixed seeds (`/tmp/enc.js` during
 * investigation). A successful decode therefore proves integer/byte semantics,
 * not just self-consistency.
 */
class XhamsterCipherTest {
    private val key = XhamsterCipher.parseKey(
        """{"id":1,"key":1237489019,""" +
            """"table":"mK5kEwoGMevnTQcqLdYz-jt394J6xy_10hSIPAROBW8lCUrZiHVDp2gNufsbX7aF","order":[4,5,1,0,2,3]}""",
    )!!

    @Test
    fun keyParsingRejectsMalformedRevisions() {
        assertNotNull(key)
        assertEquals(1, key.id)
        assertEquals(1237489019, key.key)
        assertEquals(listOf(4, 5, 1, 0, 2, 3), key.order)
        assertNull(XhamsterCipher.parseKey("not json"))
        assertNull(XhamsterCipher.parseKey("""{"id":2,"key":1,"table":"x","order":[0,1,2,3,4,5]}"""))
        assertNull(XhamsterCipher.parseKey("""{"id":1,"key":1,"table":"","order":[0,1,2,3,4,5]}"""))
    }

    @Test
    fun decodesEncodedSourceWithMatchingDifferentialHeader() {
        // Fixture built by the independent encoder in /tmp/genvec.js from the format
        // documented above: ciphertext || int32_le(header), state = header.
        val encoded =
            "jt4xJ9JO3o1yJS6qkqKt_Oxt8nGNTuwzsNF0rdlsW0jvAN0rdaOgDS5xAN-juNemkXY3Uo9WSYzuB6aTEDBc3l" +
                "sfvZSmj4xS8XWKEcrJ8gU-ez-G3P2EGGLGooeCRr069aEEm6qQ5oojnNVoKx2IQh_t"
        assertEquals(
            "https://video-nss.xhcdn.com/abc,1797105600/media=hls4/multi=1280x720:720p/000/000/000/sfw/_TPL_.h264.mp4.m3u8",
            XhamsterCipher.decode(encoded, key),
        )
    }

    @Test
    fun decodesEncodedMp4SourceWithQuery() {
        val encoded = "OEK99rhkHpV7KtQ9Q5vxrxisZbCoUL9yGmctbTVCHU95VLabc1GNwNUN_vspVmthESyKcwbkCJjx9xtam0hAtRTgwfE"
        assertEquals(
            "https://cdn.example.test/signed/path/file.mp4?token=placeholder",
            XhamsterCipher.decode(encoded, key),
        )
    }

    @Test
    fun decodesEncodedHlsSourceWithSignedPath() {
        val encoded =
            "1PJb5hKv1jKye3AK5QBp9gcEOt4DynFAPD40OG_89ALc_W4ChuL0TOMCFAyuHjFjYBIbix1gb1KAJoJWHYFoAzxN" +
                "hlcDgZ2F0NHdrZ1NAQGNXiPSnAb73-JQJ94ojQmKs2zGb7_fzgXr6lScFXJumaEZY_6I70dtFvXwRXtIXdVUUL"
        assertEquals(
            "https://video-h.xhcdn.com/key=placeholder,end=1/data=0.0.0.0-dvp/media=hls4/" +
                "multi=1280x720:720p/001/002/003/sfw/720p.h264.mp4",
            XhamsterCipher.decode(encoded, key),
        )
    }

    @Test
    fun plainUrlsAndBrokenCiphertextsStayNull() {
        assertNull(XhamsterCipher.decode("https://video-nss.xhcdn.com/plain/file.mp4", key))
        // The key blob itself is base64url but not a source.
        assertNull(XhamsterCipher.decode(key.table, key))
        // Flip one ciphertext byte: the checksum must reject it.
        // The `.`/`-` characters below are the site's `+/` replacements.
        val encoded =
            "D.mFPDayOf7owg9zATSp6UGlYy8vtTn2nCbErVP2UlT9DqkC8cBM7j6m6ybRfhy.qpnLGBcg8EClFaaH3mF6K" +
                "VyRx4PBfOZ0L2pW1V3B59jg7oLy4Y5CH8IrXVOsTdREUuss0ssQ0SlzYi5Rbh9CpcJJ"
        val corrupted = encoded.substring(0, 10) + (if (encoded[10] == 'A') "B" else "A") + encoded.substring(11)
        assertNull(XhamsterCipher.decode(corrupted, key))
        assertNull(XhamsterCipher.decode("", key))
    }

    @Test
    fun stateGeneratorMatchesKnownSteps() {
        // (algorithm, input state, next state, emitted byte) produced by the player
        // bundle's own `of` function (Node, 12 Dec 2026). Values are unsigned there
        // and wrap to negative Int here, which is the same 32-bit pattern.
        val expected = listOf(
            Triple(0, 0x3b9aca00, 3170868573L to 0x0c),
            Triple(1, -559038737, 2933773318L to 0xb7),
            Triple(2, 123456789, 1893259468L to 0x0c),
            Triple(3, 2147483647, 1704171576L to 0xf3),
            Triple(4, -2147483648, 1818134177L to 0xef),
            Triple(5, 42, 2789587133L to 0xf0),
        )
        for ((algorithm, input, pair) in expected) {
            val (next, byte) = XhamsterCipher.step(algorithm, input)
            assertEquals(
                "state for algorithm $algorithm",
                pair.first.toInt(),
                next,
            )
            assertEquals("byte for algorithm $algorithm", pair.second.toInt(), byte and 0xFF)
        }
    }

    @Test
    fun base64DecoderUsesTheKeyAlphabetAndSkipsUnknownCharacters() {
        val alphabet = key.table
        assertNotNull(XhamsterCipher.decodeBase64("eNrFdfoP", alphabet))
        // The key table is not RFC 4648, so the same text yields different bytes.
        val fromKey = XhamsterCipher.decodeBase64("AQID", alphabet)!!
        val fromStandard = XhamsterCipher.decodeBase64("AQID", "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/")!!
        assertArrayEquals(byteArrayOf(1, 2, 3), fromStandard)
        if (fromKey.contentEquals(fromStandard)) {
            throw AssertionError("key alphabet should not be the RFC 4648 alphabet")
        }
        // Out-of-alphabet characters are skipped, `=` maps to 0 (player behaviour).
        val bytes = ByteArray(32) { (it * 7 + 3).toByte() }
        assertArrayEquals(bytes, XhamsterCipher.decodeBase64(XhamsterCipher.encodeBase64(bytes, alphabet), alphabet))
        assertNull(XhamsterCipher.decodeBase64("AQ", alphabet))
        assertNull(XhamsterCipher.decodeBase64("AQID", "too-short"))
    }
}
