package com.moviro.lib.anihosts

import com.lagradost.api.Log
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.addAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.addMalId
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap




    class EpEntry(
        val mal: String,
        val ep: String,
        val title: String?,
        val number: Double,
        val thumb: String?,
        val season: Int
    )


class AniHostsProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // newEpisode prefixes the marker with mainUrl through fixUrl
        var clean = data.trim()
        if (clean.startsWith(mainUrl)) clean = clean.removePrefix(mainUrl)
        clean = clean.trimStart('/')
        if (!clean.startsWith("anihosts|")) return false

        val parts = clean.split("|")
        if (parts.size < 4) return false
        val mal = parts[1]
        val episode = parts[2]
        val audio = if (parts[3] == "dub") "dub" else "sub"
        val anilist = parts.getOrNull(4)?.takeIf { it.isNotBlank() && it != "0" }
        if (mal.isBlank() || episode.isBlank()) return false

        val seenSubUrls = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        var found = false
        coroutineScope {
            val jobs = listOf(
                async(Dispatchers.IO) {
                    try {
                        AniHostsSources.kaze(mal, episode, anilist, seenSubUrls, subtitleCallback, callback)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.d(name, "kaze: ${e.message}")
                        false
                    }
                },
                async(Dispatchers.IO) {
                    try {
                        AniHostsSources.edge(mal, episode, audio, seenSubUrls, subtitleCallback, callback)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.d(name, "edge: ${e.message}")
                        false
                    }
                },
                async(Dispatchers.IO) {
                    try {
                        AniHostsSources.megaplay(mal, episode, audio, anilist, seenSubUrls, subtitleCallback, callback)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.d(name, "megaplay: ${e.message}")
                        false
                    }
                }
            )
            jobs.forEach { job -> found = job.await() || found }
        }
        return found
    }

}
