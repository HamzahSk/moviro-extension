package com.moviro.lib.egydead
import com.moviro.lib.arabichosts.*

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.Episode as CS3Episode
import org.jsoup.nodes.Element
import org.jsoup.nodes.Document
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.ArrayDeque
import java.net.URL
import java.net.URLDecoder

@Serializable
data class MegamaxMirror(
    @SerialName("driver") val driver: String? = null,
    @SerialName("link") val link: String? = null
)

@Serializable
data class MegamaxQuality(
    @SerialName("label") val label: String? = null,
    @SerialName("mirrors") val mirrors: List<MegamaxMirror>? = null
)

@Serializable
data class MegamaxStreamsData(
    @SerialName("data") val data: List<MegamaxQuality>? = null
)

@Serializable
data class MegamaxProps(
    @SerialName("streams") val streams: MegamaxStreamsData? = null
)

@Serializable
data class MegamaxInertiaResponse(
    @SerialName("props") val props: MegamaxProps? = null
)

@Serializable
data class MegamaxInitialPage(
    @SerialName("version") val version: String? = null,
    @SerialName("component") val component: String? = null
)

private data class MirrorItem(val link: String, val driver: String?, val label: String?)
class EgyDeadPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, val context: Context, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val userAgent by lazy {
        try {
            WebSettings.getDefaultUserAgent(context)
        } catch (e: Exception) {
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/156.0.0.0 Mobile Safari/537.36"
        }
    }

 var savedCookies: String? = null

 val cfMutex = Mutex()

 val hgFallbackDomains = listOf(
        "streamhg.com",
        "wishembed.pro",
        "dwish.net",
        "embedwish.com"
    )

 fun log(tag: String, msg: String) {
    }

 fun fixUrlSlash(url: String): String {
        return try {
            val u = URL(url)
            if (u.path.isEmpty() || u.path == "") {
                val query = if (u.query != null) "?${u.query}" else ""
                "${u.protocol}://${u.host}/$query"
            } else {
                url
            }
        } catch (e: Exception) {
            if (!url.endsWith("/")) "$url/" else url
        }
    }

 fun buildHeaders(referer: String?): MutableMap<String, String> {
        val safeReferer = (referer ?: mainUrl).trimEnd('/') + "/"
        val headers = mutableMapOf(
            "User-Agent" to userAgent,
            "Referer" to safeReferer,
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8",
            "Accept-Language" to "ar-IQ,ar;q=0.9,en-US;q=0.8,en;q=0.7",
            "Upgrade-Insecure-Requests" to "1",
            "sec-ch-ua" to "\"Not:A-Brand\";v=\"8\", \"Chromium\";v=\"156\", \"Google Chrome\";v=\"156\"",
            "sec-ch-ua-mobile" to "?1",
            "sec-ch-ua-platform" to "\"Android\"",
            "sec-fetch-dest" to "document",
            "sec-fetch-mode" to "navigate",
            "sec-fetch-site" to "same-origin",
            "sec-fetch-user" to "?1"
        )
        savedCookies?.let { headers["Cookie"] = it }
        return headers
    }

 suspend fun httpGet(url: String, referer: String? = null): Document {
        val currentRequestUrl = fixUrlSlash(url)
        var headers = buildHeaders(referer)

        var res = app.get(currentRequestUrl, headers = headers, timeout = 25)

        if (res.code in listOf(403, 503, 429)) {
            cfMutex.withLock {
                val currentCookies = try { CookieManager.getInstance().getCookie(currentRequestUrl) } catch (e: Exception) { null }
                if (currentCookies != null && currentCookies.contains("cf_clearance") && currentCookies != savedCookies) {
                    savedCookies = currentCookies
                } else {
                    val activity = CommonActivity.activity ?: com.lagradost.cloudstream3.CommonActivity.activity
                    if (activity != null) {
                        val solverResult = CloudflareSolver.solve(activity, currentRequestUrl, userAgent)
                        if (solverResult != null) {
                            if (!solverResult.cookies.isNullOrEmpty()) {
                                savedCookies = solverResult.cookies
                            }
                            if (solverResult.finalUrl != currentRequestUrl) {
                                try {
                                    val newHost = URL(solverResult.finalUrl).host
                                    mainUrl = "https://$newHost/"
                                } catch (e: Exception) {}
                            }
                        }
                    }
                }
            }

            headers = buildHeaders(referer)
            res = app.get(currentRequestUrl, headers = headers, timeout = 25)
        }

        return res.document
    }

 suspend fun httpPost(url: String, data: Map<String, String>, referer: String? = null): Document {
        var currentRequestUrl = url
        var headers = buildHeaders(referer).apply {
            put("X-Requested-With", "XMLHttpRequest")
            put("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        }

        var res = app.post(currentRequestUrl, data = data, headers = headers, timeout = 25)

        if (res.code in listOf(403, 503, 429)) {
            cfMutex.withLock {
                val activity = CommonActivity.activity ?: com.lagradost.cloudstream3.CommonActivity.activity
                if (activity != null) {
                    val solverResult = CloudflareSolver.solve(activity, currentRequestUrl, userAgent)
                    if (solverResult != null) {
                        if (!solverResult.cookies.isNullOrEmpty()) {
                            savedCookies = solverResult.cookies
                        }
                        if (solverResult.finalUrl != currentRequestUrl) {
                            try {
                                val newHost = URL(solverResult.finalUrl).host
                                mainUrl = "https://$newHost/"
                            } catch (e: Exception) {}
                        }
                    }
                }
            }
            headers = buildHeaders(referer).apply {
                put("X-Requested-With", "XMLHttpRequest")
                put("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            }
            res = app.post(currentRequestUrl, data = data, headers = headers, timeout = 25)
        }

        return res.document
    }

 fun normalizeUrl(link: String?, base: String): String? {
        if (link.isNullOrBlank()) return null
        val t = link.trim()
        if (t.startsWith("#") || t.lowercase().startsWith("javascript:")) return null
        return try {
            val resolved = if (t.startsWith("http")) t else URL(URL(base), t).toString()
            fixUrl(resolved)
        } catch (e: Exception) { null }
    }

 suspend fun processMegamax(
    targetUrl: String,
    referer: String,
    subtitleCallback: (SubtitleFile) -> Unit,
    callback: (ExtractorLink) -> Unit
): Boolean {
    return try {
        val iframeUrl = when {
            targetUrl.contains("/mirror/") -> {
                val converted = targetUrl.replace("/mirror/", "/iframe/")
                if (!converted.contains("?nt=1")) "$converted?nt=1" else converted
            }
            targetUrl.contains("/download/") -> {
                val converted = targetUrl.replace("/download/", "/iframe/")
                if (!converted.contains("?nt=1")) "$converted?nt=1" else converted
            }
            targetUrl.contains("/file/") -> {
                val converted = targetUrl.replace("/file/", "/iframe/")
                if (!converted.contains("?nt=1")) "$converted?nt=1" else converted
            }
            targetUrl.contains("/iframe/") -> {
                if (!targetUrl.contains("?nt=1")) "$targetUrl?nt=1" else targetUrl
            }
            else -> targetUrl
        }

        val reqHeaders = mapOf(
            "User-Agent" to userAgent,
            "Referer" to referer,
            "Accept-Language" to "ar-IQ,ar;q=0.9,en-US;q=0.8,en;q=0.7",
            "Upgrade-Insecure-Requests" to "1"
        )
        val initialRes = app.get(iframeUrl, headers = reqHeaders, timeout = 12)
        val doc = initialRes.document
        val rawJson = doc.selectFirst("script[data-page=app]")?.data()
            ?: doc.selectFirst("script[data-page=app]")?.html()
            ?: Regex("""<script[^>]*data-page=["']app["'][^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
                .find(initialRes.text)?.groupValues?.get(1)
            ?: return false

        val pageData = try {
            parseJson<MegamaxInitialPage>(rawJson)
        } catch (e: Exception) { return false }

        val version = pageData.version ?: return false
        val component = pageData.component ?: "files/mirror/video"

        val xsrfToken = initialRes.cookies["XSRF-TOKEN"]?.let {
            try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it }
        }

        val inertiaHeaders = mutableMapOf(
            "User-Agent" to userAgent,
            "Referer" to iframeUrl,
            "X-Inertia" to "true",
            "X-Inertia-Partial-Component" to component,
            "X-Inertia-Partial-Data" to "streams",
            "X-Inertia-Version" to version,
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to "text/html, application/xhtml+xml"
        )
        xsrfToken?.let { inertiaHeaders["X-XSRF-TOKEN"] = it }

        val streamRes = app.get(
            iframeUrl,
            headers = inertiaHeaders,
            cookies = initialRes.cookies,
            timeout = 12
        )

        val streamJson = parseJson<MegamaxInertiaResponse>(streamRes.text)

        val mirrorItems = mutableListOf<MirrorItem>()
        streamJson.props?.streams?.data?.forEach { quality ->
            quality.mirrors?.forEach { mirror ->
                var l = mirror.link?.trim() ?: return@forEach
                if (l.isBlank()) return@forEach
                if (l.startsWith("//")) l = "https:$l"
                if (!l.startsWith("http")) return@forEach
                mirrorItems.add(MirrorItem(l, mirror.driver, quality.label))
            }
        }

        val extractedAny = java.util.concurrent.atomic.AtomicBoolean(false)

        coroutineScope {
            mirrorItems.distinctBy { it.link }.map { item ->
                async(Dispatchers.IO) {
                    try {
                        val q = ArabicExtractorUtils.parseQuality(item.label)
                        val labelShort = item.label?.substringBefore(" ")?.trim().orEmpty()

                        val collected = java.util.concurrent.CopyOnWriteArrayList<ExtractorLink>()
                        val cb: (ExtractorLink) -> Unit = { collected.add(it) }

                        UniversalExtractor.extract(item.link, iframeUrl, subtitleCallback, cb, item.driver)
                        if (collected.isEmpty()) {
                            loadExtractor(item.link, iframeUrl, subtitleCallback, cb)
                        }

                        collected.forEach { link ->
                            val finalLink = if (q > 0) {
                                newExtractorLink(
                                    link.source,
                                    if (labelShort.isNotBlank()) "${link.name} $labelShort" else link.name,
                                    link.url,
                                    link.type
                                ) {
                                    this.referer = link.referer
                                    this.quality = q
                                    this.headers = link.headers
                                }
                            } else link
                            callback(finalLink)
                            extractedAny.set(true)
                        }
                    } catch (e: Exception) {
                        log("MEGAMAX", "mirror failed ${item.link}: $e")
                    }
                }
            }.awaitAll()
        }

        extractedAny.get()
    } catch (e: Exception) {
        log("MEGAMAX", "failed: $e")
        false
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
        val alphabet = alphabetMatch?.groupValues?.get(1) ?: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789+/="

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
            } catch (e: Exception) { raw }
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

 suspend fun resolveHgCloud(targetUrl: String, referer: String? = null): String? {
        return try {
            val headers = mapOf(
                "User-Agent" to userAgent,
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

            if (jsPathMatch != null) {
                val jsRelative = jsPathMatch.groupValues[1]
                val jsUrl = if (jsRelative.startsWith("http")) jsRelative else "${uri.protocol}://${uri.host}$jsRelative"

                val r2 = app.get(jsUrl, headers = headers, timeout = 8)
                if (r2.code == 200) {
                    try {
                        val decodedJs = deobfuscateJs(r2.text)
                        candidates.addAll(extractDomains(decodedJs, currentHost))
                    } catch (e: Exception) {}
                }
            }

            candidates.addAll(hgFallbackDomains)
            val uniqueCandidates = candidates.distinct().take(4)

            for (dest in uniqueCandidates) {
                if (dest.equals(currentHost, ignoreCase = true)) continue
                val query = if (!uri.query.isNullOrBlank()) "?${uri.query}" else ""
                val testUrl = "https://$dest${uri.path}$query"

                try {
                    val check = app.get(testUrl, headers = mapOf("User-Agent" to userAgent, "Referer" to r1.url), timeout = 5)
                    if (check.code == 200 && !check.text.contains("loading", ignoreCase = true)) {
                        return testUrl
                    }
                } catch (e: Exception) {}
            }
            null
        } catch (e: Exception) {
            null
        }
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        try {
            val watchPageUrl = if (!data.contains("?view=watch")) "$data?view=watch" else data

            val document = try {
                httpPost(watchPageUrl, data = mapOf("View" to "1"), referer = data)
            } catch (e: Exception) {
                try { httpGet(watchPageUrl, referer = data) } catch (e2: Exception) { return false }
            }

            val allSeenLinks = java.util.Collections.synchronizedSet(mutableSetOf<String>())
            val rawCandidates = mutableListOf<Pair<String, String?>>()

            fun addCandidate(raw: String?, name: String?) {
                if (raw.isNullOrBlank()) return
                val normalized = normalizeUrl(raw, watchPageUrl)?.trimEnd('/') ?: return
                if (allSeenLinks.add(normalized)) {
                    rawCandidates.add(Pair(normalized, name))
                }
            }

            val watchSelectors = listOf("ul.serversList li", "ul.servers-list li", "div.serversList li")
            for (sel in watchSelectors) {
                for (li in document.select(sel)) {
                    val serverName = li.selectFirst("p, .ser-name, span.ser-name")?.text()?.trim()
                    val candidate = li.attr("data-link").takeIf { it.isNotBlank() }
                        ?: li.selectFirst("[data-link]")?.attr("data-link")
                        ?: li.selectFirst("button[data-link]")?.attr("data-link")
                        ?: li.selectFirst("a")?.attr("href")
                    addCandidate(candidate, serverName)
                }
            }

            val downloadSelectors = listOf("ul.donwload-servers-list li", "ul.download-servers-list li")
            for (sel in downloadSelectors) {
                for (li in document.select(sel)) {
                    val serverName = li.selectFirst("span.ser-name, p")?.text()?.trim()
                    val href = li.selectFirst("a.ser-link, a")?.attr("href") ?: li.attr("data-link")
                    addCandidate(href, serverName)
                }
            }

            val candidates = rawCandidates.toList()
            val semaphore = Semaphore(14)
            suspend fun prepareAndSendParallel(linkRaw: String, serverName: String?): Boolean {
    var targetUrl = linkRaw
    log("LINK", "server=$serverName url=$targetUrl")

    if (targetUrl.contains("hgcloud") || (serverName != null && serverName.contains("hgcloud", ignoreCase = true))) {
        val resolved = resolveHgCloud(targetUrl, watchPageUrl)
        if (!resolved.isNullOrBlank()) targetUrl = resolved
    }

    var linkEmitted = false
    var stage = "none"
    val interceptedCallback: (ExtractorLink) -> Unit = { l ->
        linkEmitted = true
        callback(l)
    }

    val isExplicitMegamax = targetUrl.contains("megamax") || targetUrl.contains("share4max") ||
        targetUrl.contains("/mirror/") || targetUrl.contains("/iframe/") ||
        targetUrl.contains("/download/") || targetUrl.contains("/file/") ||
        (serverName != null && serverName.contains("megamax", ignoreCase = true))

    if (isExplicitMegamax) {
        stage = "megamax"
        try { processMegamax(targetUrl, watchPageUrl, subtitleCallback, interceptedCallback) } catch (e: Exception) {}
    }
    if (!linkEmitted) {
        stage = "universal"
        try {
            UniversalExtractor.extract(targetUrl, watchPageUrl, subtitleCallback, interceptedCallback, serverName)
        } catch (ex: Exception) { log("ERR", "universal: $ex") }
    }
    if (!linkEmitted) {
        val finalUrl = try {
            app.get(targetUrl, headers = buildHeaders(watchPageUrl), timeout = 10, allowRedirects = true).url
        } catch (e: Exception) { targetUrl }
        if (finalUrl != targetUrl) {
            log("REDIRECT", "$targetUrl -> $finalUrl")
            stage = "universal-redirect"
            try {
                UniversalExtractor.extract(finalUrl, watchPageUrl, subtitleCallback, interceptedCallback, serverName)
            } catch (ex: Exception) {}
            targetUrl = finalUrl
        }
    }
    if (!linkEmitted) {
        stage = "loadExtractor"
        try { loadExtractor(targetUrl, data, subtitleCallback, interceptedCallback) } catch (ex: Exception) {}
    }

    if (!linkEmitted && !isExplicitMegamax) {
        stage = "megamax-fallback"
        try { processMegamax(targetUrl, watchPageUrl, subtitleCallback, interceptedCallback) } catch (ex: Exception) {}
    }

    log("RESULT", "server=$serverName emitted=$linkEmitted stage=$stage url=$targetUrl")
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

            return true
        } catch (e: Exception) {
            return false
        }
    }
}
