package com.moviro.lib.anime4up

import com.moviro.lib.arabicmega.ArabicMegaNzExtractor
import com.moviro.lib.arabichosts.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.nodes.Element
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URI
import com.lagradost.cloudstream3.utils.*

@Serializable
data class WatchMediaResponse(
    @SerialName("play") val play: String? = null
)
class Anime4upPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 var savedCookies: String? = null

 val cfMutex = Mutex()

 val userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"

 val megaRegex = Regex("""mega\.(?:nz|co\.nz)/""", RegexOption.IGNORE_CASE)

 fun log(tag: String, msg: String) {
    }

 fun buildHeaders(referer: String? = null, customHeaders: Map<String, String>? = null): Map<String, String> {
        val headers = mutableMapOf(
            "User-Agent" to userAgent,
            "Accept-Language" to "ar,en-US;q=0.9",
            "Upgrade-Insecure-Requests" to "1"
        )
        referer?.let { headers["Referer"] = it }
        savedCookies?.let { headers["Cookie"] = it }
        customHeaders?.let { headers.putAll(it) }
        return headers
    }

 suspend fun safeGet(
        url: String,
        referer: String? = null,
        customHeaders: Map<String, String>? = null
    ): com.lagradost.nicehttp.NiceResponse {
        var currentRequestUrl = url
        var headers = buildHeaders(referer, customHeaders)

        var res = app.get(currentRequestUrl, headers = headers, timeout = 30)
        if (res.code in listOf(403, 503, 429)) {
            cfMutex.withLock {
                val currentCookies = android.webkit.CookieManager.getInstance().getCookie(currentRequestUrl)
                if (currentCookies != null && currentCookies != savedCookies && currentCookies.contains("cf_clearance")) {
                    log("SAFE-GET", "تم حل كلاودفلير مسبقاً، استخدام الكوكيز الجاهزة.")
                    savedCookies = currentCookies
                } else {
                    log("SAFE-GET", "تم اكتشاف حماية (Code: ${res.code}). تشغيل صياد الكوكيز...")
                    val activity = CommonActivity.activity ?: com.lagradost.cloudstream3.CommonActivity.activity

                    if (activity != null) {
                        val solverResult = CloudflareSolver.solve(activity, currentRequestUrl, userAgent)

                        if (solverResult != null) {
                            if (!solverResult.cookies.isNullOrEmpty()) {
                                savedCookies = solverResult.cookies
                                log("SAFE-GET", "تم حفظ الكوكيز بنجاح.")
                            }
                            if (solverResult.finalUrl != currentRequestUrl) {
                                log("DOMAIN-UPDATE", "تم التوجيه إلى: ${solverResult.finalUrl}")
                                try {
                                    val newHost = java.net.URL(solverResult.finalUrl).host
                                    mainUrl = "https://$newHost"
                                } catch (e: Exception) {}
                                currentRequestUrl = solverResult.finalUrl
                            }
                        }
                    }
                }
            }
            headers = buildHeaders(referer, customHeaders)
            res = app.get(currentRequestUrl, headers = headers, timeout = 30)
        }

        return res
    }

@Serializable
    data class Share4maxMirror(@SerialName("link") val link: String?, @SerialName("driver") val driver: String?)

@Serializable
    data class Share4maxQuality(
        @SerialName("label") val label: String?,
        @SerialName("resolution") val resolution: String?,
        @SerialName("mirrors") val mirrors: List<Share4maxMirror>?
    )

@Serializable
    data class Share4maxStreamsData(@SerialName("data") val data: List<Share4maxQuality>?)

@Serializable
    data class Share4maxProps(@SerialName("streams") val streams: Share4maxStreamsData?)

@Serializable
    data class Share4maxInertiaResponse(@SerialName("props") val props: Share4maxProps?)

