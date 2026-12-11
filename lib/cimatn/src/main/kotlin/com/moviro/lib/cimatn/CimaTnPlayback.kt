package com.moviro.lib.cimatn

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.nodes.Element
import java.net.URI
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.delay
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.*

class CimaTnPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 suspend fun deepSearchLinks(url: String, depth: Int = 0, visited: MutableSet<String> = mutableSetOf()): List<String> {
        if (depth > 3 || !visited.add(url)) return emptyList()
        val foundLinks = mutableListOf<String>()

        try {
            val html = app.get(url, referer = mainUrl).text
            val serversRegex = Regex("""url:\s*['"](https?://[^'"]+)['"]""")
            serversRegex.findAll(html).forEach {
                val src = it.groupValues[1].replace("\\", "")
                if (isInternalEmbed(src)) {
                    foundLinks.addAll(deepSearchLinks(src, depth + 1, visited))
                } else {
                    foundLinks.add(src)
                }
            }
            val doc = org.jsoup.Jsoup.parse(html)
            doc.select("iframe").forEach { iframe ->
                val src = iframe.attr("src").takeIf { it.isNotBlank() } ?: iframe.attr("data-src")
                if (!src.isNullOrBlank() && !src.contains("facebook.com") && !src.contains("googlesyndication")) {
                    val fixedSrc = if (src.startsWith("//")) "https:$src" else src

                    if (isInternalEmbed(fixedSrc)) {
                        foundLinks.addAll(deepSearchLinks(fixedSrc, depth + 1, visited))
                    } else {
                        foundLinks.add(fixedSrc)
                    }
                }
            }
        } catch (e: Exception) {
        }
        return foundLinks.distinct()
    }

 fun isInternalEmbed(url: String): Boolean {
        return url.contains(mainUrl) || url.contains("cimatn") || url.contains("cimatunisa") || url.contains("trembed") || url.contains("trid") || url.startsWith("/")
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (data.isBlank()) return false
        if (data.contains("youtube.com") || data.contains("youtu.be")) {
            loadExtractor(data, "$mainUrl/", subtitleCallback, callback)
            return true
        }
        val allExternalLinks = deepSearchLinks(data)
        var foundAnyLink = false

        allExternalLinks.forEach { playerUrl ->
            val isSmartDecrypted = SmartPlayer.extract(playerUrl, callback)
            if (isSmartDecrypted) {
                foundAnyLink = true
            } else {
                if (!isInternalEmbed(playerUrl)) {
                    loadExtractor(playerUrl, "$mainUrl/", subtitleCallback, callback)
                    foundAnyLink = true
                }
            }
        }

        return foundAnyLink
    }

object SmartPlayer {
         const val KEY_STRING = "kiemtienmua911ca"

        private fun String.decodeHex(): ByteArray {
            val cleanHex = this.trim().replace("\"", "").let { if (it.length % 2 != 0) it.dropLast(1) else it }
            return cleanHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        }

        private fun generateIvCandidates(domain: String, videoId: String): List<ByteArray> {
            val candidates = mutableListOf<ByteArray>()

            val dOpts = mutableListOf<Int>(48, 323)
            if (domain.isNotEmpty()) {
                dOpts.add(domain.length * (domain.length + 2))
                val parts = domain.split(".")
                if (parts.size >= 2) {
                    val shortDomain = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
                    dOpts.add(shortDomain.length * (shortDomain.length + 2))
                }
            }

            val wOpts = mutableListOf<Int>(0, 105, 141, 189, 63)
            if (videoId.isNotEmpty()) {
                wOpts.add(3 * videoId.first().code)
            }

            for (d in dOpts.distinct()) {
                for (w in wOpts.distinct()) {
                    val part1 = (1..9).map { (it + d).toChar() }.joinToString("")
                    val part2 = intArrayOf(d, 111, w, 128, 132, 97, 95).map { it.toChar() }.joinToString("")
                    val ivString = (part1 + part2)
                    candidates.add(ivString.toByteArray(Charsets.UTF_8).copyOfRange(0, 16))
                }
            }
            return candidates
        }

