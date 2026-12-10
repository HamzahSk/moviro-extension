package com.moviro.lib.nineanime

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import org.jsoup.Jsoup
import android.util.Base64
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope





class NineAnimePlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = coroutineScope {
        val res = try {
            app.get(data)
        } catch (_: Exception) {
            return@coroutineScope false
        }
        val doc = res.document

        // gogo mirrors wrap the real embeds one level deeper, one iframe per server variant
        val embedUrls = doc.select("select.mirror option").mapNotNull { opt ->
            val b64Value = opt.attr("value")
            if (b64Value.isBlank() || b64Value == "...") return@mapNotNull null
            val decodedIframe = try {
                String(Base64.decode(b64Value, Base64.DEFAULT), Charsets.UTF_8)
            } catch (_: Exception) {
                null
            } ?: return@mapNotNull null
            Jsoup.parse(decodedIframe).selectFirst("iframe")?.attr("src")
        }.flatMap { iframeUrl ->
            if (iframeUrl.contains("gogoanime.me.uk/newplayer.php")) {
                val playerHtml = try {
                    app.get(iframeUrl, headers = mapOf("Referer" to data)).text
                } catch (_: Exception) {
                    ""
                }
                val innerSrcs = Jsoup.parse(playerHtml).select("iframe")
                    .map { it.attr("src") }.filter { it.isNotBlank() }
                if (innerSrcs.isNotEmpty()) innerSrcs else listOf(iframeUrl)
            } else {
                listOf(iframeUrl)
            }
        }.distinct()

        val results = embedUrls.map { embedUrl ->
            async {
                try {
                    resolveAndExtract(embedUrl, data, subtitleCallback, callback)
                } catch (_: Exception) {
                    false
                }
            }
        }
        results.awaitAll().any { it }
    }

    suspend fun resolveAndExtract(
        iframeUrl: String,
        refererUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var embedUrl = iframeUrl
        if (iframeUrl.contains("gogoanime.me.uk/newplayer.php")) {
            val playerPage = try {
                app.get(iframeUrl, headers = mapOf("Referer" to refererUrl)).text
            } catch (_: Exception) {
                return false
            }
            embedUrl = Jsoup.parse(playerPage).selectFirst("iframe")?.attr("src") ?: return false
        }

        return try {
            when {
                embedUrl.contains("plyr.php#") -> {
                    val b64 = embedUrl.substringAfter("#").substringBefore("#")
                    val decodedUrl = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                    if (decodedUrl.isNotBlank()) {
                        callback(
                            newExtractorLink(
                                "KiwiK",
                                "KiwiK",
                                decodedUrl,
                                if (decodedUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                            ) {
                                this.referer = "https://gogoanime.me.uk/"
                            }
                        )
                        true
                    } else {
                        false
                    }
                }
                embedUrl.contains("megaplay.buzz") -> {
                    NineAnimeMegaPlay().getUrl(embedUrl, iframeUrl, subtitleCallback, callback)
                    true
                }
                embedUrl.contains("vidmoly.biz") -> {
                    NineAnimeVidmoly().getUrl(embedUrl, iframeUrl, subtitleCallback, callback)
                    true
                }
                embedUrl.contains("bysesayeveum.com") -> {
                    NineAnimeMoon().getUrl(embedUrl, iframeUrl, subtitleCallback, callback)
                    true
                }
                else -> {
                    loadExtractor(embedUrl, refererUrl, subtitleCallback, callback)
                }
            }
        } catch (_: Exception) {
            false
        }
    }

}
