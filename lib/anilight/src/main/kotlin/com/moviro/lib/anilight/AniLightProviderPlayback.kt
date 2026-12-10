package com.moviro.lib.anilight

import com.lagradost.api.Log
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDate
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone





class AniLightProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    companion object {
        const val TAG = "AniLight"
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val ref = try {
            parseJson<AniLightEpisodeData>(data)
        } catch (e: Exception) {
            Log.d(TAG, "episode data parse: ${e.message}")
            return false
        }
        val animeId = ref.animeId ?: return false
        val episode = ref.episode ?: return false
        val language = if (ref.audio == "dub") "dub" else "sub"
        val audioLabel = if (language == "dub") "DUB" else "SUB"

        val seenSubs = mutableSetOf<String>()
        val seenLinks = mutableSetOf<String>()
        var emitted = false

        // the site's own library, one row per quality, direct mp4 files
        val own = AniLightApi.sources(animeId, episode, language, backup = false)
        own?.sources.orEmpty().forEach { entry ->
            val token = entry.tokens().firstOrNull() ?: return@forEach
            val streamUrl = AniLightApi.resolveStream(token) ?: return@forEach
            if (!seenLinks.add(streamUrl)) return@forEach
            val height = qualityHeight(entry.quality)
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = buildString {
                        append("AniLight ").append(audioLabel)
                        height?.let { append(" ${it}p") }
                    },
                    url = streamUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    height?.let { quality = it }
                }
            )
            emitted = true
        }
        own?.tracks.orEmpty().let { emitSubtitles(it, seenSubs, subtitleCallback) }

        // the megaplay scraped mirrors, hls playlists behind the same balancer
        val backup = AniLightApi.sources(animeId, episode, language, backup = true)
        backup?.sources.orEmpty().forEach { entry ->
            val tokens = entry.tokens()
            val results = coroutineScope {
                tokens.mapIndexed { index, token ->
                    async(Dispatchers.IO) {
                        val streamUrl = AniLightApi.resolveStream(token) ?: return@async null
                        val master = AniLightApi.hlsMaster(streamUrl) ?: return@async null
                        index to master
                    }
                }
            }.mapNotNull { it.await() }

            results.sortedBy { it.first }.forEach { (_, master) ->
                val (url, maxHeight) = master
                if (!seenLinks.add(url)) return@forEach
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = buildString {
                            append("MegaPlay ").append(audioLabel)
                            maxHeight?.let { append(" ${it}p") } ?: append(" HLS")
                        },
                        url = url,
                        type = ExtractorLinkType.M3U8
                    ) {
                        maxHeight?.let { quality = it }
                    }
                )
                emitted = true
            }
        }
        backup?.tracks.orEmpty().let { emitSubtitles(it, seenSubs, subtitleCallback) }

        return emitted
    }

    // only caption rows are kept, sprite tracks cannot be played by the player
    suspend fun emitSubtitles(
        tracks: List<CaptionTrack>,
        seen: MutableSet<String>,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        tracks.forEach { track ->
            if (track.kind != null && track.kind != "captions") return@forEach
            val token = track.url?.takeIf { it.isNotBlank() } ?: return@forEach
            val rawLabel = track.label?.takeIf { it.isNotBlank() }
                ?: track.lang?.takeIf { it.isNotBlank() }
                ?: return@forEach
            val label = SubtitleLabels.prettify(rawLabel)
            if (label.isBlank() || !seen.add(label.lowercase())) return@forEach
            try {
                subtitleCallback.invoke(
                    newSubtitleFile(label, AniLightApi.captionsUrl(token))
                )
            } catch (e: Exception) {
                Log.d(TAG, "subtitle emit: ${e.message}")
            }
        }
    }

    // quality labels arrive as pixel heights like 1080p or 1036p
    fun qualityHeight(label: String?): Int? {
        val digits = label?.filter { it.isDigit() } ?: return null
        return digits.toIntOrNull()?.takeIf { it in 100..4320 }
    }

}
