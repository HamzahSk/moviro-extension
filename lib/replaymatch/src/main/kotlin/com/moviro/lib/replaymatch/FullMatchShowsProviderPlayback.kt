package com.moviro.lib.replaymatch

import android.content.Context
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import org.jsoup.nodes.Element
import java.net.URLEncoder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import com.lagradost.cloudstream3.utils.*

data class MainCategory(val name: String, val url: String, val key: String)
class FullMatchShowsProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val context: Context, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(data).document
        var foundLinks = false

        document.select("iframe").forEach { iframe ->
            val src = fixUrl(iframe.attr("src").ifBlank { iframe.attr("data-src") })
            if (src.isNotEmpty() && !src.contains("facebook.com") && !src.contains("google") && !src.startsWith("about:")) {
                if (processUrlForM3u8(src, data, subtitleCallback, callback)) foundLinks = true
            }
        }

        document.select("a.myButton").forEach { button ->
            val btnUrl = fixUrl(button.attr("href"))
            val btnText = button.text().trim().ifEmpty { "Direct Stream" }

            if (btnUrl.isNotEmpty() && btnUrl != data) {
                if (processUrlForM3u8(btnUrl, data, subtitleCallback, callback, btnText)) foundLinks = true
            }
        }

        return foundLinks
    }

 suspend fun processUrlForM3u8(
        url: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        namePrefix: String = "Direct Stream"
    ): Boolean {
        return try {
            val response = app.get(url, referer = referer)
            val html = response.text
            var found = false
            val plInitRegex = Regex("""pl\.init\(['"](.*?)['"]\)""")
            val match = plInitRegex.find(html)

            if (match != null) {
                var m3u8Url = match.groupValues[1]
                if (m3u8Url.startsWith("//")) {
                    m3u8Url = "https:$m3u8Url"
                }

                if (m3u8Url.isNotEmpty()) {
                    callback.invoke(
                        newExtractorLink(
                            source = this.name,
                            name = namePrefix,
                            url = m3u8Url,
                        ) {
                            this.referer = url
                            quality = Qualities.P720.value
                        }
                    )
                    found = true
                }
            }
            if (!found) {
                found = loadExtractor(url, referer, subtitleCallback, callback)
            }

            found
        } catch (e: Exception) {
            false
        }
    }

 fun fixUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> mainUrl.trimEnd('/') + trimmed
            else -> mainUrl.trimEnd('/') + "/" + trimmed
        }
    }
}
