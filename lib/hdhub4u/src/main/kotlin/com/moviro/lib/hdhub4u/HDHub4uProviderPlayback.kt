package com.moviro.lib.hdhub4u

import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.newSubtitleFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger





class HDHub4uProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun currentDomain(): String {
        return try {
            HdhubSources.domain()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.d(name, "domain: ${e.message}")
            mainUrl
        }
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val marker = "#hdhubep="
        val postUrl: String
        val markerValue: String?
        if (marker in data) {
            postUrl = data.substringBefore(marker)
            markerValue = data.substringAfter(marker)
        } else {
            postUrl = data
            markerValue = null
        }

        val base = currentDomain()
        val html = try {
            HdhubSources.page(postUrl, "$base/")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.d(name, "loadLinks: ${e.message}")
            null
        } ?: return false
        val detail = HdhubPages.parseDetail(Jsoup.parse(html, postUrl), postUrl) ?: return false
        val entries = when (markerValue) {
            null, "pack" -> detail.packEntries
            else -> {
                val episode = markerValue.toIntOrNull()
                val matched = detail.entries.filter { it.episode == episode }
                if (matched.isNotEmpty()) matched else detail.packEntries
            }
        }
        if (entries.isEmpty()) return false

        val seen = Collections.synchronizedSet(mutableSetOf<String>())
        val subtitles = Collections.synchronizedSet(mutableSetOf<String>())
        val emitted = AtomicInteger(0)
        val lock = Any()

        coroutineScope {
            val gate = Semaphore(8)
            entries.map { entry ->
                async {
                    gate.withPermit {
                        try {
                            for (resolved in HdhubSources.resolveEntry(entry, base)) {
                                if (!seen.add(resolved.url)) continue
                                val link = newExtractorLink(
                                    source = name,
                                    name = "${entry.quality} ${resolved.name}".trim(),
                                    url = resolved.url,
                                    type = if (resolved.isM3u8) {
                                        ExtractorLinkType.M3U8
                                    } else {
                                        ExtractorLinkType.VIDEO
                                    }
                                ) {
                                    val urlQuality = HdhubPages.qualityOf(resolved.url)
                                    this.quality = if (urlQuality > 0) urlQuality else entry.qualityInt
                                    this.headers = resolved.headers +
                                        mapOf("User-Agent" to HdhubSources.UA)
                                    this.referer = resolved.headers["Referer"] ?: "$base/"
                                }
                                synchronized(lock) { callback.invoke(link) }
                                emitted.incrementAndGet()
                                resolved.subtitle?.let { subtitle ->
                                    if (subtitles.add(subtitle)) {
                                        val file = newSubtitleFile("English", subtitle)
                                        synchronized(lock) { subtitleCallback.invoke(file) }
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            Log.d(name, "resolve: ${e.message}")
                        }
                    }
                }
            }.awaitAll()
        }
        return emitted.get() > 0
    }

}
