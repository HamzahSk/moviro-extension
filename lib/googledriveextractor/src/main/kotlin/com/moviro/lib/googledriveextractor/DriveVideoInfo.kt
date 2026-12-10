package com.moviro.lib.googledriveextractor

import java.net.URLDecoder

internal object DriveVideoInfo {
    fun parseFormEncoded(data: String): Map<String, String> = data.split("&").mapNotNull { part ->
        val separator = part.indexOf('=')
        if (separator <= 0) return@mapNotNull null
        runCatching {
            URLDecoder.decode(part.substring(0, separator), "UTF-8") to
                URLDecoder.decode(part.substring(separator + 1), "UTF-8")
        }.getOrNull()
    }.toMap()

    // Form decoding already decoded the URL once. A second pass corrupts CDN signatures.
    fun urlFromCipher(cipher: String): String? = parseFormEncoded(cipher)["url"]
        ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
}
