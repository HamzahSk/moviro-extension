package com.moviro.lib.arabicmega

import java.net.URI
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

/** Canonicalizes source embed/hash URLs, including the legacy raw AES key form. */
object MegaPublicLink {
    fun normalize(url: String): String? = runCatching {
        val uri = URI(url.trim().replace("&amp;", "&"))
        require(uri.host?.lowercase() in setOf("mega.nz", "mega.co.nz", "www.mega.nz", "www.mega.co.nz"))
        val fragment = uri.fragment.orEmpty()
        val parts = if (fragment.startsWith("!")) fragment.drop(1).split("!")
            else listOf(uri.path.trimEnd('/').substringAfterLast('/'), fragment)
        require(parts.size == 2 && Regex("[A-Za-z0-9_-]{8}").matches(parts[0]))
        if (!fragment.startsWith("!")) require(uri.path.startsWith("/file/") || uri.path.startsWith("/embed/"))
        val bytes = parts[1].trimEnd('/').decodeBase64()?.toByteArray() ?: return null
        // A raw 16-byte key used a zero nonce in both source proxies. Padding it
        // to 32 bytes preserves that key/nonce under the standard MEGA XOR format.
        val key = when {
            bytes.size >= 32 -> bytes.copyOf(32)
            bytes.size >= 16 -> bytes.copyOf(16).copyOf(32)
            else -> return null
        }
        "https://mega.nz/file/${parts[0]}#${key.toByteString().base64Url().trimEnd('=')}"
    }.getOrNull()
}
