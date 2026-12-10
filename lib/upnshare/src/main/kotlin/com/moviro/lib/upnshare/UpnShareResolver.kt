package com.moviro.lib.upnshare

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

object UpnShareResolver {
    private fun decryptAes128Cbc(hex: String, keyStr: String, ivStr: String): String? {
        return try {
            val key = keyStr.toByteArray(Charsets.UTF_8)
            val iv = ivStr.toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))

            val cipherBytes = ByteArray(hex.length / 2)
            for (i in 0 until hex.length step 2) {
                cipherBytes[i / 2] = hex.substring(i, i + 2).toInt(16).toByte()
            }
            val decryptedBytes = cipher.doFinal(cipherBytes)
            String(decryptedBytes, Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun resolve(
        embedUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val hashId = if (embedUrl.contains("#")) {
                embedUrl.substringAfter("#", "").substringBefore("&").trim()
            } else {
                embedUrl.substringAfterLast("/").substringBefore("?").trim()
            }
            if (hashId.isBlank()) return false

            val domain = Regex("""https?://([^/]+)""").find(embedUrl)?.groupValues?.getOrNull(1) ?: return false
            val apiUrl = "https://$domain/api/v1/video?id=$hashId"

            val hexResp = app.get(
                apiUrl,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
                    "Referer" to "https://$domain/",
                    "Accept" to "application/json, text/plain, */*"
                )
            ).text.trim()

            if (hexResp.isBlank() || hexResp.length % 32 != 0) return false

            val decryptedJson = decryptAes128Cbc(hexResp, "kiemtienmua911ca", "1234567890oiuytr") ?: return false
            val json = JSONObject(decryptedJson)
            val rawM3u8 = json.optString("cfNative").ifBlank { null } ?: json.optString("source").ifBlank { null } ?: return false

            val masterM3u8 = fixUrl(rawM3u8, "https://$domain/")
            val links = try {
                M3u8Helper.generateM3u8(
                    "UPNShare",
                    masterM3u8,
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
                        "UPNShare",
                        "UPNShare HLS",
                        masterM3u8,
                        type = ExtractorLinkType.M3U8
                    ) {
                        this.referer = "https://$domain/"
                        this.headers = mapOf("Referer" to "https://$domain/")
                    }
                )
            }

            true
        } catch (_: Exception) {
            false
        }
    }
}
