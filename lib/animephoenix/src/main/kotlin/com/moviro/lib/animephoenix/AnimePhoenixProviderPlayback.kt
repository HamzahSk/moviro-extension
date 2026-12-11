package com.moviro.lib.animephoenix

import android.util.Base64
import android.util.Log
import android.webkit.CookieManager
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import com.lagradost.cloudstream3.utils.*

class AnimePhoenixProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

 var savedCookies: String? = null

 val cfMutex = Mutex()

 fun buildHeaders(referer: String? = null): MutableMap<String, String> {
        val headers = mutableMapOf(
            "User-Agent" to userAgent,
            "Referer" to (referer ?: mainUrl),
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,image/apng,*/*;q=0.8",
            "Accept-Language" to "ar,en-US;q=0.9,en;q=0.8",
            "Upgrade-Insecure-Requests" to "1"
        )
        savedCookies?.let { headers["Cookie"] = it }
        return headers
    }

 suspend fun httpGet(url: String, referer: String? = null): NiceResponse {
        var currentRequestUrl = url
        var headers = buildHeaders(referer)

        var res = app.get(currentRequestUrl, headers = headers, timeout = 30)
        if (res.code in listOf(403, 503, 429)) {
            cfMutex.withLock {
                val currentCookies = CookieManager.getInstance().getCookie(currentRequestUrl)
                if (currentCookies != null && currentCookies != savedCookies && currentCookies.contains("cf_clearance")) {
                    savedCookies = currentCookies
                } else {
                    val activity = CommonActivity.activity
                    if (activity != null) {
                        val solverResult = CloudflareSolver.solve(activity, currentRequestUrl, userAgent)
                        if (solverResult != null) {
                            if (!solverResult.cookies.isNullOrEmpty()) {
                                savedCookies = solverResult.cookies
                            }
                            if (solverResult.finalUrl != currentRequestUrl) {
                                try {
                                    val newHost = URL(solverResult.finalUrl).host
                                    mainUrl = "https://$newHost"
                                } catch (_: Exception) {}
                                currentRequestUrl = solverResult.finalUrl
                            }
                        }
                    }
                }
            }
            headers = buildHeaders(referer)
            res = app.get(currentRequestUrl, headers = headers, timeout = 30)
        }
        return res
    }

suspend fun loadLinks(
        data: String,
        isCdn: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = try {
            httpGet(data).document
        } catch (e: Exception) {
            return false
        }
        val serverLinks = document.select("a.server-link")

        serverLinks.forEach { sLink ->
            val rawData = sLink.attr("data-server")
            if (rawData.isNotEmpty()) {
                try {
                    val decodedBytes = Base64.decode(rawData, Base64.DEFAULT)
                    val decodedStr = String(decodedBytes, Charsets.UTF_8)
                    val unquotedJson = URLDecoder.decode(decodedStr, "UTF-8")

                    val serverInfo = JSONObject(unquotedJson)
                    val name = serverInfo.optString("name", "Phoenix Server")
                    val linkType = serverInfo.optString("type")
                    val videoUrl = serverInfo.optString("link")

                    if (videoUrl.isNotEmpty()) {
                        val finalUrl = if (linkType == "iframe" && videoUrl.contains("<iframe")) {
                            Jsoup.parse(videoUrl).selectFirst("iframe")?.attr("src") ?: ""
                        } else {
                            videoUrl
                        }

                        if (finalUrl.isNotEmpty()) {
                            if (finalUrl.contains("drive.google.com", ignoreCase = true)) {
                                val fileId = """/file/d/([0-9A-Za-z_-]{10,})""".toRegex().find(finalUrl)?.groupValues?.get(1)
                                    ?: """[?&]id=([0-9A-Za-z_-]{10,})""".toRegex().find(finalUrl)?.groupValues?.get(1)

                                if (!fileId.isNullOrBlank()) {
                                    val directDriveUrl = "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
                                    callback.invoke(
                                        newExtractorLink(
                                            source = this.name,
                                            name = "$name (GDrive Direct)",
                                            url = directDriveUrl,
                                        ) {
                                            referer = "https://drive.google.com/"
                                            quality = Qualities.Unknown.value
                                        }
                                    )
                                } else {
                                    loadExtractor(finalUrl, subtitleCallback, callback)
                                }
                            }
                            else if (linkType == "direct") {
                                callback.invoke(
                                    newExtractorLink(
                                        this.name,
                                        name,
                                        finalUrl,
                                    ) {
                                        referer = mainUrl
                                        quality = Qualities.Unknown.value
                                    }
                                )
                            }
                            else {
                                loadExtractor(finalUrl, subtitleCallback, callback)
                            }
                        }
                    }
                } catch (e: Exception) {
                }
            }
        }
        return true
    }
}
