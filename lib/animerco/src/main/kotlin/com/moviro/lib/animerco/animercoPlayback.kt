package com.moviro.lib.animerco

import com.moviro.lib.arabichosts.MailruExtractor
import com.moviro.lib.arabichosts.ArabicVideaExtractor as VideaExtractor

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.mvvm.suspendSafeApiCall
import org.jsoup.nodes.Element
import kotlinx.coroutines.launch
import android.util.Log
import android.util.Base64
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import kotlin.collections.set
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import java.net.URI

class animercoPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
@Volatile
     var resolvedMainUrl: String? = null

 suspend fun resolveMainUrl(): String {
        resolvedMainUrl?.let { return it }

        val resp = app.get(
            "https://gat.animercoPlayback.org",
            interceptor = interceptor,
            allowRedirects = true
        )
        val finalUrl = resp.url.trimEnd('/')

        resolvedMainUrl = finalUrl
        mainUrl = finalUrl

        return finalUrl
    }

 val interceptor = CloudflareKiller()

data class PlayerAjaxResponse(
        @JsonProperty("embed_url") val embedUrl: String?,
        @JsonProperty("type") val type: String?
    )

 fun ensureHttpsRaw(link: String?, base: String? = null): String? {
        if (link.isNullOrBlank()) return null
        val s = link.trim()
        return when {
            s.startsWith("https://") -> s
            s.startsWith("//") -> "https:$s"
            s.startsWith("http://") -> "https://" + s.removePrefix("http://")
            base != null && s.startsWith("/") -> (base.trimEnd('/') + s)
            Regex("""^[\w\-]+\.[\w\-.]+""").containsMatchIn(s) -> "https://$s"
            else -> s
        }
    }

@Serializable
    data class Share4maxMirror(
        @SerialName("link") val link: String?,
        @SerialName("driver") val driver: String?
    )

@Serializable
    data class Share4maxQuality(
        @SerialName("label") val label: String?,
        @SerialName("mirrors") val mirrors: List<animercoPlayback.Share4maxMirror>?
    )

@Serializable
    data class Share4maxStreamsData(
        @SerialName("data") val data: List<Share4maxQuality>?
    )

@Serializable
    data class Share4maxProps(
        @SerialName("streams") val streams: Share4maxStreamsData?
    )

@Serializable
    data class Share4maxInertiaResponse(
        @SerialName("props") val props: Share4maxProps?
    )