@Serializable
    data class Share4maxInitialPage(@SerialName("version") val version: String?)

 data class MirrorInfo(val url: String, val driver: String?, val quality: Int)

 suspend fun processMegabox(url: String, referer: String): List<MirrorInfo> {
        val out = mutableListOf<MirrorInfo>()
        try {
            val soup = safeGet(url, referer = referer).document
            val version = soup.selectFirst("script[data-page=app]")?.html()?.let {
                parseJson<Share4maxInitialPage>(it).version
            } ?: return emptyList()

            val inertiaHeaders = mapOf(
                "X-Inertia" to "true",
                "X-Inertia-Partial-Component" to "files/mirror/video",
                "X-Inertia-Partial-Data" to "streams",
                "X-Inertia-Version" to version,
                "X-Requested-With" to "XMLHttpRequest"
            )
            val json = parseJson<Share4maxInertiaResponse>(
                safeGet(url, referer = referer, customHeaders = inertiaHeaders).text
            )

            json.props?.streams?.data?.forEach { q ->
                val height = q.resolution?.substringAfter('x')?.toIntOrNull()
                    ?: Regex("""(\d{3,4})p""").find(q.label.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                val quality = height?.let { heightToQuality(it) } ?: Qualities.Unknown.value
                q.mirrors?.forEach { m ->
                    val link = m.link ?: return@forEach
                    out.add(MirrorInfo(if (link.startsWith("//")) "https:$link" else link, m.driver, quality))
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

 fun heightToQuality(h: Int): Int = when {
        h >= 2160 -> Qualities.P2160.value
        h >= 1440 -> Qualities.P1440.value
        h >= 1080 -> Qualities.P1080.value
        h >= 720 -> Qualities.P720.value
        h >= 480 -> Qualities.P480.value
        h >= 360 -> Qualities.P360.value
        else -> Qualities.P240.value
    }

 suspend fun processVnxPlayer(
        serverUrl: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val res = safeGet(serverUrl, referer = referer)
            val html = res.text

            val subRegex = Regex("""["']file["']\s*:\s*["']([^"']+\.vtt[^"']*)["']""")
            subRegex.findAll(html).forEach { match ->
                subtitleCallback.invoke(SubtitleFile(lang = "Arabic", url = match.groupValues[1]))
            }

            val streamRegex = Regex("""let\s+streamUrl\s*=\s*["']([^"']+)["']""")
            val streamUrl = streamRegex.find(html)?.groupValues?.get(1) ?: return false

            val playerOrigin = URI(serverUrl).let { "${it.scheme}://${it.host}" }
            val hlsHeaders = mapOf(
                "Referer" to "$playerOrigin/",
                "Origin" to playerOrigin,
                "User-Agent" to userAgent
            )

            val m3u8Text = runCatching {
                app.get(streamUrl, headers = hlsHeaders, timeout = 15).text
            }.getOrNull().orEmpty()

            var foundQualities = false
            if (m3u8Text.contains("#EXT-X-STREAM-INF")) {
                val lines = m3u8Text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                for (i in lines.indices) {
                    val line = lines[i]
                    if (!line.startsWith("#EXT-X-STREAM-INF")) continue
                    val next = lines.getOrNull(i + 1)?.takeIf { !it.startsWith("#") } ?: continue

                    val height = Regex("""RESOLUTION=\d+x(\d+)""").find(line)
                        ?.groupValues?.get(1)?.toIntOrNull()
                    val qualityUrl = if (next.startsWith("http")) next
                    else URI(streamUrl).resolve(next).toString()

                    foundQualities = true
                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = "$name (${height?.let { "${it}p" } ?: "Auto"})",
                            url = qualityUrl,
                            type = ExtractorLinkType.M3U8
                        ) {
                            this.referer = "$playerOrigin/"
                            this.quality = height?.let { heightToQuality(it) } ?: Qualities.Unknown.value
                            this.headers = hlsHeaders
                        }
                    )
                }
            }

            if (!foundQualities) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name (Auto)",
                        url = streamUrl,
                        type = ExtractorLinkType.M3U8
                    ) {
                        this.referer = "$playerOrigin/"
                        this.quality = Qualities.Unknown.value
                        this.headers = hlsHeaders
                    }
                )
            }
            true
        } catch (e: Exception) {
            false
        }
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val res = safeGet(data)
        val finalUrl = res.url
        val doc = res.document

        val uri = URI(finalUrl)
        val origin = "${uri.scheme}://${uri.host}"
        val endpoint = if (finalUrl.contains("?")) {
            "${finalUrl.substringBefore("?")}?a4sl_media=1"
        } else {
            "${finalUrl.trimEnd('/')}/?a4sl_media=1"
        }

        val episodeId = doc.selectFirst("#ep-comments")?.attr("data-ep")
            ?: Regex("""episodeId\s*=\s*(\d+)""").find(doc.html())?.groupValues?.get(1)

        val seenLinks = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val semaphore = Semaphore(8)
        suspend fun processSingleLink(
            targetUrl: String,
            serverName: String?,
            quality: Int = 0,
            customReferer: String? = null
        ) {
            if (targetUrl.isBlank() || !seenLinks.add(targetUrl)) return

            val effectiveReferer = customReferer ?: finalUrl

            val qCallback: (ExtractorLink) -> Unit = { link ->
                if (quality > 0 && link.quality <= 0) link.quality = quality
                if (customReferer != null && (link.referer.isNullOrBlank() || link.referer == finalUrl)) {
                    link.referer = customReferer
                }
                callback(link)
            }

            if (megaRegex.containsMatchIn(targetUrl)) {
                try {
                    ArabicMegaNzExtractor().getUrl(targetUrl, effectiveReferer, subtitleCallback, qCallback)
                } catch (e: Exception) {
                    log("MEGA", "Failed on $targetUrl: $e")
                }
                return
            }

            var linkEmitted = false
            val interceptedCallback: (ExtractorLink) -> Unit = { link ->
                linkEmitted = true
                qCallback(link)
            }

            try {
                UniversalExtractor.extract(targetUrl, effectiveReferer, subtitleCallback, interceptedCallback, serverName)
            } catch (e: Exception) {
                log("UNIVERSAL", "Failed on $targetUrl: $e")
            }

            if (!linkEmitted) {
                try {
                    val loaded = loadExtractor(targetUrl, effectiveReferer, subtitleCallback, interceptedCallback)
                    if (loaded) linkEmitted = true
                } catch (e: Exception) {}
            }

            if (!linkEmitted) {
                try {
                    processVnxPlayer(targetUrl, effectiveReferer, subtitleCallback, callback)
                } catch (e: Exception) {}
            }
        }

        supervisorScope {
            val watchTasks = doc.select("ul#episode-servers li[data-watch]").map { li ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        try {
                            val rawWatch = li.attr("data-watch").trim()
                            val serverName = li.selectFirst(".watch-server-name")?.text()?.trim()
                            var serverUrl: String? = null

                            if (rawWatch.startsWith("http://") || rawWatch.startsWith("https://")) {
                                serverUrl = rawWatch
                            } else if (rawWatch.isNotEmpty() && episodeId != null) {
                                val apiHeaders = mapOf(
                                    "Origin" to origin,
                                    "Referer" to finalUrl,
                                    "Accept" to "application/json",
                                    "Content-Type" to "application/x-www-form-urlencoded;charset=UTF-8",
                                    "X-Requested-With" to "XMLHttpRequest",
                                    "User-Agent" to userAgent
                                )

                                val apiRes = app.post(
                                    endpoint,
                                    headers = apiHeaders,
                                    data = mapOf(
                                        "ep" to episodeId,
                                        "kind" to "watch",
                                        "id" to rawWatch
                                    )
                                ).parsedSafe<WatchMediaResponse>()

                                serverUrl = apiRes?.play
                            }

                            if (!serverUrl.isNullOrBlank()) {
                                if (serverUrl.contains("share4max") || serverUrl.contains("megamax")) {
                                    processMegabox(serverUrl, finalUrl).forEach { m ->
                                        processSingleLink(
                                            targetUrl = m.url,
                                            serverName = m.driver ?: serverName,
                                            quality = m.quality,
                                            customReferer = serverUrl // <-- استخدام رابط megamax كـ Referer
                                        )
                                    }
                                } else {
                                    processSingleLink(serverUrl, serverName)
                                }
                            }
                        } catch (e: Exception) {
                        }
                    }
                }
            }

            val downloadTasks = doc.select("div.download-list table.table tbody tr").map { tr ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        try {
                            val downloadLink = tr.selectFirst("td.td-link a")?.attr("href")
                            val serverName = tr.selectFirst("td.td-server .server-name")?.text()?.trim()

                            if (!downloadLink.isNullOrBlank() && downloadLink.startsWith("http")) {
                                processSingleLink(downloadLink, serverName)
                            }
                        } catch (e: Exception) {}
                    }
                }
            }

            (watchTasks + downloadTasks).awaitAll()
        }

        return true
    }
}
