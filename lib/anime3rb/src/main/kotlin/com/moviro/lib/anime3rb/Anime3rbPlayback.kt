package com.moviro.lib.anime3rb

import android.content.Context
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

class Anime3rbPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, val context: Context, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
companion object {
         var savedCookies: String = ""
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        val NON_DIGITS = Regex("[^0-9]")
        val TITLE_EP_REGEX = Regex("الحلقة \\d+")
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val headersMap = mapOf("User-Agent" to USER_AGENT)
        val resp = app.get(data, headers = headersMap)
        val htmlText = resp.text
        val playerPattern = Regex("https:(?:\\\\/|/){2}video\\.vid3rb\\.com(?:\\\\/|/)player(?:\\\\/|/)[^\"']+")
        val match = playerPattern.find(htmlText) ?: return false

        val playerUrl = match.value.replace("\\", "").replace("&amp;", "&").replace("\\u0026", "&")
        val videoHeaders = mapOf(
            "Host" to "video.vid3rb.com",
            "User-Agent" to USER_AGENT,
            "Referer" to "$mainUrl/",
            "Sec-Fetch-Dest" to "iframe",
            "Sec-Fetch-Site" to "cross-site"
        )

        val playerResponse = app.get(playerUrl, headers = videoHeaders).text
        val jsonPattern = Regex("var\\s+video_sources\\s*=\\s*(\\[.*?\\]);", RegexOption.DOT_MATCHES_ALL)

        var success = false
        jsonPattern.findAll(playerResponse).forEach { m ->
            val jsonStr = m.groupValues[1]
            val videoList = AppUtils.parseJson<List<Map<String, Any>>>(jsonStr)

            videoList.forEach { item ->
                val src = item["src"]?.toString()?.replace("\\", "")?.replace("&amp;", "&")?.replace("\\u0026", "&") ?: return@forEach
                val label = item["label"]?.toString() ?: "Unknown"
                val premium = item["premium"]?.toString() == "true"

                if (!premium) {
                    val quality = label.replace(NON_DIGITS, "").toIntOrNull() ?: Qualities.Unknown.value
                    callback.invoke(
                        newExtractorLink(
                            "Anime3rb",
                            "Anime3rb $label",
                            src,
                        ) {
                            this.referer = "https://video.vid3rb.com/"
                            this.quality = quality
                            this.type = if (src.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                            this.headers = mapOf(
                                "User-Agent" to USER_AGENT,
                                "Referer" to "https://video.vid3rb.com/"
                            )
                        }
                    )
                    success = true
                }
            }
        }
        return success
    }
}
