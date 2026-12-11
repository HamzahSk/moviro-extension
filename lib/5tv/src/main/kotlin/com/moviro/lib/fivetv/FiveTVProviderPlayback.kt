package com.moviro.lib.fivetv

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.Qualities
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URL
import com.lagradost.cloudstream3.utils.*

class FiveTVProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val browserHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36",
        "Referer" to "$mainUrl/"
    )

 fun unescapeHtml(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("\\\"", "\"")
            .replace("\\'", "'")
    }

 fun unpackDeanEdwards(scriptText: String): String {
        try {
            var splitIdx = scriptText.lastIndexOf(".split('|')")
            if (splitIdx == -1) {
                splitIdx = scriptText.lastIndexOf(".split(\"|\")")
            }
            if (splitIdx == -1) return ""

            val sub = scriptText.substring(0, splitIdx)
            val paramsRegex = Regex(""",\s*(\d+)\s*,\s*(\d+)\s*,\s*['"]""")
            val matches = paramsRegex.findAll(sub).toList()
            if (matches.isEmpty()) return ""

            val lastMatch = matches.last()
            val a = lastMatch.groupValues[1].toIntOrNull() ?: return ""
            val c = lastMatch.groupValues[2].toIntOrNull() ?: return ""

            val kStr = sub.substring(lastMatch.range.last + 1)
            val k = kStr.split("|")

            val lastBrace = sub.lastIndexOf('}', lastMatch.range.first)
            if (lastBrace == -1) return ""

            var pStart = sub.indexOf('\'', lastBrace)
            if (pStart == -1 || pStart > lastMatch.range.first) {
                pStart = sub.indexOf('"', lastBrace)
            }
            if (pStart == -1) return ""

            val p = sub.substring(pStart + 1, lastMatch.range.first).trimEnd('\'', '"')

            fun getBaseNString(num: Int, base: Int): String {
                val chars = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
                if (num == 0) return "0"
                var n = num
                var res = ""
                while (n > 0) {
                    res = chars[n % base] + res
                    n /= base
                }
                return if (res.isEmpty()) "0" else res
            }

            val lookup = mutableMapOf<String, String>()
            for (i in 0 until c) {
                val key = getBaseNString(i, a)
                val value = if (i < k.size && k[i].isNotEmpty()) k[i] else key
                lookup[key] = value
            }

            val wordRegex = Regex("""\b\w+\b""")
            return wordRegex.replace(p) { matchResult ->
                val word = matchResult.value
                lookup[word] ?: word
            }
        } catch (_: Exception) {
            return ""
        }
    }

 fun cleanUrl(rawUrl: String): String {
        var clean = rawUrl.replace("\\/", "/")
        clean = unescapeHtml(clean)
        clean = clean.split("\"")[0].split("'")[0]
        clean = clean.split("<")[0].split(">")[0]
        clean = clean.split(",")[0].split("\\")[0]
        return clean.trim()
    }

 suspend fun verifyAndGetHeaders(videoUrl: String, domain: String): Map<String, String>? {
        val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

        val headersWithReferer = mapOf(
            "User-Agent" to userAgent,
            "Referer" to domain,
            "Origin" to domain.removeSuffix("/"),
            "Range" to "bytes=0-1"
        )

        val headersWithoutReferer = mapOf(
            "User-Agent" to userAgent,
            "Range" to "bytes=0-1"
        )

        try {
            val resNoRef = app.get(videoUrl, headers = headersWithoutReferer, timeout = 6)
            if (resNoRef.code in 200..299) {
                return emptyMap()
            }
        } catch (_: Exception) {}

        try {
            val resWithRef = app.get(videoUrl, headers = headersWithReferer, timeout = 6)
            if (resWithRef.code in 200..299) {
                return mapOf("Referer" to domain, "Origin" to domain.removeSuffix("/"))
            }
        } catch (_: Exception) {}

        if (videoUrl.contains(".m3u8")) {
            try {
                val resM3u8WithRef = app.get(videoUrl, headers = mapOf("Referer" to domain), timeout = 6)
                if (resM3u8WithRef.code in 200..299) return mapOf("Referer" to domain)
            } catch (_: Exception) {}

            try {
                val resM3u8NoRef = app.get(videoUrl, headers = emptyMap(), timeout = 6)
                if (resM3u8NoRef.code in 200..299) return emptyMap()
            } catch (_: Exception) {}
        }

        return null
    }

