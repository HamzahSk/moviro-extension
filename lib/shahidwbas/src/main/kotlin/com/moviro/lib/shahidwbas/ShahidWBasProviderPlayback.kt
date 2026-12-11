package com.moviro.lib.shahidwbas

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import org.jsoup.Jsoup

class ShahidWBasProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 fun fixUrl(url: String): String {
        if (url.startsWith("//")) return "https:$url"
        if (url.startsWith("/")) return "$mainUrl$url"
        return url
    }

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val referer = data.replace("play.php", "watch.php")
        val document = app.get(data, referer = referer).document

        document.select("ul.list_servers li").forEach { li ->
            val serverName = li.select("strong").text().trim()
            val embedHtml = li.attr("data-embed")

            if (embedHtml.isNotEmpty()) {
                val iframeSrc = Jsoup.parseBodyFragment(embedHtml).selectFirst("iframe")?.attr("src") ?: return@forEach
                val finalIframeUrl = fixUrl(iframeSrc)

                if (finalIframeUrl.contains("liiivideo.com")) {
                    try {
                        val iframePage = app.get(finalIframeUrl, referer = data).text
                        val masterM3u8 = Regex("""file\s*:\s*"(.*?)"""").find(iframePage)?.groupValues?.get(1)

                        if (masterM3u8 != null) {
                            val m3u8Content = app.get(masterM3u8, referer = finalIframeUrl).text
                            val lines = m3u8Content.split("\n")
                            var currentRes = ""

                            lines.forEach { line ->
                                if (line.contains("RESOLUTION=")) {
                                    currentRes = line.substringAfter("RESOLUTION=").substringAfter("x").substringBefore(",")
                                } else if (line.contains(".m3u8")) {
                                    val absoluteUrl = if (line.startsWith("http")) line
                                    else masterM3u8.substringBeforeLast("/") + "/" + line

                                    callback.invoke(
                                        newExtractorLink(
                                            name = "VipServer $currentRes" + "p",
                                            source = "VipServer",
                                            url = absoluteUrl,
                                        ) {
                                            this.referer = finalIframeUrl
                                            quality =
                                                currentRes.toIntOrNull() ?: Qualities.Unknown.value
                                        }
                                    )
                                }
                            }
                        }
                    } catch (e: Exception) {}
                } else {
                    loadExtractor(finalIframeUrl, data, subtitleCallback, callback)
                }
            }
        }
        return true
    }
}
