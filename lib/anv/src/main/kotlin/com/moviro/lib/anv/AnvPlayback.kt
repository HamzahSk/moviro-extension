package com.moviro.lib.anv

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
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
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.LoadResponse.Companion.addMalId
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.Score
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

@JsonIgnoreProperties(ignoreUnknown = true)
data class AnvEpData(
    val id: Int? = null,
    val malId: Int? = null,
    val slug: String? = null,
    val episode: Int? = null,
    val variant: String? = null
)





class AnvPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val ep = try {
            parseJson<AnvEpData>(data)
        } catch (_: Exception) {
            return false
        }
        val n = ep.episode ?: return false
        val id = ep.id ?: return false
        val slug = ep.slug ?: return false
        val pageUrl = "$mainUrl/anime/$slug-episode-$n"

        val resp = AnvApi.episode(id, ep.malId, n, pageUrl) ?: return false
        if (resp.status != "ready") return false

        val wanted = when (ep.variant) {
            "dub" -> listOf("dub")
            "both" -> listOf("sub", "dub")
            else -> listOf("sub")
        }

        val cookie = AnvSession.current()
        val reqHeaders = AnvApi.plainHeaders() + buildMap<String, String> {
            if (cookie != null) put("Cookie", cookie)
            put("Referer", pageUrl)
        }

        class Pending(val variantLabel: String, val label: String, val url: String, val tracks: List<AnvTrack>)

        val pending = mutableListOf<Pending>()
        val seenUrls = HashMap<String, Int>()
        for (variant in resp.variants.orEmpty()) {
            val vid = variant.id ?: continue
            if (vid !in wanted) continue
            val variantLabel = if (vid == "dub") "Dub" else "Sub"
            for (source in variant.sources.orEmpty()) {
                val stream = AnvApi.absolute(source.url) ?: continue
                val label = source.label?.trim() ?: continue
                // pear and banana share one stream and the player drops a link whose
                // url was handed in already, so repeats carry a marker the cdn ignores
                val repeat = seenUrls[stream] ?: 0
                val url = if (repeat == 0) stream else stream + (if ('?' in stream) "&" else "?") + "f=$repeat"
                seenUrls[stream] = repeat + 1
                pending.add(Pending(variantLabel, label, url, source.tracks.orEmpty()))
            }
        }

        val qualities = coroutineScope {
            pending.map { p -> async { AnvApi.masterQuality(p.url, pageUrl) } }.awaitAll()
        }

        val seenSubs = mutableSetOf<String>()
        var found = false
        pending.forEachIndexed { i, p ->
            callback(
                newExtractorLink(
                    "Anv",
                    "${p.variantLabel} - ${p.label}",
                    p.url,
                    ExtractorLinkType.M3U8
                ) {
                    this.quality = qualities[i] ?: 0
                    this.headers = reqHeaders
                }
            )
            found = true
            for (track in p.tracks) {
                val trackUrl = AnvApi.absolute(track.src) ?: continue
                if (seenSubs.add(trackUrl)) {
                    subtitleCallback(
                        newSubtitleFile(AnvApi.trackName(track), trackUrl) {
                            this.headers = reqHeaders
                        }
                    )
                }
            }
        }
        return found
    }

}