data class ServerTarget(
        val name: String,
        val url: String,
        val isDownload: Boolean,
        val serverId: String = ""
    )

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val pageRes = try {
            app.get(data, headers = browserHeaders)
        } catch (_: Exception) {
            return false
        }

        val document = pageRes.document
        val pageCookies = pageRes.cookies

        val pageUri = URL(data)
        val baseUrl = "${pageUri.protocol}://${pageUri.host}"

        val mediaSection = document.selectFirst("section.ftv-media-servers")
        val objectId = mediaSection?.attr("data-history-object-id")?.trim().orEmpty()
        val ajaxPath = mediaSection?.attr("data-history-ajax")?.trim().orEmpty()
            .ifEmpty { "/wp-admin/admin-ajax.php" }
        val ajaxUrl = if (ajaxPath.startsWith("http")) {
            ajaxPath
        } else {
            "$baseUrl${if (ajaxPath.startsWith("/")) "" else "/"}$ajaxPath"
        }

        val targets = mutableListOf<ServerTarget>()
        val seenKeys = mutableSetOf<String>()

        val iframeSrc = document.selectFirst(".ftv-player-iframe")?.attr("src")?.trim() ?: ""
        if (iframeSrc.isNotEmpty() && iframeSrc != "about:blank" && seenKeys.add(iframeSrc)) {
            targets.add(ServerTarget("Direct Player", iframeSrc, false))
        }

        document.select(".ftv-watch-tabs button.ftv-watch-tab").forEach { tab ->
            val u = tab.attr("data-server-url").trim()
            val serverId = tab.attr("data-server-id").trim()
            val name = tab.selectFirst("strong")?.text()?.trim() ?: "Stream"
            val key = serverId.ifEmpty { u }
            if ((u.isNotEmpty() || serverId.isNotEmpty()) && seenKeys.add(key)) {
                targets.add(ServerTarget(name, u, false, serverId))
            }
        }

        document.select(".ftv-download-list article.ftv-download-server a").forEach { link ->
            val u = link.attr("href").trim()
            val parentArticle = link.parents().firstOrNull { it.hasClass("ftv-download-server") }
            val name = parentArticle?.selectFirst("strong")?.text()?.trim() ?: "Download"
            if (u.isNotEmpty() && seenKeys.add(u)) {
                targets.add(ServerTarget(name, u, true))
            }
        }

        coroutineScope {
            targets.map { target ->
                async {
                    var serverUrl = target.url

                    if (!target.isDownload && objectId.isNotEmpty() && target.serverId.isNotEmpty()) {
                        try {
                            val ajaxRes = app.post(
                                url = ajaxUrl,
                                headers = mapOf(
                                    "User-Agent" to (browserHeaders["User-Agent"] ?: ""),
                                    "Origin" to baseUrl,
                                    "Referer" to data,
                                    "Accept" to "*/*"
                                ),
                                data = mapOf(
                                    "action" to "ftv_71_access_url",
                                    "object_id" to objectId,
                                    "server_id" to target.serverId,
                                    "server_type" to "watch"
                                ),
                                cookies = pageCookies,
                                timeout = 10
                            )
                            val json = JSONObject(ajaxRes.text)
                            if (json.optBoolean("success")) {
                                val signedUrl = json.optJSONObject("data")?.optString("url")?.trim().orEmpty()
                                if (signedUrl.isNotEmpty()) {
                                    serverUrl = signedUrl
                                }
                            }
                        } catch (_: Exception) {}
                    }

                    if (serverUrl.isEmpty()) return@async

                    if (serverUrl.contains("dsvplay.com")) {
                        serverUrl = serverUrl.replace("dsvplay.com", "playmogo.com")
                    }

                    try {
                        loadExtractor(serverUrl, data, subtitleCallback, callback)

                        val uri = URL(serverUrl)
                        val domain = "${uri.protocol}://${uri.host}/"

                        val res = app.get(
                            serverUrl,
                            headers = mapOf(
                                "Referer" to data,
                                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
                            ),
                            timeout = 10
                        )

                        if (res.code == 200) {
                            var content = unescapeHtml(res.text)

                            if (content.contains("eval(function(p,a,c,k")) {
                                val unpacked = unpackDeanEdwards(content)
                                if (unpacked.isNotEmpty()) {
                                    content += "\n" + unescapeHtml(unpacked)
                                }
                            }

                            val matchedUrls = mutableSetOf<String>()

                            val m3u8Regex = Regex("""(https?:[\\/]+[^\s"'<>]+\.m3u8[^\s"'<>]*)""", RegexOption.IGNORE_CASE)
                            m3u8Regex.findAll(content).forEach { m ->
                                matchedUrls.add(cleanUrl(m.groupValues[1]))
                            }

                            val r2Regex = Regex("""(https?:[\\/]+[^\s"'<>]+cloudflarestorage[^\s"'<>]*)""", RegexOption.IGNORE_CASE)
                            r2Regex.findAll(content).forEach { m ->
                                matchedUrls.add(cleanUrl(m.groupValues[1]))
                            }

                            val mediaRegex = Regex("""(https?:[\\/]+[^\s"'<>]+\.(?:mp4|mkv)[^\s"'<>]*)""", RegexOption.IGNORE_CASE)
                            mediaRegex.findAll(content).forEach { m ->
                                matchedUrls.add(cleanUrl(m.groupValues[1]))
                            }

                            val fileRegex = Regex("""["']?file["']?\s*:\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                            fileRegex.findAll(content).forEach { m ->
                                val f = m.groupValues[1]
                                if (f.startsWith("http")) {
                                    matchedUrls.add(cleanUrl(f))
                                }
                            }

                            if (target.isDownload) {
                                val doc = Jsoup.parse(res.text)
                                doc.select("a[href]").forEach { a ->
                                    val href = a.attr("href")
                                    if (href.contains(".mp4") || href.contains(".mkv") || href.contains(".m3u8")) {
                                        matchedUrls.add(cleanUrl(href))
                                    }
                                }
                            }

                            matchedUrls.forEach { videoUrl ->
                                if (videoUrl.length > 20 && videoUrl != serverUrl) {
                                    val workingHeaders = verifyAndGetHeaders(videoUrl, domain)

                                    if (workingHeaders != null) {
                                        callback(
                                            newExtractorLink(
                                                source = name,
                                                name = "[5TV] ${target.name}",
                                                url = videoUrl,
                                            ) {
                                                this.referer = workingHeaders["Referer"] ?: ""
                                                this.quality = Qualities.P1080.value
                                                this.headers = workingHeaders
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }.awaitAll()
        }

        return true
    }
}
