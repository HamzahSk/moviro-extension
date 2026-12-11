package com.moviro.lib.shahid4uplayback
import com.moviro.lib.arabichosts.*

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.Collections

class Shahid4uPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val logTag = "Shahid4uProvider"

 val cloudflareKiller by lazy { CloudflareKiller() }

 val cfInterceptor: Interceptor get() = cloudflareKiller

companion object {
         const val TRANSPARENT_PNG_DATA_URI =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR4nGMAAQAABQABDQottAAAAABJRU5ErkJggg=="
        val BG_URL_REGEX =
            Regex("""url\(\s*['"]?([^'")\s]+)['"]?\s*\)""", RegexOption.IGNORE_CASE)
        val STREAM_REGEX =
            Regex("""["'](https?:\\?/\\?/[^"'\s]+?\.(?:m3u8|mp4|mkv|mpd)[^"'\s]*)["']""")
    }

 fun encodeUri(url: String): String {
        return try {
            url.trim().toCharArray().joinToString("") { char ->
                when {
                    char == ' ' -> "%20"
                    char.code <= 127 -> char.toString()
                    else -> URLEncoder.encode(char.toString(), "UTF-8")
                }
            }
        } catch (e: Exception) {
            mainUrl
        }
    }

 fun makeAbsoluteUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val p = url.trim()
        return when {
            p.startsWith("http://", true) || p.startsWith("https://", true) -> p
            p.startsWith("//") -> "https:$p"
            p.startsWith("/") -> mainUrl.trimEnd('/') + p
            else -> mainUrl + p
        }
    }

 fun isHiddenOrTrapElement(el: Element): Boolean {
        if (el.hasAttr("data-honeytoken") || el.hasAttr("hidden")) return true
        if (el.attr("aria-hidden").equals("true", ignoreCase = true)) return true
        if (el.attr("tabindex").trim() == "-1") return true
        val style = el.attr("style").lowercase().replace(" ", "")
        return style.contains("display:none") ||
            style.contains("visibility:hidden") ||
            style.contains("opacity:0") ||
            el.hasClass("hidden") ||
            el.hasClass("d-none")
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = coroutineScope {
        try {
            val rawWatchUrl = data
                .replace("/film/", "/watch/")
                .replace("/episode/", "/watch/")
                .replace("/download/", "/watch/")
                .replace("/season/", "/watch/")
            val watchUrl = encodeUri(makeAbsoluteUrl(rawWatchUrl) ?: rawWatchUrl)

            val ua =
                "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Mobile Safari/537.36"
            val watchHeaders = mapOf(
                "User-Agent" to ua,
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Accept-Language" to "ar-IQ,ar;q=0.9,en-US;q=0.8,en;q=0.7",
                "Upgrade-Insecure-Requests" to "1",
                "sec-ch-ua" to "\"Chromium\";v=\"158\", \"Not.A/Brand\";v=\"24\", \"Google Chrome\";v=\"158\"",
                "sec-ch-ua-mobile" to "?1",
                "sec-ch-ua-platform" to "\"Android\""
            )

            val allSeenLinks = Collections.synchronizedSet(mutableSetOf<String>())
            val rawCandidates = Collections.synchronizedList(mutableListOf<Pair<String, String?>>())

            fun addCandidate(raw: String?, name: String?) {
                if (raw.isNullOrBlank()) return
                val cleanLink = raw.trim().replace("&amp;", "&")
                val normalized = makeAbsoluteUrl(cleanLink)?.trimEnd('/') ?: return
                if (normalized.startsWith("http") && !normalized.contains("cdn-cgi") && allSeenLinks.add(normalized)) {
                    rawCandidates.add(Pair(normalized, name))
                }
            }

            val watchResp = app.get(watchUrl, headers = watchHeaders, interceptor = cfInterceptor)
            val cookies = watchResp.cookies.toMutableMap()
            val refererUrl = encodeUri(watchResp.url.ifBlank { watchUrl })
            val html = watchResp.text
            val doc = watchResp.document

            val csrfToken = Regex("""csrfToken\s*=\s*["']([^"']+)["']""")
                .find(html)?.groupValues?.get(1)?.trim()
                ?: doc.selectFirst("meta[name=csrf-token]")?.attr("content")?.trim().orEmpty()
            val watchKey = Regex("""watchResolveKey\s*=\s*["']([^"']+)["']""")
                .find(html)?.groupValues?.get(1)?.trim().orEmpty()
            val resolvePath = Regex("""resolveUrl\s*=\s*["']([^"']+)["']""")
                .find(html)?.groupValues?.get(1)?.replace("\\/", "/")?.trim()
                ?: "/watch/resolve"
            val resolveEndpoint = makeAbsoluteUrl(resolvePath) ?: "${mainUrl.trimEnd('/')}/watch/resolve"

            val trapTokens = doc.select("[data-honeytoken][data-token]")
                .mapNotNull { it.attr("data-token").trim().takeIf(String::isNotEmpty) }
                .toHashSet()

            val servers = doc.select("#servers .items_container button.btn-server[data-token]")
                .ifEmpty { doc.select("#servers button.btn-server[data-token]") }
                .filter { btn ->
                    val tok = btn.attr("data-token").trim()
                    tok.isNotEmpty() && !trapTokens.contains(tok) && !isHiddenOrTrapElement(btn)
                }
                .map { it.text().trim().ifBlank { "Server" } to it.attr("data-token").trim() }
                .distinctBy { it.second }

            if (csrfToken.isNotEmpty() && watchKey.isNotEmpty() && servers.isNotEmpty()) {
                val uri = runCatching { URI(refererUrl) }.getOrNull()
                val origin = if (uri != null) "${uri.scheme}://${uri.authority}" else mainUrl.trimEnd('/')
                val postHeaders = mapOf(
                    "User-Agent" to ua,
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                    "X-CSRF-TOKEN" to csrfToken,
                    "X-Requested-With" to "XMLHttpRequest",
                    "X-FP-Event-ID" to "",
                    "Origin" to origin,
                    "Referer" to refererUrl,
                    "Sec-Fetch-Site" to "same-origin",
                    "Sec-Fetch-Mode" to "cors",
                    "Sec-Fetch-Dest" to "empty",
                    "sec-ch-ua" to "\"Chromium\";v=\"158\", \"Not.A/Brand\";v=\"24\", \"Google Chrome\";v=\"158\"",
                    "sec-ch-ua-mobile" to "?1",
                    "sec-ch-ua-platform" to "\"Android\""
                )

                val semResolve = Semaphore(4)
                servers.mapIndexed { idx, (sName, sTok) ->
                    async(Dispatchers.IO) {
                        semResolve.withPermit {
                            val elapsed = 2200 + (idx * 500)
                            val body = JSONObject().apply {
                                put("key", watchKey)
                                put("token", sTok)
                                put("human_signal", JSONObject().apply {
                                    put("version", 1)
                                    put("elapsed_ms", elapsed)
                                    put("visible_ms", elapsed)
                                    put("pointer", 3 + idx)
                                    put("click", 1 + idx)
                                    put("touch", 0)
                                    put("scroll", 1)
                                    put("key", 0)
                                })
                            }.toString()

                            val postRes = runCatching {
                                app.post(
                                    resolveEndpoint,
                                    headers = postHeaders,
                                    cookies = cookies,
                                    requestBody = body.toRequestBody("application/json; charset=utf-8".toMediaType()),
                                    interceptor = cfInterceptor
                                )
                            }.getOrNull() ?: return@withPermit

                            val json = runCatching { JSONObject(postRes.text) }.getOrNull() ?: return@withPermit
                            if (!json.optBoolean("ok", false)) return@withPermit

                            val mUrl = makeAbsoluteUrl(json.optString("url")) ?: return@withPermit
                            val mRes = runCatching {
                                app.get(
                                    mUrl,
                                    headers = watchHeaders + ("Referer" to refererUrl),
                                    cookies = cookies,
                                    allowRedirects = false,
                                    interceptor = cfInterceptor
                                )
                            }.getOrNull() ?: return@withPermit

                            if (mRes.code in 301..308) {
                                addCandidate(mRes.headers["Location"], sName)
                            } else {
                                val iframeSrc = mRes.document.select("iframe[src]")
                                    .map { it.absUrl("src").ifBlank { it.attr("src") } }
                                    .firstOrNull { it.isNotBlank() && !it.contains("cdn-cgi") }
                                addCandidate(iframeSrc ?: mUrl, sName)
                            }
                        }
                    }
                }.awaitAll()
            }

            val candidates = rawCandidates.toList()
            val semaphore = Semaphore(8)

            suspend fun prepareAndSendParallel(linkRaw: String, serverName: String?): Boolean {
                var targetUrl = linkRaw
                var linkEmitted = false

                val interceptedCallback: (ExtractorLink) -> Unit = { l ->
                    linkEmitted = true
                    callback(l)
                }

                try {
                    UniversalExtractor.extract(
                        url = targetUrl,
                        referer = refererUrl,
                        subtitleCallback = subtitleCallback,
                        callback = interceptedCallback,
                        serverName = serverName
                    )
                } catch (e: Exception) {}

                if (!linkEmitted) {
                    val finalUrl = try {
                        app.get(
                            targetUrl,
                            headers = mapOf("Referer" to refererUrl, "User-Agent" to ua),
                            timeout = 8,
                            allowRedirects = true
                        ).url
                    } catch (e: Exception) {
                        targetUrl
                    }

                    if (finalUrl != targetUrl) {
                        try {
                            UniversalExtractor.extract(
                                url = finalUrl,
                                referer = refererUrl,
                                subtitleCallback = subtitleCallback,
                                callback = interceptedCallback,
                                serverName = serverName
                            )
                        } catch (e: Exception) {}
                        targetUrl = finalUrl
                    }
                }

                if (!linkEmitted) {
                    try {
                        loadExtractor(targetUrl, refererUrl, subtitleCallback, interceptedCallback)
                    } catch (e: Exception) {}
                }

                if (!linkEmitted) {
                    try {
                        extractDirect(targetUrl, refererUrl, interceptedCallback)
                    } catch (e: Exception) {}
                }

                return linkEmitted
            }

            val results = candidates.map { pair ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        prepareAndSendParallel(pair.first, pair.second)
                    }
                }
            }.awaitAll()

            results.any { it }
        } catch (e: Exception) {
            false
        }
    }

 suspend fun extractDirect(
        pageUrl: String,
        referer: String,
        callback: (ExtractorLink) -> Unit,
        preloaded: String? = null
    ): Boolean {
        val requestHeaders = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            "Referer" to referer,
            "Origin" to originOf(referer)
        )

        val html = preloaded
            ?: runCatching { app.get(pageUrl, headers = requestHeaders).text }.getOrNull()
            ?: return false

        val nestedIframes = Regex("""<iframe[^>]+src=["']([^"']+)["']""").findAll(html)
            .map { it.groupValues[1] }
            .filter { it.startsWith("http") && !it.contains("google") && !it.contains("cdn-cgi") }
            .toList()

        for (innerUrl in nestedIframes) {
            if (loadExtractor(innerUrl, referer, {}, callback)) return true
        }

        val links = STREAM_REGEX.findAll(html)
            .map { it.groupValues[1].replace("\\/", "/") }
            .filter { it.startsWith("http") }
            .distinct()
            .toList()

        links.forEach { link ->
            val isM3u8 = link.contains(".m3u8")
            val host = getDomain(pageUrl)
            callback(
                newExtractorLink(
                    source = host,
                    name = "$host " + if (isM3u8) "HLS" else "MP4",
                    url = link,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = referer
                    this.quality = getQualityFromName(link)
                    this.headers = mapOf(
                        "Referer" to referer,
                        "Origin" to originOf(referer),
                        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                    )
                }
            )
        }
        return links.isNotEmpty()
    }

 fun getDomain(url: String): String =
        Regex("""https?://(?:www\.)?([^/]+)""").find(url)?.groupValues?.get(1) ?: name

 fun originOf(url: String): String =
        Regex("^(https?://[^/]+)").find(url)?.value ?: url
}
