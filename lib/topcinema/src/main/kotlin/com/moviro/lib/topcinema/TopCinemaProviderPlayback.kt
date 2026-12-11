package com.moviro.lib.topcinema

import android.util.Log
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.network.CloudflareKiller
import okhttp3.Interceptor
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlin.collections.component1
import kotlin.collections.component2

class TopCinemaProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val cloudflareKiller by lazy { CloudflareKiller() }

 val cfInterceptor: Interceptor get() = cloudflareKiller

 fun unpackJs(p: String, a: Int, c: Int, k: List<String>): String {
        val digits = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        fun intToBase(numInput: Int, base: Int): String {
            if (numInput == 0) return "0"
            var n = numInput
            val sb = StringBuilder()
            while (n > 0) {
                sb.append(digits[n % base])
                n /= base
            }
            return sb.reverse().toString()
        }

        val mapping = mutableMapOf<String, String>()
        for (i in 0 until c) {
            val key = intToBase(i, a)
            val value = k.getOrNull(i)
            if (!value.isNullOrBlank()) mapping[key] = value
        }

        return Regex("([0-9A-Za-z]+)").replace(p) { m -> mapping[m.value] ?: m.value }
    }

 fun unwrapPlayUrl(url: String): String {
    return try {
        if (url.contains("play.php?to=")) {
            var decoded = java.net.URLDecoder.decode(url.substringAfter("play.php?to="), "UTF-8").trim()
            if (decoded.contains("https://") && decoded.indexOf("https://") != decoded.lastIndexOf("https://")) {
                decoded = decoded.substring(decoded.lastIndexOf("https://"))
            }
            if (decoded.startsWith("http")) decoded else "https:${decoded.trimStart(':')}"
        } else url
    } catch (e: Exception) { url }
}

 fun getBaseUrl(url: String): String {
        return try {
            val uri = URI(url)
            "${uri.scheme}://${uri.authority}"
        } catch (e: Exception) {
            mainUrl // في حال حدوث خطأ، نعود للرابط الأساسي
        }
    }

 fun getDynamicHeaders(referer: String): Map<String, String> {
        return mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Mobile Safari/537.36",
            "Accept-Language" to "ar-EG,ar;q=0.9,en-US;q=0.8,en;q=0.7",
            "Referer" to referer
        )
    }

 fun getDynamicPostHeaders(referer: String): Map<String, String> {
        return getDynamicHeaders(referer).plus(
            mapOf(
                "X-Requested-With" to "XMLHttpRequest",
                "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                "Accept" to "*/*"
            )
        )
    }

 suspend fun extractVidtube(url: String, currentBaseUrl: String, callback: (ExtractorLink) -> Unit) {
        try {
            val uri = URI(url)
            val hostBase = "${uri.scheme}://${uri.host}"

            val response = app.get(url, headers = getDynamicHeaders(currentBaseUrl), referer = currentBaseUrl)
            val html = response.text
            val document = response.document
            val downloadButtons = document.select("a[href*='/d/']")
            if (downloadButtons.isNotEmpty()) {
                downloadButtons.amap { btn ->
                    val href = btn.attr("href")
                    val fullDownloadUrl = if (href.startsWith("http")) href else "$hostBase$href"
                    val qualityText = btn.selectFirst("b")?.text()?.trim() ?: "Direct"

                    try {
                        val dlDoc = app.get(
                            fullDownloadUrl,
                            headers = getDynamicHeaders(url),
                            referer = url,
                            interceptor = cfInterceptor
                        )
                        val finalDirectUrl = dlDoc.document.selectFirst("a.btn-primary, a[href*='download'], a[href*='.mp4'], a[href*='.m3u8']")?.attr("href")
                            ?: dlDoc.url

                        if (finalDirectUrl.isNotBlank() && (finalDirectUrl.startsWith("http") || finalDirectUrl.contains(".mp4"))) {
                            val cleanDirectUrl = finalDirectUrl.replace(Regex("""[&?]referer=.*"""), "")
                            callback(newExtractorLink(
                                source = name,
                                name = "Vidtube - $qualityText",
                                url = cleanDirectUrl
                            ) {
                                this.referer = "$hostBase/"
                                this.quality = getQualityFromName(qualityText)
                            })
                        }
                    } catch (e: Exception) {
                    }
                }
                return
            }
            val packerRegex = Regex(
                """eval\(function\(p,a,c,k,e,d\)\{.*?\}\(\s*(['"])(.*?)\1\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(['"])(.*?)\5\.split""",
                setOf(RegexOption.DOT_MATCHES_ALL)
            )
            var pRaw: String? = null
            var a = 0
            var c = 0
            var kList: List<String> = emptyList()

            val match = packerRegex.find(html)
            if (match != null) {
                try {
                    pRaw = match.groupValues[2]
                    a = match.groupValues[3].toInt()
                    c = match.groupValues[4].toInt()
                    val kStr = match.groupValues[6]
                    kList = if (kStr.isEmpty()) emptyList() else kStr.split("|")
                } catch (e: Exception) {
                }
            }

            if (pRaw == null) {
                return
            }

            val p = pRaw.replace("\\'", "'")
            val safeA = if (a <= 0) 62 else minOf(a, 62)
            val safeC = if (c <= 0) kList.size.coerceAtLeast(0) else c

            val unpacked = try {
                unpackJs(p, safeA, safeC, kList)
            } catch (e: Exception) {
                ""
            }

            val fileRegex = Regex("""file\s*:\s*"(https?://[^"]+)"""")
            val labelRegex = Regex("""label\s*:\s*"([^"]+)"""")

            val files = fileRegex.findAll(unpacked).map { it.groupValues[1] }.toList()
            val labels = labelRegex.findAll(unpacked).map { it.groupValues[1] }.toList()

            files.forEachIndexed { index, fileUrl ->
                val label = labels.getOrNull(index) ?: "Auto"
                try {
                    val cleanFileUrl = fileUrl.replace(Regex("""[&?]referer=.*"""), "")
                    callback(newExtractorLink(
                        source = name,
                        name = "Vidtube - $label",
                        url = cleanFileUrl
                    ) {
                        this.referer = "$hostBase/"
                        this.quality = getQualityFromName(label)
                    })
                } catch (e: Exception) {
                }
            }
        } catch (e: Exception) {
        }
    }

suspend fun loadLinks(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        val extractedLinks = ConcurrentHashMap<String, String>()

        data.split("||").filter { it.isNotBlank() }.amap { rawUrl ->
            try {
                if (rawUrl.contains("/watch/")) {
                    val response = app.get(
                        rawUrl,
                        headers = getDynamicHeaders(mainUrl),
                        interceptor = cfInterceptor
                    )
                    val finalWatchUrl = response.url
                    val finalBaseUrl = getBaseUrl(finalWatchUrl)
                    val watchDoc = response.document

                    watchDoc.selectFirst(".player--iframe iframe")?.attr("src")?.let {
                        extractedLinks[it] = finalWatchUrl
                    }

                    watchDoc.select(".watch--servers--list li.server--item").amap { server ->
                        val ajaxUrl =
                            "$finalBaseUrl/wp-content/themes/movies2023/Ajaxat/Single/Server.php"
                        val res = app.post(
                            ajaxUrl,
                            data = mapOf(
                                "id" to server.attr("data-id"),
                                "i" to server.attr("data-server")
                            ),
                            headers = getDynamicPostHeaders(finalWatchUrl),
                            interceptor = cfInterceptor
                        ).text

                        Jsoup.parse(res).selectFirst("iframe")?.attr("src")?.let {
                            extractedLinks[it] = finalWatchUrl
                        }
                    }
                } else if (rawUrl.contains("/download/")) {
                    val response = app.get(
                        rawUrl,
                        headers = getDynamicHeaders(mainUrl),
                        interceptor = cfInterceptor
                    )
                    val finalDownloadUrl = response.url
                    response.document.select("a.downloadsLink").forEach { a ->
                        val href = a.attr("href")
                        if (href.isNotBlank()) {
                            extractedLinks[href] = finalDownloadUrl
                        }
                    }
                } else {
                    extractedLinks[rawUrl] = getBaseUrl(rawUrl)
                }
            } catch (e: Exception) {
            }
        }

        extractedLinks.entries.toList().amap { (rawLink, referer) ->
            val finalLink = unwrapPlayUrl(rawLink)
            val baseUrlForExtractor = getBaseUrl(referer)

            if (finalLink.contains("vidtube", ignoreCase = true)) {
                extractVidtube(finalLink, baseUrlForExtractor, callback)
            } else {
                loadExtractor(finalLink, referer, subtitleCallback, callback)
            }
        }

        return true
    }
}