@Serializable
    data class Share4maxInitialPage(
        @SerialName("version") val version: String?
    )

 suspend fun processMegabox(url: String, referer: String): List<String> {
            val extractedIframes = mutableListOf<String>()

            try {
                val targetUrl = url
                val initialResponse = app.get(targetUrl, referer = referer)
                val soup = initialResponse.document
                val version = soup.selectFirst("script[data-page=app]")?.html()?.let {
                    parseJson<Share4maxInitialPage>(it).version
                }

                if (version == null) return emptyList()
                val inertiaHeaders = mapOf(
                    "X-Inertia" to "true",
                    "X-Inertia-Partial-Component" to "files/mirror/video",
                    "X-Inertia-Partial-Data" to "streams",
                    "X-Inertia-Version" to version,
                    "X-Requested-With" to "XMLHttpRequest"
                )

                val streamResponse = app.get(targetUrl, headers = inertiaHeaders, referer = referer)
                val streamJson = parseJson<Share4maxInertiaResponse>(streamResponse.text)
                streamJson.props?.streams?.data?.forEach { qualityLevel ->
                    qualityLevel.mirrors?.forEach { mirror ->
                        mirror.link?.let { link ->
                            val finalUrl = if (link.startsWith("//")) "https:$link" else link
                            extractedIframes.add(finalUrl)
                        }
                    }
                }
            } catch (e: Exception) {
            }

            return extractedIframes
        }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val TAG = "AnimercoLinks"
        val base = resolveMainUrl()
        val ajaxUrl = "$base/wp-admin/admin-ajax.php"
        val BASE_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Mobile Safari/537.36",
            "Accept" to "text/html, application/xhtml+xml",
            "Referer" to mainUrl
        )
        fun ensureHttpsRaw(link: String?, base: String? = null): String? {
            if (link.isNullOrBlank()) return link
            val s = link.trim()
            return when {
                s.startsWith("https://") -> s
                s.startsWith("//") -> "https:$s"
                s.startsWith("http://") -> "https://" + s.removePrefix("http://")
                base != null && s.startsWith("/") -> (mainUrl.trimEnd('/') + s)
                Regex("""^[\w\-]+\.[\w\-.]+""").containsMatchIn(s) -> "https://$s"
                else -> s
            }
        }

        fun extractIframeSrc(text: String?): String? {
            if (text.isNullOrBlank()) return null
            val m = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(text)
            return m?.groupValues?.get(1)?.trim()
        }

        suspend fun fetchPlayerPageAndExtract(sessionReferer: String?, url: String?): String? {
            if (url.isNullOrBlank()) return null
            return try {
                val headers = mapOf("Referer" to (sessionReferer ?: data), "User-Agent" to BASE_HEADERS["User-Agent"]!!)
                val resp = runCatching { app.get(url, interceptor = interceptor, headers = headers) }.getOrNull()
                val html = resp?.text ?: ""
                val iframe = extractIframeSrc(html)
                if (!iframe.isNullOrBlank()) {
                    ensureHttpsRaw(iframe, url)
                } else {
                    val m = Regex("""https?://[^\s"']+\.(m3u8|mp4)(?:\?[^\s"']*)?""", RegexOption.IGNORE_CASE).find(html)
                    m?.value
                }
            } catch (e: Exception) {
                null
            }
        }

        try {
            val pageResp = app.get(data, interceptor = interceptor)
            val doc = pageResp.document
            val scriptTag = doc.selectFirst("script#dt_main_ajax-js-extra")
            val scriptData = scriptTag?.data() ?: doc.html()
            val nonceMatch = Regex(""""nonce"\s*:\s*"([a-f0-9]+)"""", RegexOption.IGNORE_CASE).find(scriptData)
            val globalNonce = nonceMatch?.groupValues?.get(1) ?: ""
            val serverButtons = doc.select("ul.server-list li a.option")
            if (serverButtons.isEmpty()) {
                return true
            }

            data class Btn(val name: String, val post: String, val nume: String, val type: String, val security: String)
            val btns = mutableListOf<Btn>()
            for (b in serverButtons) {
                val postId = b.attr("data-post").ifBlank { "" }
                val nume = b.attr("data-nume").ifBlank { "" }
                val dtype = b.attr("data-type").ifBlank { "" }
                val sname = b.selectFirst("span.server")?.text()?.trim() ?: b.text().trim().ifBlank { "server" }
                val securityNonce = b.attr("data-nonce").ifBlank { globalNonce }
                if (postId.isBlank() || nume.isBlank() || dtype.isBlank()) continue
                btns.add(Btn(sname, postId, nume, dtype, securityNonce))
            }
            val linkChannel = kotlinx.coroutines.channels.Channel<ExtractorLink>(kotlinx.coroutines.channels.Channel.UNLIMITED)
            val consumer = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                for (link in linkChannel) {
                    try { callback.invoke(link) } catch (e: Exception) { Unit }
                }
            }
            val maxConcurrent = kotlin.math.min(12, kotlin.math.max(4, btns.size))
            val sem = kotlinx.coroutines.sync.Semaphore(maxConcurrent)
            val jobs = btns.map { btn ->
                kotlinx.coroutines.GlobalScope.async(kotlinx.coroutines.Dispatchers.IO) {
                    sem.withPermit {
                        try {
                            val ajaxHeaders = mutableMapOf<String, String>(
                                "User-Agent" to (BASE_HEADERS["User-Agent"] ?: ""),
                                "Referer" to data,
                                "Accept" to "application/json, text/javascript, */*; q=0.01",
                                "X-Requested-With" to "XMLHttpRequest"
                            )

                            val payload = mutableMapOf(
                                "action" to "player_ajax",
                                "post" to btn.post,
                                "nume" to btn.nume,
                                "type" to btn.type
                            )
                            if (btn.security.isNotBlank()) payload["security"] = btn.security
                            if (globalNonce.isNotBlank()) payload["nonce"] = globalNonce
                            val ajaxResp = runCatching {
                                app.post(ajaxUrl, data = payload, referer = data, headers = ajaxHeaders)
                            }.getOrNull()
                            val txt = ajaxResp?.text ?: ""
                            var embedRaw: String? = null
                            runCatching {
                                val parsed = parseJson<PlayerAjaxResponse>(txt)
                                embedRaw = parsed?.embedUrl
                            }.onFailure { /* ignore */ }

                            if (embedRaw.isNullOrBlank()) {
                                val iframeMatch = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(txt)
                                embedRaw = iframeMatch?.groupValues?.get(1) ?: txt.trim()
                            }
                            val iframeSrc = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(embedRaw ?: "")?.groupValues?.get(1)
                            var cleanUrl = iframeSrc?.trim() ?: (embedRaw?.replace(Regex("""<iframe[^>]+src=["']|["'].*"""), "")?.trim().orEmpty())
                            var abs = ensureHttpsRaw(cleanUrl, data) ?: ""

                            if (abs.isNotBlank() && (abs.contains("jwplayer", ignoreCase = true) || abs.contains("jw.", ignoreCase = true) || abs.contains(".php", ignoreCase = true) || abs.contains("player", ignoreCase = true))) {
                                val extracted = fetchPlayerPageAndExtract(data, abs)
                                if (!extracted.isNullOrBlank()) abs = ensureHttpsRaw(extracted, abs) ?: abs
                            }
                            fun sendLinkSafe(link: ExtractorLink) {
                                try { linkChannel.trySend(link) } catch (e: Exception) { Unit }
                            }
                            when {
                                abs.contains("yonaplay.net", ignoreCase = true) -> {
                                    runCatching {
                                        decodeYonaplayAndLoad(abs, subtitleCallback) { l -> sendLinkSafe(l) }
                                    }
                                }

                                abs.contains("videa.hu", ignoreCase = true) -> {
                                    runCatching { VideaExtractor().getUrl(abs, null, subtitleCallback) { l -> sendLinkSafe(l) } }
                                    runCatching { loadExtractor(abs, data, subtitleCallback) { l -> sendLinkSafe(l) } }
                                }

                                abs.contains("my.mail.ru", ignoreCase = true) || abs.contains("/video/embed/", ignoreCase = true) -> {
                                    runCatching { MailruExtractor().getUrl(abs, null, subtitleCallback) { l -> sendLinkSafe(l) } }
                                    runCatching { loadExtractor(abs, data, subtitleCallback) { l -> sendLinkSafe(l) } }
                                }

                                abs.contains("drive.google.com", ignoreCase = true) -> {
                                    val fileId = Regex(""".*/file/d/([0-9A-Za-z_-]{10,})""").find(abs)?.groupValues?.get(1)
                                    if (!fileId.isNullOrBlank()) {
                                        val direct = "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
                                        runCatching { loadExtractor(direct, data, subtitleCallback) { l -> sendLinkSafe(l) } }
                                    } else {
                                        runCatching { loadExtractor(abs, data, subtitleCallback) { l -> sendLinkSafe(l) } }
                                    }
                                }

                                abs.contains("streamhg", ignoreCase = true) || abs.contains("earnvids", ignoreCase = true) -> {
                                    runCatching {
                                        val extracted = try { com.moviro.lib.earnvids.EarnVidsResolver.extract(abs, data) } catch (_: Throwable) { null }
                                        if (extracted != null) {
                                            val pair = when (extracted) {
                                                is String -> Pair(extracted, "EarnVids")
                                                is Pair<*, *> -> Pair(extracted.first as? String ?: extracted.toString(), extracted.second as? String ?: "EarnVids")
                                                is Map<*, *> -> Pair((extracted["url"] ?: extracted["link"] ?: extracted["href"]).toString(), (extracted["name"] as? String) ?: "EarnVids")
                                                else -> Pair(extracted.toString(), "EarnVids")
                                            }
                                            val customUrl = ensureHttpsRaw(pair.first, data) ?: pair.first
                                            val link = newExtractorLink(
                                                name = pair.second,
                                                source = "ExternalEarnVids",
                                                url = customUrl,
                                                type = ExtractorLinkType.VIDEO
                                            ) {
                                                referer = data
                                                quality = Qualities.Unknown.value
                                            }
                                            sendLinkSafe(link)
                                        } else {
                                            runCatching { loadExtractor(abs, data, subtitleCallback) { l -> sendLinkSafe(l) } }
                                        }
                                    }.onFailure {
                                        runCatching { loadExtractor(abs, data, subtitleCallback) { l -> sendLinkSafe(l) } }
                                    }
                                }

                                else -> {
                                    runCatching { loadExtractor(abs, data, subtitleCallback) { l -> sendLinkSafe(l) } }
                                }
                            }
                            val lowerServer = btn.name.lowercase()
                            if (lowerServer.contains("megabox") || lowerServer.contains("megamax") || abs.lowercase().contains("megabox") || abs.lowercase().contains("megamax")) {
                                runCatching {
                                    val extras = processMegabox(abs, data) // processMegabox يجب أن يعيد قائمة مشابهة للبايثون
                                    for (mb in extras) {
                                        val mbUrl = when (mb) {
                                            is Pair<*, *> -> mb.second as? String
                                            is Map<*, *> -> (mb["url"] ?: mb["link"] ?: mb["href"]) as? String
                                            else -> mb.toString()
                                        }
                                        val finalMb = ensureHttpsRaw(mbUrl, abs) ?: mbUrl
                                        if (finalMb != null && (finalMb.contains("streamhg", ignoreCase = true) || finalMb.contains("earnvids", ignoreCase = true))) {
                                            val extracted = try { com.moviro.lib.earnvids.EarnVidsResolver.extract(finalMb, data) } catch (_: Throwable) { null }
                                            if (extracted != null) {
                                                val pair = when (extracted) {
                                                    is String -> Pair(extracted, "EarnVids")
                                                    is Pair<*, *> -> Pair(extracted.first as? String ?: extracted.toString(), extracted.second as? String ?: "EarnVids")
                                                    is Map<*, *> -> Pair((extracted["url"] ?: extracted["link"] ?: extracted["href"]).toString(), (extracted["name"] as? String) ?: "EarnVids")
                                                    else -> Pair(extracted.toString(), "EarnVids")
                                                }
                                                val customUrl = ensureHttpsRaw(pair.first, data) ?: pair.first
                                                val link = newExtractorLink(
                                                    name = pair.second,
                                                    source = "ExternalEarnVids",
                                                    url = customUrl,
                                                    type = ExtractorLinkType.VIDEO
                                                ) {
                                                    referer = data
                                                    quality = Qualities.Unknown.value
                                                }
                                                sendLinkSafe(link)
                                                continue
                                            }
                                        }
                                        val fm = finalMb
                                        val main = data
                                        if (fm != null && main != null) {
                                            runCatching {
                                                loadExtractor(fm, main, subtitleCallback) { l ->
                                                    sendLinkSafe(l)
                                                }
                                            }.onFailure {
                                            }
                                        }
                                    }
                                }.onFailure { Unit }
                            }

                        } catch (e: Exception) {
                        }
                    } // end withPermit
                } // end async
            } // end map
            jobs.forEach { runCatching { it.await() } }
            linkChannel.close()
            consumer.join()

            return true

        } catch (e: Exception) {
            return false
        }
    }

 suspend fun decodeYonaplayAndLoad(
        yonaplayUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val TAG = "YonaplayDecoder"

        try {
            val resp = try {
                app.get(yonaplayUrl, referer = mainUrl)
            } catch (e: Exception) {
                return
            }

            val html = resp.text
            val tokenRegex = Regex("""go_to_player\('([A-Za-z0-9+/=]+)'\)""")
            val tokens = tokenRegex.findAll(html).map { it.groupValues[1] }.toList()

            if (tokens.isNotEmpty()) {
                for (token in tokens) {
                    try {
                        var fixed = token
                        val padding = token.length % 4
                        if (padding != 0) fixed += "=".repeat(4 - padding)

                        val decoded =
                            String(android.util.Base64.decode(fixed, android.util.Base64.DEFAULT))
                        if (decoded.contains("drive.google.com/file/d/")) {
                            val match = Regex("""/file/d/([0-9A-Za-z_-]{10,})""").find(decoded)
                            val fileId = match?.groupValues?.get(1)
                            if (!fileId.isNullOrBlank()) {
                                val directUrl =
                                    "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
                                try {
                                    callback(
                                        newExtractorLink(
                                            name = "Google Drive",
                                            source = "Yonaplay",
                                            url = directUrl,
                                            type = ExtractorLinkType.VIDEO
                                        ) {
                                            referer = "https://drive.google.com/"
                                            this.quality = Qualities.Unknown.value
                                        }
                                    )
                                } catch (e: Exception) {
                                }
                                continue // انتقل للتوكين التالي
                            }
                        }
                        val iframeMatch =
                            Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                                .find(decoded)?.groupValues?.get(1)
                        if (!iframeMatch.isNullOrBlank()) {
                            val final =
                                if (iframeMatch.startsWith("//")) "https:$iframeMatch" else iframeMatch
                            try {
                                loadExtractor(final, yonaplayUrl, subtitleCallback, callback)
                            } catch (e: Exception) {
                            }
                            continue
                        }
                        if (decoded.startsWith("http")) {
                            try {
                                loadExtractor(decoded, yonaplayUrl, subtitleCallback, callback)
                            } catch (e: Exception) {
                            }
                            continue
                        }
                        val candidate = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
                            .find(decoded)?.value
                        if (!candidate.isNullOrBlank()) {
                            try {
                                loadExtractor(candidate, yonaplayUrl, subtitleCallback, callback)
                            } catch (e: Exception) {
                            }
                            continue
                        }
                    } catch (e: Exception) {
                    }
                }
                return
            }
            val iframeSrc = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
            if (!iframeSrc.isNullOrBlank()) {
                val final = if (iframeSrc.startsWith("//")) "https:$iframeSrc" else iframeSrc
                if (final.contains("drive.google.com", ignoreCase = true)) {
                    val fileId =
                        Regex(""".*/file/d/([0-9A-Za-z_-]{10,})""").find(final)?.groupValues?.get(1)
                    if (!fileId.isNullOrBlank()) {
                        val directUrl =
                            "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
                        try {
                            callback(
                                newExtractorLink(
                                    name = "Google Drive",
                                    source = "Yonaplay",
                                    url = directUrl,
                                    type = ExtractorLinkType.VIDEO
                                ) {
                                    referer = "https://drive.google.com/"
                                    this.quality = Qualities.Unknown.value
                                }
                            )
                        } catch (e: Exception) {
                        }
                        return
                    }
                }

                try {
                    loadExtractor(final, yonaplayUrl, subtitleCallback, callback)
                } catch (e: Exception) {
                }
                return
            }
            Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
                val candidate = m.value
                if (candidate.contains(
                        "yonaplay.net",
                        ignoreCase = true
                    )
                ) return@forEach // تجاهل روابط yonaplay نفسها
                try {
                    loadExtractor(candidate, yonaplayUrl, subtitleCallback, callback)
                } catch (e: Exception) {
                }
            }

        } catch (e: Exception) {
        }
    }
}
