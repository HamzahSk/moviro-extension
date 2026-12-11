package com.moviro.lib.arabicmega

import org.junit.Assert.*
import org.junit.Test

import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

class MegaPublicLinkTest {
    @Test fun standardAndLegacyHashHaveSameCanonicalLink() {
        val key = ByteArray(32) { it.toByte() }.toByteString().base64Url().trimEnd('=')
        val canonical = "https://mega.nz/file/Abcd1234#$key"
        assertEquals(canonical, MegaPublicLink.normalize("https://mega.co.nz/embed/Abcd1234#$key"))
        assertEquals(canonical, MegaPublicLink.normalize("https://mega.nz/#!Abcd1234!$key"))
    }
    @Test fun rawAesKeyRetainsZeroNonceAndKey() {
        val raw = ByteArray(16) { (it+1).toByte() }
        val normalized = MegaPublicLink.normalize("https://mega.nz/embed/Abcd1234#${raw.toByteString().base64Url()}")!!
        val bytes = normalized.substringAfter('#').decodeBase64()!!.toByteArray()
        assertArrayEquals(raw, bytes.copyOfRange(0,16))
        assertArrayEquals(ByteArray(16), bytes.copyOfRange(16,32))
    }
    @Test fun rejectWrongHostMissingKeyAndShortKey() {
        assertNull(MegaPublicLink.normalize("https://example.com/embed/Abcd1234#abcdefghijklmnopqrstuv"))
        assertNull(MegaPublicLink.normalize("https://mega.nz/embed/Abcd1234"))
        assertNull(MegaPublicLink.normalize("https://mega.nz/embed/Abcd1234#YQ"))
    }
}
