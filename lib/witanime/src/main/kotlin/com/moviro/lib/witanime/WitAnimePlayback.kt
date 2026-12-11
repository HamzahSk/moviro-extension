package com.moviro.lib.witanime

import com.moviro.lib.arabichosts.*

import com.moviro.lib.arabicmega.ArabicMegaNzExtractor

import android.annotation.SuppressLint
import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.*
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class EngineSessionCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, Cookie>()

    private fun baseDomain(host: String): String {
        val parts = host.lowercase().trim('.').split('.')
        return if (parts.size >= 2) parts.takeLast(2).joinToString(".") else host.lowercase()
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val base = baseDomain(url.host)
        for (cookie in cookies) {
            val key = "$base|${cookie.name}"
            if (cookie.value.isEmpty()) {
                store.remove(key)
            } else {
                store[key] = cookie
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val base = baseDomain(url.host)
        val result = mutableListOf<Cookie>()
        for (entry in store.entries) {
            val cookie = entry.value
            if (entry.key.startsWith("$base|") || cookie.matches(url)) {
                result.add(cookie)
            }
        }
        return result
    }
}
class WitAnimePlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
companion object {
         const val TAG = "WitAnimeDebug"

        const val DEFAULT_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        val engineCookieJar = EngineSessionCookieJar()
        val trustAllManager: X509TrustManager = @SuppressLint("CustomX509TrustManager") object : X509TrustManager {
            @SuppressLint("TrustAllX509TrustManager")
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            @SuppressLint("TrustAllX509TrustManager")
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val trustAllSslSocketFactory = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAllManager), SecureRandom())
        }.socketFactory

        val clientHintsInterceptor = okhttp3.Interceptor { chain ->
            val orig = chain.request()
            val ua = orig.header("User-Agent") ?: DEFAULT_UA
            if (ua.contains("Chrome/", ignoreCase = true) && orig.header("sec-ch-ua") == null) {
                val updated = orig.newBuilder()
                    .header("sec-ch-ua", "\"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\"")
                    .header("sec-ch-ua-mobile", "?0")
                    .header("sec-ch-ua-platform", "\"Windows\"")
                    .build()
                chain.proceed(updated)
            } else {
                chain.proceed(orig)
            }
        }

        val engineClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .cookieJar(engineCookieJar)
                .addInterceptor(clientHintsInterceptor)
                .sslSocketFactory(trustAllSslSocketFactory, trustAllManager)
                .hostnameVerifier { _, _ -> true }
                .followRedirects(true)
                .followSslRedirects(true)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .build()
        }

        val noRedirectClient: OkHttpClient by lazy {
            engineClient.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        }
    }

 fun buildDocumentRequest(url: String, referer: String? = "$mainUrl/"): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "ar,en-US;q=0.9,en;q=0.8")
            .header("Upgrade-Insecure-Requests", "1")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-User", "?1")
            .header("Sec-Fetch-Site", if (referer != null) "same-origin" else "none")
        if (!referer.isNullOrBlank()) {
            builder.header("Referer", referer)
        }
        return builder.build()
    }

