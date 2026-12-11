package com.moviro.lib.mycima
import com.moviro.lib.arabichosts.*

import android.util.Base64
import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

class MyCimaProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
companion object {
        const val TAG = "MyCima"
        var redirectUrl: String? = null

         const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Mobile Safari/537.36"

        const val REQUEST_DELAY = 700L
        const val MAX_AJAX_RETRIES = 15

        val streamWishPreferredDomains = listOf(
            "vibuxer.com",
            "hanerix.com",
            "niramirus.com",
            "hglamioz.com",
            "playnixes.com",
            "medixiru.com"
        )
    }

 suspend fun baseUrl(): String {
        redirectUrl?.let { return it }

        return try {
            val response = app.get(mainUrl, allowRedirects = true)
            val finalUrl = response.url

            val base = try {
                val uri = URI(finalUrl)
                "${uri.scheme}://${uri.host}"
            } catch (e: Exception) {
                mainUrl
            }

            redirectUrl = base
            mainUrl = base
            base
        } catch (e: Exception) {
            mainUrl
        }
    }

 fun getHeaders(referer: String? = null): Map<String, String> {
        val activeBase = redirectUrl ?: mainUrl
        val safeReferer = referer?.takeIf { it.all { ch -> ch.code in 32..126 } } ?: activeBase

        return mapOf(
            "User-Agent" to USER_AGENT,
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
            "Accept-Language" to "ar,en-US;q=0.9,en;q=0.8",
            "Upgrade-Insecure-Requests" to "1",
            "Cache-Control" to "no-cache",
            "Pragma" to "no-cache",
            "Referer" to safeReferer
        )
    }

 suspend fun smartGet(
        url: String,
        referer: String? = null,
        timeoutSeconds: Long = 20L
    ): Document {
        return try {
            app.get(
                url,
                headers = getHeaders(referer),
                timeout = timeoutSeconds
            ).document
        } catch (e: Exception) {
            Jsoup.parse("<html><body>Error loading page</body></html>", url)
        }
    }

 fun extractServerName(element: Element): String {
        return (element.ownText().ifBlank { element.text() }).replace(Regex("\\s+"), " ").trim()
    }

 fun decodeWecimaUrl(encodedStr: String): String? {
        return try {
            if (encodedStr.isBlank()) return null
            val cleanedStr = encodedStr.replace("+", "").trim()
            val finalB64Str = if (!cleanedStr.startsWith("aHR0c")) "aHR0c$cleanedStr" else cleanedStr
            String(Base64.decode(finalB64Str, Base64.DEFAULT))
        } catch (_: Exception) {
            null
        }
    }

 fun customB64Decode(s: String, alphabet: String): String {
        var bc = 0
        var bs = 0
        val out = mutableListOf<Byte>()
        for (ch in s) {
            val idx = alphabet.indexOf(ch)
            if (idx == -1) continue
            bs = if (bc % 4 != 0) (bs * 64 + idx) else idx
            if (bc % 4 != 0) {
                out.add((0xff and (bs shr ((-2 * (bc + 1)) and 6))).toByte())
            }
            bc++
        }
        return try {
            val pct = out.joinToString("") { "%02x".format(it) }
            URLDecoder.decode("%$pct".replace("%", "%25").replace("%25", "%"), "UTF-8")
        } catch (e: Exception) {
            String(out.toByteArray(), Charsets.UTF_8)
        }
    }

 fun rc4(s: String, key: String): String {
        val sbox = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + sbox[i] + key[i % key.length].code) % 256
            val temp = sbox[i]; sbox[i] = sbox[j]; sbox[j] = temp
        }
        var i = 0
        j = 0
        val res = StringBuilder()
        for (ch in s) {
            i = (i + 1) % 256
            j = (j + sbox[i]) % 256
            val temp = sbox[i]; sbox[i] = sbox[j]; sbox[j] = temp
            res.append((ch.code xor sbox[(sbox[i] + sbox[j]) % 256]).toChar())
        }
        return res.toString()
    }

 fun deobfuscateJs(jsCode: String): String {
        val jsId = """[a-zA-Z_$][\w$]*"""
        val decRegex = Regex("""function\s+($jsId)\s*\(\s*($jsId)(?:\s*,\s*$jsId)?\s*\)\s*\{\s*\2\s*=\s*\2\s*([-+])\s*([^;]+);\s*(?:const|let|var)\s+$jsId\s*=\s*($jsId)\s*\(\s*\)\s*;""")
        val mDec = decRegex.find(jsCode) ?: return jsCode

        val decFn = mDec.groupValues[1]
        val op = mDec.groupValues[3]
        val offsetVal = mDec.groupValues[4].trim().toIntOrNull() ?: 0
        val offset = if (op == "+") -offsetVal else offsetVal
        val arrFn = mDec.groupValues[5]

        val arrRegex = Regex("""function\s+${Regex.escape(arrFn)}\s*\(\s*\)\s*\{\s*(?:const|let|var)\s+$jsId\s*=\s*(\[.*?\])\s*;""", RegexOption.DOT_MATCHES_ALL)
        val mArr = arrRegex.find(jsCode) ?: return jsCode
        val rawArrStr = mArr.groupValues[1]

        val arr = Regex("""['"]([^'"]+)['"]""").findAll(rawArrStr).map { it.groupValues[1] }.toMutableList()
        val alphabetMatch = Regex("""['"]([A-Za-z0-9+/=]{64,65})['"]""").find(jsCode)
        val alphabet = alphabetMatch?.groupValues?.get(1)
            ?: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789+/="

        fun decodeItem(idx: Int, key: String): String {
            val realIdx = idx - offset
            if (realIdx !in arr.indices) return ""
            val raw = arr[realIdx]
            return try {
                if (key.isNotEmpty()) {
                    rc4(customB64Decode(raw, alphabet), key)
                } else {
                    customB64Decode(raw, alphabet)
                }
            } catch (e: Exception) {
                raw
            }
        }

        val callRegex = Regex("""\b${Regex.escape(decFn)}\(\s*(0x[0-9a-fA-F]+|\d+)(?:\s*,\s*['"]([^'"]*)['"])?\s*\)""")
        return callRegex.replace(jsCode) { m ->
            val numStr = m.groupValues[1]
            val idx = if (numStr.startsWith("0x")) numStr.substring(2).toInt(16) else numStr.toInt()
            val key = m.groupValues.getOrNull(2) ?: ""
            "\"${decodeItem(idx, key)}\""
        }
    }

 fun extractDomains(decodedJs: String, currentHost: String): List<String> {
        val domains = mutableListOf<String>()
        val listRegex = Regex("""\b(?:main|dmca)\s*=\s*\[([^\]]+)\]""")
        listRegex.findAll(decodedJs).forEach { match ->
            val content = match.groupValues[1]
            Regex("""['"]([a-zA-Z0-9.-]+\.[a-z]{2,})['"]""").findAll(content).forEach { d ->
                domains.add(d.groupValues[1])
            }
        }
        if (domains.isEmpty()) {
            val domainRegex = Regex("""['"]([a-zA-Z0-9.-]+\.[a-z]{2,})['"]""")
            domainRegex.findAll(decodedJs).forEach { d ->
                val dom = d.groupValues[1]
                if (!dom.contains("google") && !dom.contains("cloudflare") && !dom.endsWith(currentHost)) {
                    domains.add(dom)
                }
            }
        }
        return domains.distinct()
    }

 suspend fun replaceStreamWishDomain(targetUrl: String, referer: String? = null): String {
        return try {
            val uri = URL(targetUrl)
            val query = if (!uri.query.isNullOrBlank()) "?${uri.query}" else ""
            val path = uri.path

            for (domain in streamWishPreferredDomains) {
                val candidateUrl = "https://$domain$path$query"
                try {
                    val check = app.get(
                        candidateUrl,
                        headers = mapOf(
                            "User-Agent" to USER_AGENT,
                            "Referer" to (referer ?: "https://$domain/")
                        ),
                        timeout = 6
                    )
                    if (check.code == 200 && !check.text.contains("loading", ignoreCase = true)) {
                        return candidateUrl
                    }
                } catch (_: Exception) {}
            }

            "https://${streamWishPreferredDomains.first()}$path$query"
        } catch (e: Exception) {
            targetUrl
        }
    }

 suspend fun resolveHgCloud(targetUrl: String, referer: String? = null): String? {
        return try {
            val headers = mapOf(
                "User-Agent" to USER_AGENT,
                "Referer" to (referer ?: targetUrl)
            )

            val r1 = app.get(targetUrl, headers = headers, timeout = 8)
            if (r1.code != 200) return null

            val html = r1.text
            val jsPathMatch = Regex("""<script[^>]+src=["']([^"']*main\.js[^"']*)["']""").find(html)
                ?: if (html.lowercase().contains("loading")) Regex("""<script[^>]+src=["'](/[^"']+\.js[^"']*)["']""").find(html) else null

            val uri = URL(r1.url)
            val currentHost = uri.host
            val candidates = mutableListOf<String>()
            candidates.addAll(streamWishPreferredDomains)

            if (jsPathMatch != null) {
                val jsRelative = jsPathMatch.groupValues[1]
                val jsUrl = if (jsRelative.startsWith("http")) jsRelative else "${uri.protocol}://${uri.host}$jsRelative"

                val r2 = app.get(jsUrl, headers = headers, timeout = 8)
                if (r2.code == 200) {
                    try {
                        val decodedJs = deobfuscateJs(r2.text)
                        candidates.addAll(extractDomains(decodedJs, currentHost))
                    } catch (_: Exception) {}
                }
            }

            val uniqueCandidates = candidates.distinct().take(8)

            for (dest in uniqueCandidates) {
                if (dest.equals(currentHost, ignoreCase = true)) continue
                val query = if (!uri.query.isNullOrBlank()) "?${uri.query}" else ""
                val testUrl = "https://$dest${uri.path}$query"

                try {
                    val check = app.get(testUrl, headers = mapOf("User-Agent" to USER_AGENT, "Referer" to r1.url), timeout = 5)
                    if (check.code == 200 && !check.text.contains("loading", ignoreCase = true)) {
                        return testUrl
                    }
                } catch (_: Exception) {}
            }
            null
        } catch (_: Exception) {
            null
        }
    }

 fun extractHexM3u8(html: String): String? {
        val hexRegex = Regex("""["'](68747470[0-9a-fA-F]{30,})["']""")
        val match = hexRegex.find(html)?.groupValues?.get(1) ?: return null
        return try {
            match.chunked(2)
                .map { it.toInt(16).toByte() }
                .toByteArray()
                .toString(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val activeBase = baseUrl()
        val document = smartGet(data, referer = activeBase)
        val collectedLinks = linkedMapOf<String, String?>()

        fun addLink(rawUrl: String?, serverName: String?) {
            val cleanUrl = rawUrl?.trim().orEmpty()
            if (!cleanUrl.startsWith("http")) return
            val cleanName = serverName?.trim()?.takeIf { it.isNotBlank() }
            if (!collectedLinks.containsKey(cleanUrl)) {
                collectedLinks[cleanUrl] = cleanName
            } else if (collectedLinks[cleanUrl].isNullOrBlank() && cleanName != null) {
                collectedLinks[cleanUrl] = cleanName
            }
        }

        document.select("ul#watch li[data-watch]").forEach { serverEl ->
            val watchUrl = serverEl.attr("data-watch")
            val serverName = extractServerName(serverEl)
            addLink(watchUrl, serverName)
        }

        document.select("ul.List--Download--Wecima--Single li a[href]").forEach { downloadEl ->
            val downloadUrl = downloadEl.attr("href")
            val serverName = downloadEl.selectFirst("quality")?.text()?.trim() ?: "تحميل"
            addLink(downloadUrl, serverName)
        }

        document.select("ul.WatchServersList li btn[data-url]").forEach { serverBtn ->
            decodeWecimaUrl(serverBtn.attr("data-url"))?.let { decodedUrl ->
                val serverName = serverBtn.text().trim().ifBlank { serverBtn.parent()?.text()?.trim() }
                addLink(decodedUrl, serverName)
            }
        }

        document.select(".openLinkDown[data-href]").forEach { downloadBtn ->
            decodeWecimaUrl(downloadBtn.attr("data-href"))?.let { decodedUrl ->
                val serverName = downloadBtn.selectFirst("quality")?.text()?.trim()
                addLink(decodedUrl, serverName)
            }
        }

        coroutineScope {
            collectedLinks.entries.toList().map { (link, serverName) ->
                async {
                    var targetUrl = link
                    if (targetUrl.contains("govid.live/play/=")) {
                        try {
                            val playDoc = smartGet(targetUrl, referer = activeBase)
                            val iframeSrc = playDoc.selectFirst("iframe[src]")?.attr("src")
                                ?: Regex("""<!--\s*sss(https?://[^\s>]+)\s*-->""").find(playDoc.html())?.groupValues?.get(1)
                                ?: Regex("""src=["'](https?://[^"']+)["']""").find(playDoc.html())?.groupValues?.get(1)

                            if (!iframeSrc.isNullOrBlank()) {
                                targetUrl = iframeSrc.trim()
                            }
                        } catch (e: Exception) {
                        }
                    }
                    if (targetUrl.contains("govid.live/e/")) {
                        try {
                            val govidHeaders = mapOf(
                                "User-Agent" to MOBILE_USER_AGENT,
                                "Referer" to activeBase
                            )
                            val res = app.get(targetUrl, headers = govidHeaders, timeout = 10L)
                            val streamUrl = extractHexM3u8(res.text)
                            if (!streamUrl.isNullOrBlank()) {
                                val m3u8Headers = mapOf(
                                    "User-Agent" to MOBILE_USER_AGENT,
                                    "Referer" to targetUrl,
                                    "Origin" to "https://govid.live",
                                    "Accept" to "*/*",
                                    "Sec-Fetch-Site" to "same-origin",
                                    "Sec-Fetch-Mode" to "cors",
                                    "Sec-Fetch-Dest" to "empty",
                                    "sec-ch-ua-platform" to "\"Android\"",
                                    "sec-ch-ua-mobile" to "?1"
                                )

                                callback(
                                    newExtractorLink(
                                        source = "Vidsharing",
                                        name = serverName ?: "Vidsharing (GoVid)",
                                        url = streamUrl,
                                        type = ExtractorLinkType.M3U8
                                    ) {
                                        this.referer = targetUrl
                                        this.quality = Qualities.P1080.value
                                        this.headers = m3u8Headers
                                    }
                                )
                                return@async
                            }
                        } catch (e: Exception) {
                        }
                    }
                    val isStreamWishOrHg = targetUrl.contains("hgcloud", ignoreCase = true) ||
                            targetUrl.contains("streamwish", ignoreCase = true) ||
                            targetUrl.contains("fsdcmo.sbs", ignoreCase = true) ||
                            serverName?.contains("hgcloud", ignoreCase = true) == true ||
                            serverName?.contains("streamwish", ignoreCase = true) == true

                    if (isStreamWishOrHg) {
                        val resolved = if (targetUrl.contains("hgcloud", ignoreCase = true)) {
                            resolveHgCloud(targetUrl, activeBase) ?: replaceStreamWishDomain(targetUrl, activeBase)
                        } else {
                            replaceStreamWishDomain(targetUrl, activeBase)
                        }
                        if (resolved.isNotBlank()) {
                            targetUrl = resolved
                        }
                    }
                    try {
                        loadExtractor(targetUrl, activeBase, subtitleCallback, callback)
                    } catch (e: Exception) {
                    }
                }
            }.awaitAll()
        }

        return collectedLinks.isNotEmpty()
    }
}
