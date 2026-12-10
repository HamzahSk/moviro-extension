package com.moviro.lib.byse

import com.moviro.lib.core.fixUrl
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.nicehttp.JsonAsString
import org.json.JSONObject
import org.json.JSONArray
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.GCMParameterSpec

object ByseResolver {
    private fun base64UrlDecode(str: String): ByteArray {
        var s = str.trim().replace('-', '+').replace('_', '/')
        val pad = s.length % 4
        if (pad > 0) {
            s += "=".repeat(4 - pad)
        }
        return android.util.Base64.decode(s, android.util.Base64.DEFAULT)
    }

    suspend fun resolve(
        embedUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val domain = Regex("""https?://([^/]+)""").find(embedUrl)?.groupValues?.getOrNull(1) ?: return false
            val code = Regex("""/e/([a-zA-Z0-9_-]+)""").find(embedUrl)?.groupValues?.getOrNull(1) ?: return false
            val apiUrl = "https://$domain/api/videos/$code/"

            val resp = app.get(
                apiUrl,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
                    "Referer" to embedUrl,
                    "Accept" to "application/json, text/plain, */*"
                )
            ).text.trim()

            val json = JSONObject(resp)
            val playback = json.optJSONObject("playback") ?: return false
            val ivStr = playback.optString("iv").ifBlank { return false }
            val payloadStr = playback.optString("payload").ifBlank { return false }
            val version = playback.optString("version").toIntOrNull() ?: 1
            val keyParts = playback.optJSONArray("key_parts") ?: return false
            if (keyParts.length() < 30) return false

            val idx1 = version
            val idx2 = 31 - version
            if (idx1 < 1 || idx1 > keyParts.length() || idx2 < 1 || idx2 > keyParts.length()) return false

            val part1 = keyParts.getString(idx1 - 1)
            val part2 = keyParts.getString(idx2 - 1)

            val keyBytes = base64UrlDecode(part1) + base64UrlDecode(part2)
            val ivBytes = base64UrlDecode(ivStr)
            val payloadBytes = base64UrlDecode(payloadStr)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val keySpec = SecretKeySpec(keyBytes, "AES")
            val gcmSpec = GCMParameterSpec(128, ivBytes)
            cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
            val decryptedBytes = cipher.doFinal(payloadBytes)
            val decryptedJson = JSONObject(String(decryptedBytes, Charsets.UTF_8))

            val sources = decryptedJson.optJSONArray("sources") ?: return false
            for (i in 0 until sources.length()) {
                val source = sources.getJSONObject(i)
                val rawUrl = source.optString("url").ifBlank { null } ?: continue
                val m3u8Url = fixUrl(rawUrl, "https://$domain/")
                val label = source.optString("label", "1080p")
                val quality = when {
                    label.contains("1080") -> Qualities.P1080.value
                    label.contains("720") -> Qualities.P720.value
                    label.contains("480") -> Qualities.P480.value
                    label.contains("360") -> Qualities.P360.value
                    else -> Qualities.Unknown.value
                }

                val links = try {
                    M3u8Helper.generateM3u8(
                        "Byse",
                        m3u8Url,
                        "https://$domain/",
                        headers = mapOf("Referer" to "https://$domain/")
                    )
                } catch (_: Exception) {
                    emptyList()
                }

                if (links.isNotEmpty()) {
                    links.forEach(callback)
                } else {
                    callback(
                        newExtractorLink(
                            "Byse",
                            "Byse $label",
                            m3u8Url,
                            type = ExtractorLinkType.M3U8
                        ) {
                            this.quality = quality
                            this.referer = "https://$domain/"
                            this.headers = mapOf("Referer" to "https://$domain/")
                        }
                    )
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