data class ServerItem(val quality: String, val label: String, val token: String, val isStream: Boolean)

 data class GateResult(
        val success: Boolean,
        val isRateLimited: Boolean,
        val remainingQuota: Int,
        val embedUrl: String? = null
    )

 fun unlockGate(
        s: ServerItem,
        csrfToken: String,
        watchUrl: String
    ): GateResult {
        val emptyBody = ByteArray(0).toRequestBody(null)
        val encodedToken = URLEncoder.encode(s.token, "UTF-8")

        return try {
            if (s.isStream) {
                val sourceUrl = "$mainUrl/watch/stream-source/$encodedToken"
                val sReq = Request.Builder()
                    .url(sourceUrl)
                    .post(emptyBody)
                    .header("User-Agent", DEFAULT_UA)
                    .header("Accept", "application/json")
                    .header("X-CSRF-TOKEN", csrfToken)
                    .header("Origin", mainUrl)
                    .header("Referer", watchUrl)
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Dest", "empty")
                    .build()

                var gatePath = "/watch/stream-gate/$encodedToken"
                var refPolicy = "no-referrer"

                engineClient.newCall(sReq).execute().use { resp ->
                    val rem = resp.header("x-ratelimit-remaining")?.toIntOrNull() ?: 0
                    if (resp.code == 429) return GateResult(false, isRateLimited = true, remainingQuota = rem)
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) return GateResult(false, isRateLimited = false, remainingQuota = rem)

                    runCatching { JSONObject(body) }.getOrNull()?.let { j ->
                        j.optString("gateUrl").takeIf { it.isNotBlank() }?.let { gatePath = it }
                        j.optString("referrerPolicy").takeIf { it.isNotBlank() }?.let { refPolicy = it }
                    }
                }

                val fullGateUrl = fixUrl(gatePath)
                val gateReqBuilder = Request.Builder()
                    .url(fullGateUrl)
                    .get()
                    .header("User-Agent", DEFAULT_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                    .header("Accept-Language", "ar,en-US;q=0.9,en;q=0.8")
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Sec-Fetch-Mode", "navigate")
                    .header("Sec-Fetch-Dest", "iframe")
                    .header("Upgrade-Insecure-Requests", "1")

                if (refPolicy.equals("origin", ignoreCase = true)) {
                    gateReqBuilder.header("Referer", "$mainUrl/")
                }

                noRedirectClient.newCall(gateReqBuilder.build()).execute().use { resp ->
                    val rem = resp.header("x-ratelimit-remaining")?.toIntOrNull() ?: 0
                    if (resp.code == 429) return GateResult(false, isRateLimited = true, remainingQuota = rem)

                    var embedUrl = resp.header("Location") ?: resp.header("location")
                    if (embedUrl.isNullOrBlank()) {
                        val gBody = resp.body?.string().orEmpty()
                        val doc = Jsoup.parse(gBody, fullGateUrl)
                        embedUrl = doc.selectFirst("iframe[src]")?.attr("src")
                            ?: Regex("""url=['"]([^'"]+)['"]""").find(gBody)?.groupValues?.get(1)
                            ?: Regex("""href=["'](https?://[^"']+)["']""").find(gBody)?.groupValues?.get(1)
                    }

                    if (!embedUrl.isNullOrBlank() && embedUrl.startsWith("http")) {
                        return GateResult(true, isRateLimited = false, remainingQuota = rem, embedUrl = fixUrl(embedUrl))
                    }
                }
            } else {
                val sourceUrl = "$mainUrl/watch/download-source/$encodedToken"
                val sReq = Request.Builder()
                    .url(sourceUrl)
                    .post(emptyBody)
                    .header("User-Agent", DEFAULT_UA)
                    .header("Accept", "application/json")
                    .header("X-CSRF-TOKEN", csrfToken)
                    .header("Origin", mainUrl)
                    .header("Referer", watchUrl)
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Dest", "empty")
                    .build()

                engineClient.newCall(sReq).execute().use { resp ->
                    val rem = resp.header("x-ratelimit-remaining")?.toIntOrNull() ?: 0
                    if (resp.code == 429) return GateResult(false, isRateLimited = true, remainingQuota = rem)
                    if (!resp.isSuccessful) return GateResult(false, isRateLimited = false, remainingQuota = rem)
                }

                val fullGateUrl = "$mainUrl/watch/download-gate/$encodedToken"
                val gateReq = Request.Builder()
                    .url(fullGateUrl)
                    .get()
                    .header("User-Agent", DEFAULT_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                    .header("Accept-Language", "ar,en-US;q=0.9,en;q=0.8")
                    .header("Referer", watchUrl)
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Sec-Fetch-Mode", "navigate")
                    .header("Sec-Fetch-Dest", "document")
                    .header("Upgrade-Insecure-Requests", "1")
                    .build()

                noRedirectClient.newCall(gateReq).execute().use { resp ->
                    val rem = resp.header("x-ratelimit-remaining")?.toIntOrNull() ?: 0
                    if (resp.code == 429) return GateResult(false, isRateLimited = true, remainingQuota = rem)

                    val loc = resp.header("Location") ?: resp.header("location")
                    if (!loc.isNullOrBlank()) {
                        val resolved = fixUrl(loc.trim())
                        return GateResult(true, isRateLimited = false, remainingQuota = rem, embedUrl = resolved)
                    }
                }
            }
            GateResult(false, isRateLimited = false, remainingQuota = 0)
        } catch (_: Exception) {
            GateResult(false, isRateLimited = false, remainingQuota = 0)
        }
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val cleanWatchUrl = fixUrl(data.substringBefore('?').trimEnd('/'))

                var finalWatchUrl = cleanWatchUrl
                val pageReq = buildDocumentRequest(cleanWatchUrl, "$mainUrl/")
                val pageHtml = engineClient.newCall(pageReq).execute().use { resp ->
                    finalWatchUrl = resp.request.url.toString()
                    if (!resp.isSuccessful) return@withContext false
                    resp.body?.string().orEmpty()
                }
                val csrfToken = Regex("""name=['"]csrf-token['"]\s+content=['"]([^'"]+)['"]""").find(pageHtml)?.groupValues?.get(1)
                    ?: Regex("""data-csrf=['"]([^'"]+)['"]""").find(pageHtml)?.groupValues?.get(1)
                    ?: run {
                        return@withContext false
                    }
                val sourcesPattern = Regex("""sourcesUrl\s*:\s*['"]([^'"]+)['"]""")
                val rawSources = sourcesPattern.find(pageHtml)?.groupValues?.get(1)?.replace("\\/", "/")?.trim()
                    ?: "${finalWatchUrl.substringBefore('?').trimEnd('/')}/sources"
                val sourcesUrl = fixUrl(rawSources)

                delay(300)
                val emptyBody = ByteArray(0).toRequestBody(null)
                val sourcesReq = Request.Builder()
                    .url(sourcesUrl)
                    .post(emptyBody)
                    .header("User-Agent", DEFAULT_UA)
                    .header("Accept", "application/json")
                    .header("X-CSRF-TOKEN", csrfToken)
                    .header("Origin", mainUrl)
                    .header("Referer", finalWatchUrl)
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Dest", "empty")
                    .build()

                val sourcesJsonStr = engineClient.newCall(sourcesReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext false
                    }
                    body
                }

                if (sourcesJsonStr.isBlank()) return@withContext false
                val rootJson = JSONObject(sourcesJsonStr)
                val allServers = mutableListOf<ServerItem>()

                fun extractGroup(playersObj: JSONObject?, downloadsObj: JSONObject?) {
                    playersObj?.let { p ->
                        for (q in p.keys()) {
                            val arr = p.optJSONArray(q) ?: continue
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val token = obj.optString("token")
                                val label = obj.optString("label").ifBlank { obj.optString("name", "Server") }
                                if (token.isNotBlank()) allServers.add(ServerItem(q, label, token, true))
                            }
                        }
                    }
                    downloadsObj?.let { d ->
                        for (q in d.keys()) {
                            val arr = d.optJSONArray(q) ?: continue
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val token = obj.optString("token")
                                val label = obj.optString("label").ifBlank { obj.optString("name", "Download") }
                                if (token.isNotBlank()) allServers.add(ServerItem(q, label, token, false))
                            }
                        }
                    }
                }

                if (rootJson.has("players") || rootJson.has("downloads")) {
                    extractGroup(rootJson.optJSONObject("players"), rootJson.optJSONObject("downloads"))
                }

                rootJson.optJSONObject("versions")?.let { vObj ->
                    val keys = vObj.keys()
                    while (keys.hasNext()) {
                        val ver = keys.next()
                        val subGroup = vObj.optJSONObject(ver) ?: continue
                        extractGroup(subGroup.optJSONObject("players"), subGroup.optJSONObject("downloads"))
                    }
                }

                if (allServers.isEmpty()) return@withContext false
                val sortedServers = allServers.sortedByDescending { if (it.isStream) 1 else 0 }
                val limitedServers = sortedServers.take(10)
                var foundAny = false

                for ((idx, server) in limitedServers.withIndex()) {
                    try {
                        val gateResult = unlockGate(server, csrfToken, finalWatchUrl)
                        val embedUrl = gateResult.embedUrl

                        if (gateResult.success && !embedUrl.isNullOrBlank()) {
                            if (embedUrl.contains("mega.nz") || embedUrl.contains("mega.co.nz")) {
                                try {
                                    ArabicMegaNzExtractor().getUrl(embedUrl, finalWatchUrl, subtitleCallback) { link ->
                                        foundAny = true
                                        callback(link)
                                    }
                                } catch (e: Exception) {
                                }
                            } else {
                                loadExtractor(embedUrl, finalWatchUrl, subtitleCallback) { link ->
                                    foundAny = true
                                    callback(link)
                                }
                            }
                        }
                        if (idx < limitedServers.size - 1) {
                            delay(2000)
                        }
                    } catch (e: Exception) {
                        delay(2000)
                    }
                }

                foundAny
            } catch (e: Exception) {
                false
            }
        }
    }
}
