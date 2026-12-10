@file:Suppress("DEPRECATION", "DEPRECATION_ERROR", "NewApi")

package com.moviro.lib.topcima

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.requestCreator
import okhttp3.Interceptor
import org.jsoup.Jsoup
import java.net.URI

class TopcimaPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    private val cloudflareKiller by lazy { CloudflareKiller() }

    val cfInterceptor: Interceptor get() = cloudflareKiller

    private val mobileUa =
        "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    fun standardHeaders(referer: String = "$mainUrl/") = mapOf(
        "User-Agent" to mobileUa,
        "Accept-Language" to "ar-EG,ar;q=0.9,en-US;q=0.8,en;q=0.7",
        "Referer" to referer,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    fun postHeaders(referer: String = "$mainUrl/") = standardHeaders(referer) + mapOf(
        "X-Requested-With" to "XMLHttpRequest",
        "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
        "Accept" to "*/*"
    )

    // ─── Safe URL helpers (mirrors StarDima pattern) ───────────────────────

    private fun isImageAsset(url: String) =
        url.contains(".svg", true) || url.contains(".png", true) ||
            url.contains(".jpg", true) || url.contains(".jpeg", true) ||
            url.contains(".webp", true) || url.contains(".gif", true)

    private fun isPlayableCandidate(url: String): Boolean {
        if (!url.startsWith("http")) return false
        if (isImageAsset(url)) return false
        return url.contains(".m3u8", true) || url.contains(".mp4", true)
    }

    private fun isExtractorHost(url: String): Boolean {
        if (!url.startsWith("http")) return false
        return Regex(
            """https?://(?:www\.)?(?:lulustream|uqload|krakenfiles|streamhg|earnvids|goodstream|darkibox|streamwish|vidhide|filelions|doodstream|streamtape|mixdrop|upstream|voe|strema\.top|vidtube|akwam|akamaized|cloudfront|yodbox|shahid4u)[^/\s]*""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(url)
    }

    private fun isLikelyEmbedUrl(url: String): Boolean {
        if (!url.startsWith("http")) return false
        if (isImageAsset(url)) return false
        val lowered = url.lowercase()
        return lowered.contains("/embed/") ||
            lowered.contains("/e/") ||
            lowered.contains("player") ||
            lowered.contains("/watch/") ||
            lowered.contains("/v/") ||
            lowered.contains("play.php")
    }

    private fun isSafeFallbackUrl(url: String): Boolean =
        isPlayableCandidate(url) || isExtractorHost(url) || isLikelyEmbedUrl(url)

    private fun getBaseUrl(url: String): String {
        return try {
            val uri = URI(url)
            "${uri.scheme}://${uri.authority}"
        } catch (_: Exception) {
            mainUrl
        }
    }

    // ─── HTTP helpers ──────────────────────────────────────────────────────

    private fun unpackJs(p: String, a: Int, c: Int, k: List<String>): String {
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

    private fun unwrapPlayUrl(url: String): String {
        return try {
            if (url.contains("play.php?to=")) {
                val decoded = java.net.URLDecoder.decode(url.substringAfter("play.php?to="), "UTF-8").trim()
                if (decoded.startsWith("http")) decoded else "https:${decoded.trimStart(':')}"
            } else url
        } catch (_: Exception) { url }
    }

    private suspend fun extractVidtube(
        url: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        try {

            val base = getBaseUrl(url)
            val response = app.get(
                url,
                headers = standardHeaders(referer),
                referer = referer,
                interceptor = cfInterceptor
            ).text

            var pRaw: String? = null
            var a = 0
            var c = 0
            var kList: List<String> = emptyList()

            val packerRegex = Regex(
                """eval\(function\(p,a,c,k,e,d\)\{.*?\}\(\s*(['"])(.*?)\1\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(['"])(.*?)\5\.split""",
                setOf(RegexOption.DOT_MATCHES_ALL)
            )
            val match = packerRegex.find(response)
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
                try {
                    val evalStart = response.indexOf("eval(function(p,a,c,k,e,d)")
                    if (evalStart >= 0) {
                        val sub = response.substring(evalStart)
                        val lastSplitIdx = sub.lastIndexOf(".split('|')")
                        if (lastSplitIdx > 0) {
                            val beforeSplit = sub.substring(0, lastSplitIdx)
                            val quoteIdx = beforeSplit.lastIndexOf("'")
                            val quoteIdx2 = beforeSplit.lastIndexOf("\"")
                            val idx = maxOf(quoteIdx, quoteIdx2)
                            if (idx >= 0) {
                                val kStr = beforeSplit.substring(idx + 1).trim()
                                kList = if (kStr.isBlank()) emptyList() else kStr.split("|")
                            }

                            val tail = sub.substring(0, lastSplitIdx)
                            val nums = Regex("""\(\s*(['"']).*?['"']\s*,\s*(\d+)\s*,\s*(\d+)\s*,""", RegexOption.DOT_MATCHES_ALL).find(tail)
                            if (nums != null) {
                                a = nums.groupValues[2].toIntOrNull() ?: a
                                c = nums.groupValues[3].toIntOrNull() ?: c
                            }

                            val pCandidateMatch = Regex("""\(\s*(['"])(.*?)\1\s*,\s*$a\s*,\s*$c""", RegexOption.DOT_MATCHES_ALL).find(sub)
                            if (pCandidateMatch != null) {
                                pRaw = pCandidateMatch.groupValues[2]
                            }
                        }
                    }
                } catch (e: Exception) {

                }
            }

            // Fast path: look for m3u8 URLs directly in the page even before unpacking
            found = extractDirectStreams(response, url, base, callback) || found

            if (pRaw != null) {
                val p = pRaw.replace("\\'", "'")
                val safeA = if (a <= 0) 62 else minOf(a, 62)
                val safeC = if (c <= 0) kList.size.coerceAtLeast(0) else c

                val unpacked = try {
                    unpackJs(p, safeA, safeC, kList)
                } catch (e: Exception) {

                    ""
                }

                found = extractDirectStreams(unpacked, url, base, callback) || found

                val fileRegex = Regex("""file\s*:\s*"(https?://[^"]+)"""")
                val labelRegex = Regex("""label\s*:\s*"([^"]+)"""")
                val files = fileRegex.findAll(unpacked).map { it.groupValues[1] }.toList()
                val labels = labelRegex.findAll(unpacked).map { it.groupValues[1] }.toList()

                files.forEachIndexed { index, fileUrl ->
                    val label = labels.getOrNull(index) ?: "Auto"
                    try {
                        if (fileUrl.contains(".m3u8", true)) {
                            M3u8Helper.generateM3u8(
                                source = name,
                                streamUrl = fileUrl,
                                referer = url,
                                name = "Vidtube - $label"
                            ).forEach { callback(it) }
                        } else {
                            callback(newExtractorLink(
                                source = name,
                                name = "Vidtube - $label",
                                url = fileUrl,
                                type = ExtractorLinkType.VIDEO
                            ) {
                                this.referer = url
                                this.quality = getQualityFromName(label)
                                this.headers = standardHeaders(url)
                            })
                        }
                        found = true

                    } catch (e: Exception) {

                    }
                }
            }
        } catch (e: Exception) {

            logError(e)
        }
        return found
    }

    private suspend fun extractDirectStreams(
        html: String,
        pageUrl: String,
        baseUrl: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        try {
            val m3u8Regex = Regex("""https?://[^\s"'\\]+\.m3u8[^\s"'\\]*""", RegexOption.IGNORE_CASE)
            for (m in m3u8Regex.findAll(html)) {
                val url = m.value.trim()
                if (!url.startsWith("http")) continue
                try {
                    M3u8Helper.generateM3u8(name, url, baseUrl).forEach {
                        callback(it)
                        found = true
                    }
                } catch (_: Exception) {}
            }
            val mp4Regex = Regex("""https?://[^\s"'\\]+\.mp4[^\s"'\\]*""", RegexOption.IGNORE_CASE)
            for (m in mp4Regex.findAll(html)) {
                val url = m.value.trim()
                if (!url.startsWith("http") || isImageAsset(url)) continue
                try {
                    callback(newExtractorLink(
                        source = name,
                        name = "$name MP4",
                        url = url,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = pageUrl
                        this.quality = Qualities.Unknown.value
                        this.headers = standardHeaders(pageUrl)
                    })
                    found = true
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
        return found
    }

    // WebView fallback for hosts that need a JS environment (fixes the "works only after browser warmup" issue)

    private suspend fun resolveWithWebView(
        iframeUrl: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {

            try {
                app.get(
                    iframeUrl,
                    referer = referer,
                    interceptor = cfInterceptor,
                    headers = standardHeaders(referer)
                )
            } catch (_: Exception) {}

            val resolver = WebViewResolver(
                interceptUrl = Regex("""\.m3u8|\.mp4"""),
                script = """
                    (function() {
                        try {
                            ['.play-button','.btn-play','.vjs-big-play-button','.jw-icon-display','button[class*=play]','.plyr__play-large']
                                .forEach(function(s){var e=document.querySelector(s);if(e){try{e.click();}catch(_){}}});
                            var vids = document.querySelectorAll('video source, video');
                            vids.forEach(function(v){ try{ var s = v.src || v.getAttribute('src'); if(s){} }catch(_){} });
                            var ifs = document.querySelectorAll('iframe');
                            ifs.forEach(function(f){ try{ var s = f.src; if(s && s.indexOf('http')===0){ window.location.href = s; } }catch(_){} });
                        } catch(_) {}
                    })();
                """.trimIndent()
            )

            val videoUrl = resolver.resolveUsingWebView(
                requestCreator(
                    "GET",
                    iframeUrl,
                    referer = referer,
                    headers = standardHeaders(referer)
                )
            ).first?.url?.toString()

            if (!videoUrl.isNullOrBlank()) {

                if (videoUrl.contains(".m3u8", true)) {
                    M3u8Helper.generateM3u8(name, videoUrl, referer).forEach {
                        callback(it)
                    }
                    true
                } else if (videoUrl.contains(".mp4", true)) {
                    callback(newExtractorLink(
                        source = name,
                        name = "$name WebView",
                        url = videoUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = referer
                        this.quality = Qualities.Unknown.value
                        this.headers = standardHeaders(referer)
                    })
                    true
                } else false
            } else false
        } catch (t: Throwable) {

            false
        }
    }

    // loadLinks — WebView-first approach (Cloudflare-safe)

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        // data format: "episodeUrl/watch/||episodeUrl/download/"
        // Primary: the /watch/ URL
        val watchUrl = data.split("||").firstOrNull { it.contains("/watch/") }
            ?: data.split("||").firstOrNull { it.startsWith("http") }
            ?: return false

        val epBase = watchUrl.substringBeforeLast("/watch/")
        val referer = "$epBase/"
        var foundAny = false

        // ── Step 1: WebViewResolver intercepts the video stream directly ──────
        try {

            val resolver = WebViewResolver(
                interceptUrl = Regex("""\.m3u8|\.mp4|/playlist|/index\.m3u8""", RegexOption.IGNORE_CASE),
                additionalUrls = listOf(Regex("""https?://.*\.(m3u8|mp4).*""", RegexOption.IGNORE_CASE))
            )
            val (videoRequest, _) = resolver.resolveUsingWebView(
                requestCreator("GET", watchUrl, referer = referer, headers = standardHeaders(referer))
            )
            val videoUrl = videoRequest?.url?.toString()
            if (!videoUrl.isNullOrBlank()) {

                if (videoUrl.contains(".m3u8", true)) {
                    M3u8Helper.generateM3u8(name, videoUrl, referer).forEach {
                        callback(it); foundAny = true
                    }
                } else {
                    callback(newExtractorLink(source = name, name = "$name WebView", url = videoUrl,
                        type = ExtractorLinkType.VIDEO) {
                        this.referer = referer
                        this.quality = Qualities.Unknown.value
                        this.headers = standardHeaders(referer)
                    })
                    foundAny = true
                }
            }
        } catch (e: Exception) {

        }

        // ── Step 2: HTTP fallback — try CloudflareKiller + scrape iframes ─────
        if (!foundAny) {
            try {

                val response = app.get(
                    watchUrl,
                    referer = referer,
                    headers = standardHeaders(referer),
                    interceptor = cfInterceptor
                )
                val finalUrl = response.url
                val baseUrl = getBaseUrl(finalUrl)
                val doc = response.document
                val html = response.text

                // Collect all embed candidates
                val embeds = linkedSetOf<String>()

                fun addEmbed(src: String) {
                    if (src.isBlank() || src.startsWith("javascript") || src.startsWith("#")) return
                    val abs = if (src.startsWith("http")) src else "$baseUrl$src"
                    if (abs.startsWith("http") && !isImageAsset(abs)) embeds.add(abs)
                }

                // Iframes
                doc.select("iframe[src]").forEach { addEmbed(it.attr("abs:src").ifBlank { it.attr("src") }) }

                // data-* attributes
                doc.select("[data-link],[data-embed],[data-src],[data-url]").forEach { el ->
                    listOf("data-link","data-embed","data-src","data-url").forEach { attr ->
                        val v = el.attr(attr).trim()
                        if (v.isNotBlank()) addEmbed(v)
                    }
                }

                // AJAX server buttons
                val serverItems = doc.select("li.server--item, li[data-id], [data-server]")
                if (serverItems.isNotEmpty()) {
                    val ajaxUrl = "$baseUrl/wp-content/themes/movies2023/Ajaxat/Single/Server.php"
                    serverItems.amap { server ->
                        val id  = server.attr("data-id").trim()
                        val idx = server.attr("data-server").ifBlank { server.attr("data-i") }.trim()
                        if (id.isBlank() && idx.isBlank()) return@amap
                        try {
                            val res = app.post(ajaxUrl,
                                data = mapOf("id" to id, "i" to idx),
                                referer = finalUrl,
                                headers = postHeaders(finalUrl),
                                interceptor = cfInterceptor
                            ).text
                            Jsoup.parse(res).select("iframe[src]").forEach {
                                addEmbed(it.attr("abs:src").ifBlank { it.attr("src") })
                            }
                            Regex("""https?://[^\s"'<>\\]+""").findAll(res).forEach { m ->
                                val u = m.value.trimEnd('\\', ')', '"', '\'')
                                if (isSafeFallbackUrl(u)) addEmbed(u)
                            }
                        } catch (_: Exception) {}
                    }
                }

                // Raw HTML scan for extractor hosts
                Regex("""https?://[^\s"'<>\\]+""").findAll(html).forEach { m ->
                    val u = m.value.trimEnd('\\', ')', '"', '\'')
                    if (isExtractorHost(u) || isPlayableCandidate(u)) addEmbed(u)
                }

                // Try each embed
                val tried = mutableSetOf<String>()
                embeds.toList().amap { rawEmbed ->
                    val link = unwrapPlayUrl(rawEmbed)
                    if (!tried.add(link)) return@amap
                    try {
                        var ok = when {
                            link.contains("vidtube", ignoreCase = true) ->
                                extractVidtube(link, finalUrl, callback)
                            else -> loadExtractor(link, finalUrl, subtitleCallback, callback)
                        }
                        if (!ok) {
                            try {
                                val iHtml = app.get(link, referer = finalUrl,
                                    headers = standardHeaders(finalUrl),
                                    interceptor = cfInterceptor).text
                                ok = extractDirectStreams(iHtml, link, baseUrl, callback)
                            } catch (_: Exception) {}
                        }
                        if (ok) foundAny = true
                    } catch (_: Exception) {}
                }
            } catch (e: Exception) {

            }
        }

        // ── Step 3: WebView iframe interceptor fallback ───────────────────────
        if (!foundAny) {
            foundAny = resolveWithWebView(watchUrl, referer, callback)
        }

        return foundAny
    }

}
