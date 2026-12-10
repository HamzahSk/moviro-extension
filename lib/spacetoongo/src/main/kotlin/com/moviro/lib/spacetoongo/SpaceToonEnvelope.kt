package com.moviro.lib.spacetoongo

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Shared public backend protocol used by Cartoony and Carateen. */
object SpaceToonEnvelope {
    private val mapper = jacksonObjectMapper()
    private const val KEY = "7annaba3l_loves_crypto_safe_key!"

    private fun hexBytes(hex: String): ByteArray {
        val value = hex.trim()
        require(value.length % 2 == 0) { "Invalid encrypted hex length" }
        return ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun decode(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) return trimmed
        return try {
            val node = mapper.readTree(trimmed)
            if (!node.isObject) return null
            val encrypted = node.path("encryptedData").asText("")
            val iv = node.path("iv").asText("")
            if (encrypted.isBlank() || iv.isBlank()) return trimmed
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(KEY.toByteArray(Charsets.UTF_8), "AES"), IvParameterSpec(hexBytes(iv)))
            String(cipher.doFinal(hexBytes(encrypted)), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
