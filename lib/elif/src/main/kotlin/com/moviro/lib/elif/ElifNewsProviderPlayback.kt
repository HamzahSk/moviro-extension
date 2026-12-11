package com.moviro.lib.elif

import android.annotation.SuppressLint
import android.app.Activity
import android.util.Log
import android.webkit.CookieManager
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.nicehttp.NiceResponse
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URL
import com.lagradost.cloudstream3.utils.*

class ElifNewsProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 fun deobfuscatePacker(packed: String): String {
        try {
            val packerRegex = """eval\(function\(p,a,c,k,e,[rd]\)\{.*?\}\((['"])(.*?)\1\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(['"])(.*?)\5\.split\(['"]\|['"]\)""".toRegex()
            val match = packerRegex.find(packed) ?: return ""
            val (_, p, aStr, cStr, _, kStr) = match.destructured
            val a = aStr.toIntOrNull() ?: return ""
            val c = cStr.toIntOrNull() ?: return ""
            val k = kStr.split('|')

            fun getBaseNString(num: Int, base: Int): String {
                val chars = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
                if (base <= 36) return num.toString(base)
                var n = num
                var res = ""
                while (n > 0) {
                    res = chars[n % base] + res
                    n /= base
                }
                return if (res.isEmpty()) "0" else res
            }

            val dict = mutableMapOf<String, String>()
            for (i in 0 until c) {
                val key = getBaseNString(i, a)
                val value = if (i < k.size && k[i].isNotEmpty()) k[i] else key
                dict[key] = value
            }

            val wordRegex = """\b\w+\b""".toRegex()
            return wordRegex.replace(p) { matchResult ->
                val word = matchResult.value
                dict[word] ?: word
            }
        } catch (e: Exception) {
            return ""
        }
    }

 fun extractLogic(htmlText: String): String {
        try {
            val startMarker = "eval(function(p,a,c,k,e,d)"
            val startIdx = htmlText.indexOf(startMarker)
            if (startIdx != -1) {
                val endMarker = ".split('|')))"
                val endIdx = htmlText.indexOf(endMarker, startIdx)
                if (endIdx != -1) {
                    val packedJs = htmlText.substring(startIdx, endIdx + endMarker.length)
                    val unpacked = deobfuscatePacker(packedJs)
                    if (unpacked.isNotEmpty()) {
                        return unpacked
                    }
                }
            }
        } catch (e: Exception) {
        }
        return htmlText
    }

 fun findM3u8(text: String): String? {
        val fileRegex = """file\s*:\s*["']([^"']+)["']""".toRegex()
        val fileMatch = fileRegex.find(text)
        if (fileMatch != null) return fileMatch.groupValues[1]

        val m3u8Regex = """(https?://[^\s"\'<>]+?\.m3u8[^\s"\'<>?]*(?:\?[^\s"\'<>]*)?)""".toRegex()
        val m3u8Match = m3u8Regex.find(text)
        return m3u8Match?.groupValues?.get(1)
    }

suspend fun loadLinks(
        data: String,
        isCaster: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(data).document
        val embedUrl = document.selectFirst("link[itemprop=embedUrl]")?.attr("href")
        if (!embedUrl.isNullOrEmpty()) {
            loadExtractor(embedUrl, data, subtitleCallback, callback)
        }
        val xtgoLink = document.selectFirst("#BiBplayer a.xtgo")?.attr("href")
        if (!xtgoLink.isNullOrEmpty()) {
            val resolvedXtgoUrl = fixUrl(xtgoLink)

            val playerDoc = app.get(
                url = resolvedXtgoUrl,
                headers = mapOf("Referer" to data)
            ).document

            val servers = playerDoc.select(".embeding ul li")

            coroutineScope {
                servers.map { server ->
                    async {
                        val embedSource = server.attr("data-embed") ?: return@async
                        if (embedSource.isEmpty()) return@async

                        try {
                            val serverUrl = fixUrl(embedSource)
                            loadExtractor(serverUrl, resolvedXtgoUrl, subtitleCallback, callback)

                            val uri = URL(serverUrl)
                            val domain = "${uri.protocol}://${uri.host}/"
                            val serverName = uri.host.replace("www.", "").lowercase()
                            val serverResponse = app.get(serverUrl, headers = mapOf("Referer" to resolvedXtgoUrl))
                            if (serverResponse.code == 200) {
                                val content = extractLogic(serverResponse.text)
                                val videoLink = findM3u8(content)

                                if (!videoLink.isNullOrEmpty()) {
                                    val finalVideoUrl = fixUrl(videoLink)
                                    val isVidspeed = serverName.contains("vidspeed")
                                    val verifyHeaders = if (isVidspeed) {
                                        mapOf(
                                            "Accept" to "*/*",
                                            "Origin" to domain.removeSuffix("/"),
                                            "Referer" to domain,
                                            "Accept-Language" to "ar-EG,ar;q=0.9,en-US;q=0.8,en;q=0.7"
                                        )
                                    } else {
                                        mapOf(
                                            "Referer" to domain,
                                            "Origin" to domain.removeSuffix("/")
                                        )
                                    }

                                    val check = app.get(
                                        url = finalVideoUrl,
                                        headers = verifyHeaders,
                                        timeout = 10
                                    )

                                    if (check.code == 200) {
                                        callback(
                                            newExtractorLink(
                                                source = name,
                                                name = serverName,
                                                url = finalVideoUrl,
                                            ) {
                                                referer = domain
                                                quality = Qualities.Unknown.value
                                                if (isVidspeed) {
                                                    headers = mapOf(
                                                        "User-Agent" to "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/151.0.0.0 Mobile Safari/537.36",
                                                        "Accept" to "*/*",
                                                        "Origin" to domain.removeSuffix("/"),
                                                        "Referer" to domain,
                                                        "Accept-Language" to "ar-EG,ar;q=0.9,en-US;q=0.8,en;q=0.7"
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        } catch (e: Exception) {
                        }
                    }
                }.awaitAll()
            }
        }

        return true
    }
}
