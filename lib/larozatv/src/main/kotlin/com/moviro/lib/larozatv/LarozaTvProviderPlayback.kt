package com.moviro.lib.larozatv
import com.moviro.lib.arabichosts.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class LarozaTvProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val defaultHeaders = mapOf(
        "Referer" to "$mainUrl/",
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    )

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val larozaReferer = "$mainUrl/"
            val doc = app.get(data, headers = defaultHeaders).document

            val allSeenLinks = java.util.Collections.synchronizedSet(mutableSetOf<String>())
            val rawCandidates = mutableListOf<Pair<String, String?>>()

            fun addCandidate(raw: String?, name: String?) {
                if (raw.isNullOrBlank()) return
                val cleanLink = raw.trim().replace("&amp;", "&")
                val normalized = fixUrlNull(cleanLink)?.trimEnd('/') ?: return
                if (normalized.startsWith("http") && allSeenLinks.add(normalized)) {
                    rawCandidates.add(Pair(normalized, name))
                }
            }
            doc.select(".WatchList li[data-embed-url]").forEach { li ->
                val serverName = li.selectFirst("strong, a, span")?.text()?.trim()
                    ?: "سيرفر ${li.attr("data-embed-id")}"
                addCandidate(li.attr("data-embed-url"), serverName)
            }
            val playLink = doc.selectFirst("a.xtgo[href], a[href*=play.php]")?.attr("href")
            if (!playLink.isNullOrBlank()) {
                fixUrlNull(playLink)?.let { fullPlayUrl ->
                    try {
                        val playDoc = app.get(fullPlayUrl, referer = larozaReferer, headers = defaultHeaders).document
                        playDoc.select(".WatchList li[data-embed-url]").forEach { li ->
                            val serverName = li.selectFirst("strong, a, span")?.text()?.trim()
                                ?: "سيرفر ${li.attr("data-embed-id")}"
                            addCandidate(li.attr("data-embed-url"), serverName)
                        }
                        playDoc.select("iframe[src]").forEach { frame ->
                            addCandidate(frame.attr("src"), "Iframe Play")
                        }
                    } catch (e: Exception) {}
                }
            }
            doc.select("#video-wrapper iframe[src], #Playerholder iframe[src], iframe[src]").forEach { frame ->
                val src = frame.attr("data-src").ifBlank { frame.attr("src") }
                addCandidate(src, "Iframe Main")
            }
            Regex("""embed_url\s*:\s*["']([^"']+)["']""").find(doc.html())?.let {
                val u = it.groupValues[1].replace("\\/", "/")
                addCandidate(u, "Embed JS")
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
                        referer = larozaReferer,
                        subtitleCallback = subtitleCallback,
                        callback = interceptedCallback,
                        serverName = serverName
                    )
                } catch (e: Exception) {}
                if (!linkEmitted) {
                    val finalUrl = try {
                        app.get(
                            targetUrl,
                            headers = mapOf(
                                "Referer" to larozaReferer,
                                "User-Agent" to defaultHeaders["User-Agent"]!!
                            ),
                            timeout = 8,
                            allowRedirects = true
                        ).url
                    } catch (e: Exception) { targetUrl }

                    if (finalUrl != targetUrl) {
                        try {
                            UniversalExtractor.extract(
                                url = finalUrl,
                                referer = larozaReferer,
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
                        loadExtractor(targetUrl, larozaReferer, subtitleCallback, interceptedCallback)
                    } catch (e: Exception) {}
                }
                if (!linkEmitted) {
                    try {
                        extractDirect(targetUrl, larozaReferer, interceptedCallback)
                    } catch (e: Exception) {}
                }

                return linkEmitted
            }
            coroutineScope {
                candidates.map { pair ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            prepareAndSendParallel(pair.first, pair.second)
                        }
                    }
                }.awaitAll()
            }

            candidates.isNotEmpty()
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
            "Origin" to referer.removeSuffix("/")
        )

        val html = preloaded
            ?: runCatching {
                app.get(pageUrl, headers = requestHeaders).text
            }.getOrNull() ?: return false
        val nestedIframes = Regex("""<iframe[^>]+src=["']([^"']+)["']""").findAll(html)
            .map { it.groupValues[1] }
            .filter { it.startsWith("http") && !it.contains("google") }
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
                        "Origin" to referer.removeSuffix("/"),
                        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                    )
                }
            )
        }
        return links.isNotEmpty()
    }

 fun getDomain(url: String): String {
        return Regex("""https?://(?:www\.)?([^/]+)""").find(url)?.groupValues?.get(1) ?: name
    }

companion object {
         val STREAM_REGEX =
            Regex("""["'](https?:\\?/\\?/[^"'\\s]+?\.(?:m3u8|mp4|mkv|mpd)[^"'\\s]*)["']""")
    }
}
