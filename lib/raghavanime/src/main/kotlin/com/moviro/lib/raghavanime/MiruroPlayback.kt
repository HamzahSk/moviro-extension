package com.moviro.lib.raghavanime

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
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.LoadResponse.Companion.addAniListId
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.Score
import android.content.Context





class MiruroPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    companion object {

        var context: Context? = null
    }

    val providerDisplayNames = mapOf(
        "kiwi" to "AnimePahe",
        "pewe" to "AniDB",
        "bonk" to "AnimeDao",
        "bee"  to "AniKoto",
        "ally" to "AllManga",
        "hop"  to "KickAssAnime",
        "moo"  to "AnimeGG",
        "nun"  to "Nun",
        "bun"  to "Bun",
        "twin" to "Twin",
        "cog"  to "Cog"
    )

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        val parts = data.split("|")
        if (parts.size < 3) return false

        val dubOrSub = parts[0]
        val anilistId = parts[1].toIntOrNull()
        val providerEntries = parts.drop(2)

        var foundAnySources = false
        val seenUrls = mutableSetOf<String>()

        for (entry in providerEntries) {

            val colonParts = entry.split(":")
            if (colonParts.size < 3) {

                if (colonParts.size == 2) {
                    val provider = colonParts[0]
                    val episodeId = colonParts[1]
                    val category = dubOrSub
                    processProvider(provider, episodeId, category, anilistId, seenUrls, subtitleCallback, callback)?.let {
                        foundAnySources = true
                    }
                }
                continue
            }
            val provider = colonParts[0]

            val category = colonParts.last()
            val episodeId = colonParts.drop(1).dropLast(1).joinToString(":")

            if (provider.isEmpty() || episodeId.isEmpty() || category.isEmpty()) continue

            processProvider(provider, episodeId, category, anilistId, seenUrls, subtitleCallback, callback)?.let {
                foundAnySources = true
            }
        }
        return foundAnySources
    }

    suspend fun processProvider(
        provider: String,
        episodeId: String,
        category: String,
        anilistId: Int?,
        seenUrls: MutableSet<String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean? {
        val displayName = providerDisplayNames[provider] ?: provider

        try {
            val queryMap = mutableMapOf<String, Any>(
                "episodeId" to episodeId,
                "provider" to provider,
                "category" to category
            )
            if (anilistId != null) {
                queryMap["anilistId"] = anilistId
            }

            val sourcesJson = miruroPipeRequest("sources", queryMap)
            val sourcesData = parseJson<MiruroSourcesResponse>(sourcesJson)
            val streams = sourcesData.streams ?: return null

            var found = false

            for (stream in streams.filter { it.type == "hls" && !it.url.isNullOrEmpty() }) {
                val m3u8Url = stream.url ?: continue
                if (!seenUrls.add(m3u8Url)) continue

                val referer = stream.referer ?: "$mainUrl/"
                val quality = qualityFromString(stream.quality)
                val qualityLabel = stream.quality ?: "Auto"
                val fansubLabel = if (!stream.fansub.isNullOrEmpty()) " [${stream.fansub}]" else ""
                val userAgent = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

                callback.invoke(
                    newExtractorLink(
                        source = "Miruro",
                        name = "$displayName$fansubLabel - $qualityLabel",
                        url = m3u8Url,
                        type = ExtractorLinkType.M3U8
                    ) {
                        this.quality = quality
                        this.headers = mapOf(
                            "Referer" to referer,
                            "User-Agent" to userAgent
                        )
                    }
                )
                found = true
            }

            for (stream in streams.filter { it.type == "mp4" && !it.url.isNullOrEmpty() }) {
                val mp4Url = stream.url ?: continue
                if (!seenUrls.add(mp4Url)) continue

                val referer = stream.referer ?: "$mainUrl/"
                val qualityLabel = stream.quality ?: "SD"

                callback.invoke(
                    newExtractorLink(
                        source = "Miruro",
                        name = "$displayName (MP4) - $qualityLabel",
                        url = mp4Url,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = qualityFromString(stream.quality)
                        this.headers = mapOf(
                            "Referer" to referer,
                            "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        )
                    }
                )
                found = true
            }

            for (stream in streams.filter { it.type == "embed" && !it.url.isNullOrEmpty() }) {
                val embedUrl = stream.url ?: continue
                if (!seenUrls.add(embedUrl)) continue

                val referer = stream.referer ?: "$mainUrl/"
                try {
                    if (embedUrl.contains("megaplay.buzz") || embedUrl.contains("megaplay")) {
                        MiruroMegaPlay().getUrl(embedUrl, referer, subtitleCallback, callback)
                        found = true
                    } else if (embedUrl.contains("vidwish.live") || embedUrl.contains("vidwish")) {
                        MiruroVidWish().getUrl(embedUrl, referer, subtitleCallback, callback)
                        found = true
                    } else {
                        try {
                            loadExtractor(embedUrl, referer, subtitleCallback, callback)
                            found = true
                        } catch (e: Exception) {
                            val host = try { java.net.URL(embedUrl).host } catch (_: Exception) { "" }
                            if (host.isNotEmpty()) {
                                MiruroWebView(host, "https://$host").getUrl(embedUrl, referer, subtitleCallback, callback)
                                found = true
                            }
                        }
                    }
                } catch (e: Exception) { e.message }
            }

            sourcesData.subtitles?.forEach { sub ->
                if (!sub.url.isNullOrEmpty()) {
                    subtitleCallback.invoke(SubtitleFile(sub.lang ?: "English", sub.url))
                }
            }

            return if (found) true else null
        } catch (e: Exception) {
            return null
        }
    }


}
