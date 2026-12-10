package com.moviro.lib.raghavanime

import com.moviro.lib.animehosts.*
import com.moviro.lib.megaplay.MegaPlayHelper
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.Jsoup
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException




    data class AjaxResponse(
        val status: Any? = null,
        val result: String? = null
    )


    data class SourceResponse(
        val status: Any? = null,
        val result: SourceResult? = null
    )


    data class SourceResult(
        val url: String? = null,
        val server: Int? = null,
        val skip_data: SkipData? = null,
        val sources: List<Any>? = null,
        val tracks: List<Any>? = null
    )


    data class SkipData(
        val intro: List<Int>? = null,
        val outro: List<Int>? = null
    )


class AniWavesPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val serverNames = mapOf(
        "4" to "Vidplay",
        "1" to "BYFMS",
        "2" to "DGHG",
        "12" to "MyCloud"
    )

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = coroutineScope {
        val parts = data.split("|")
        if (parts.size < 4) return@coroutineScope false

        val dubOrSub = parts[1]
        val animeId = parts[2]
        val epNum = parts[3]
        val dataIds = parts[4].replace("&amp;", "&")
        val watchUrl = parts[0]

        val serverResponse = app.get(
            "$mainUrl/ajax/server/list?servers=$dataIds",
            headers = mapOf(
                "X-Requested-With" to "XMLHttpRequest",
                "Referer" to watchUrl
            )
        ).parsed<AjaxResponse>()

        if (serverResponse.status?.toString() != "200" || serverResponse.result.isNullOrEmpty()) return@coroutineScope false

        val serverDoc = Jsoup.parse(serverResponse.result)

        val targetTypes = when (dubOrSub) {
            "dub" -> listOf("dub")
            "sub" -> listOf("sub", "ssub")
            else -> listOf("sub", "ssub", "dub")
        }

        var foundAnySources = false
        val seenUrls = mutableSetOf<String>()
        val linkCallback: (ExtractorLink) -> Unit = { link ->
            synchronized(seenUrls) {
                foundAnySources = true
            }
            callback(link)
        }

        val serversToLoad = mutableListOf<Triple<String, String, String>>()

        for (targetType in targetTypes) {
            val typeSection = serverDoc.selectFirst(".type[data-type=$targetType]") ?: continue
            for (serverLi in typeSection.select("li[data-link-id]")) {
                val linkId = serverLi.attr("data-link-id")
                val svId = serverLi.attr("data-sv-id")
                val serverName = serverLi.text().trim()
                val displayName = serverNames[svId] ?: serverName

                if (linkId.isNotEmpty()) {
                    serversToLoad.add(Triple(linkId, displayName, targetType))
                }
            }
        }

        if (serversToLoad.isEmpty()) return@coroutineScope false

        val deferreds = serversToLoad.map { (linkId, displayName, targetType) ->
            async {
                try {
                    val sourceResponse = app.get(
                        "$mainUrl/ajax/sources?id=$linkId&asi=0&autoPlay=0",
                        headers = mapOf(
                            "X-Requested-With" to "XMLHttpRequest",
                            "Referer" to watchUrl
                        )
                    ).parsed<SourceResponse>()

                    if (sourceResponse.status?.toString() != "200") return@async
                    val embedUrl = sourceResponse.result?.url ?: return@async
                    if (embedUrl.isEmpty()) return@async

                    val isNew = synchronized(seenUrls) {
                        seenUrls.add(embedUrl)
                    }
                    if (!isNew) return@async

                    val loaded = when {
                        embedUrl.contains("megaplay") -> {
                            val stream = MegaPlayHelper.resolveStream(embedUrl, watchUrl, "AniWaves")
                            if (stream != null) {
                                MegaPlayHelper.emitLinks(
                                    "AniWaves $displayName",
                                    "$displayName (${targetType.uppercase()})",
                                    stream.m3u8,
                                    embedUrl,
                                    stream.subtitles,
                                    subtitleCallback,
                                    linkCallback,
                                    audioType = targetType
                                )
                            } else {
                                false
                            }
                        }
                        embedUrl.contains("echovideo") || embedUrl.contains("weneverbeenfree.com") || embedUrl.contains("filemoon") || embedUrl.contains("mfw09.org") || embedUrl.contains("myvidplay.com") || embedUrl.contains("playmogo") -> {
                            AniWavesWebView("$displayName (${targetType.uppercase()})", embedUrl.baseUrl()).getUrl(embedUrl, watchUrl, subtitleCallback, linkCallback)
                            true
                        }
                        else -> {
                            loadExtractor(embedUrl, watchUrl, subtitleCallback, linkCallback)
                        }
                    }
                    if (loaded) {
                        synchronized(seenUrls) {
                            foundAnySources = true
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            }
        }

        deferreds.awaitAll()
        return@coroutineScope foundAnySources
    }

    fun String.baseUrl(): String {
        return Regex("""https?://[^/]+""").find(this)?.value ?: mainUrl
    }

}