        private fun smartDecrypt(encryptedHex: String, domain: String, videoId: String): String? {
            val encryptedBytes = try { encryptedHex.decodeHex() } catch (e: Exception) { return null }
            val secretKey = SecretKeySpec(KEY_STRING.toByteArray(Charsets.UTF_8), "AES")
            val ivCandidates = generateIvCandidates(domain, videoId)
            for (iv in ivCandidates) {
                try {
                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, secretKey, IvParameterSpec(iv))
                    val decryptedText = String(cipher.doFinal(encryptedBytes), Charsets.UTF_8)

                    if (decryptedText.trim().startsWith("{")) {
                        val source = Regex(""""source"\s*:\s*"([^"]+)"""").find(decryptedText)?.groupValues?.get(1)
                        if (source != null) return source.replace("\\/", "/")
                    }
                } catch (e: Exception) { continue }
            }
            try {
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey, IvParameterSpec(ByteArray(16)))
                val decryptedPadded = cipher.doFinal(encryptedBytes)

                if (decryptedPadded.size > 16) {
                    val validText = String(decryptedPadded.copyOfRange(16, decryptedPadded.size), Charsets.UTF_8)
                    val match = Regex("""([a-zA-Z0-9.-]+\.[a-zA-Z]{2,10}/[^\s",\\]+\.m3u8)""").find(validText)
                        ?: Regex("""([a-zA-Z0-9.-]+\.[a-zA-Z]{2,10}/[^\s",\\]+)""").find(validText)

                    if (match != null) {
                        return "https://" + match.groupValues[1]
                    }
                }
            } catch (e: Exception) { }

            return null
        }

        suspend fun extract(playerUrl: String, callback: (ExtractorLink) -> Unit): Boolean {
            if (!playerUrl.contains("#") && !playerUrl.contains("id=")) return false

            val MAX_RETRIES = 3

            try {
                val uri = URI(if (playerUrl.startsWith("//")) "https:$playerUrl" else playerUrl)
                val domain = uri.host ?: return false

                val videoId = when {
                    playerUrl.contains("#") -> playerUrl.substringAfterLast("#").substringBefore("&")
                    playerUrl.contains("id=") -> playerUrl.substringAfter("id=").substringBefore("&")
                    else -> return false
                }

                if (videoId.isBlank()) return false

                val apiUrl = "https://$domain/api/v1/video?id=$videoId"
                val headers = mapOf(
                    "Referer" to "https://$domain/",
                    "Origin" to "https://$domain",
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64)",
                    "Accept" to "application/json, text/plain, */*"
                )

                for (attempt in 1..MAX_RETRIES) {
                    val res = app.get(apiUrl, headers = headers)

                    if (res.isSuccessful && Regex("^[0-9a-fA-F\"]+$").matches(res.text.trim())) {
                        val rawM3u8 = smartDecrypt(res.text.trim(), domain, videoId)

                        if (!rawM3u8.isNullOrBlank()) {
                            val masterM3u8 = sanitizeUrl(rawM3u8)
                            val finalM3u8 = getFinalM3u8(masterM3u8, "https://$domain/")

                            callback.invoke(
                                newExtractorLink(
                                    "CimaTn",
                                    "CimaTn Server ($domain)",
                                    finalM3u8 ?: masterM3u8,
                                ) {
                                    referer = "https://$domain/"
                                    quality = Qualities.Unknown.value
                                }
                            )
                            return true // تمت عملية الاستخراج بنجاح
                        }
                    }
                    delay(1000)
                }
            } catch (e: Exception) {
            }
            return false // فشلت الطريقة الذكية
        }

        private suspend fun getFinalM3u8(masterUrl: String, referer: String): String? {
            return try {
                val playlistContent = app.get(masterUrl, headers = mapOf("Referer" to referer)).text
                val qualityLine = playlistContent.lines().firstOrNull { it.isNotBlank() && !it.startsWith("#") }

                if (qualityLine != null && !qualityLine.contains("://")) {
                    val basePath = masterUrl.substringBeforeLast("/")
                    "$basePath/$qualityLine"
                } else if (qualityLine != null) {
                    qualityLine
                } else {
                    masterUrl
                }
            } catch (e: Exception) {
                masterUrl
            }
        }

        private fun sanitizeUrl(rawLink: String): String {
            val urlRegex = Regex("""([a-zA-Z0-9.-]+\.[a-zA-Z]{2,10}/.*)""")
            val match = urlRegex.find(rawLink)
            return if (match != null) "https://${match.value}" else rawLink
        }
    }
}
