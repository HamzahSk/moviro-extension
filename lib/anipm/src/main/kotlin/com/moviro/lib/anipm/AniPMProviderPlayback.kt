package com.moviro.lib.anipm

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
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.LoadResponse.Companion.addAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.addMalId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap





class AniPMProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    companion object {
        const val SETTLAR_REFERER = "https://embed.settlar.io/"
        const val MEGAPLAY_REFERER = "https://megaplay.buzz/"

        val genericEpisodeTitle = Regex("""^Episode \d+(\.\d+)?$""")
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val parts = data.split("|")
        if (parts.size < 4) return false
        val seriesId = parts[1].toIntOrNull() ?: return false
        val episode = parts[2].toIntOrNull() ?: return false
        val channel = if (parts[3] == "dub") "dub" else "sub"
        val hardAvailable = parts.getOrNull(4) == "hs"
        val anilistId = parts.getOrNull(5).orEmpty()
        val malId = parts.getOrNull(6).orEmpty()

        val bootstrap = AniPMApi.bootstrap(seriesId, episode, channel)
        val selection = bootstrap?.settlarSelection?.takeIf { it.isNotBlank() }

        val seenLinks = ConcurrentHashMap.newKeySet<String>()
        val seenSubUrls = ConcurrentHashMap.newKeySet<String>()
        val seenSubLabels = ConcurrentHashMap.newKeySet<String>()

        val tasks = mutableListOf<suspend () -> Boolean>()
        tasks.add {
            emitSettlar(
                selection, episode, channel, name,
                seenLinks, seenSubUrls, seenSubLabels,
                subtitleCallback, callback
            )
        }
        // burned in subtitle channel, only a handful of titles carry it
        if (hardAvailable) {
            tasks.add {
                emitSettlar(
                    selection, episode, "${channel}hard", "AniPm Hardsub ($channel)",
                    seenLinks, seenSubUrls, seenSubLabels,
                    subtitleCallback, callback
                )
            }
        }

        if (anilistId.isNotBlank()) {
            tasks.add {
                emitBetaServer(anilistId, episode, channel, seenLinks, callback)
            }
        }
        tasks.add {
            emitBackup(
                bootstrap?.backupEmbed, anilistId, malId, episode, channel,
                seenLinks, seenSubUrls, seenSubLabels,
                subtitleCallback, callback
            )
        }

        val results = coroutineScope {
            tasks.map { async { it() } }.awaitAll()
        }
        return results.any { it }
    }

    suspend fun emitSubtitle(
        label: String,
        url: String,
        headers: Map<String, String>,
        seenUrls: MutableSet<String>,
        seenLabels: MutableSet<String>,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        if (!url.startsWith("http")) return
        if (!seenUrls.add(url)) return
        if (!seenLabels.add(label.trim().lowercase())) return
        try {
            subtitleCallback.invoke(newSubtitleFile(label, url) {
                this.headers = headers
            })
        } catch (_: Exception) {}
    }

    suspend fun emitSettlar(
        selection: String?,
        episode: Int,
        channel: String,
        label: String,
        seenLinks: MutableSet<String>,
        seenSubUrls: MutableSet<String>,
        seenSubLabels: MutableSet<String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (selection == null) {
            return false
        }

        val embedUrl = AniPMApi.settlarSession(selection, episode, channel) ?: return false
        val stream = AniPMApi.settlarResolve(embedUrl) ?: return false
        val master = stream.source?.takeIf { it.startsWith("http") } ?: return false

        val playHeaders = mapOf(
            "User-Agent" to AniPMApi.USER_AGENT,
            "Referer" to SETTLAR_REFERER
        )

        stream.subtitles.orEmpty().forEach { sub ->
            emitSubtitle(
                sub.label ?: "Subtitle",
                sub.url.orEmpty(),
                playHeaders, seenSubUrls, seenSubLabels, subtitleCallback
            )
        }

        if (seenLinks.add(master)) {
            callback.invoke(
                newExtractorLink(name, "$label 1080p", master, type = ExtractorLinkType.M3U8) {
                    referer = SETTLAR_REFERER
                    quality = Qualities.P1080.value
                    headers = playHeaders
                }
            )
        }
        return true
    }

    // the beta server's single master carries an audio rendition per language,
    // so one link serves every track and the player picks the audio
    suspend fun emitBetaServer(
        anilistId: String,
        episode: Int,
        channel: String,
        seenLinks: MutableSet<String>,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val info = AniPMApi.betaServer(anilistId) ?: return false
        if (info.available != true) return false
        if (episode !in (info.episodes ?: emptyList())) return false
        if (channel == "dub" && info.dub != true) return false
        if (channel == "sub" && info.sub != true) return false

        // /watch/{slug}-{id} flips into /hls/{id}-{slug}/E####/master.m3u8
        val watchPath = info.path?.removePrefix("/watch/")?.takeIf { it.isNotBlank() } ?: return false
        val split = watchPath.lastIndexOf('-')
        if (split <= 0) return false
        val origin = (info.origin ?: return false).removeSuffix("/")
        val slug = watchPath.substring(0, split)
        val betaId = watchPath.substring(split + 1)
        val masterUrl = "$origin/hls/$betaId-$slug/E${"%04d".format(episode)}/master.m3u8"

        val master = AniPMApi.betaMasterVerified(masterUrl, "$origin/") ?: return false
        if (!seenLinks.add(master)) return true

        val playHeaders = mapOf(
            "User-Agent" to AniPMApi.USER_AGENT,
            "Referer" to "$origin/"
        )
        callback.invoke(
            newExtractorLink(name, "AniPm- Multi audio 1080p", master, type = ExtractorLinkType.M3U8) {
                referer = "$origin/"
                quality = Qualities.P1080.value
                headers = playHeaders
            }
        )
        return true
    }

    suspend fun emitBackup(
        backupEmbed: AniPMBackupEmbed?,
        anilistId: String,
        malId: String,
        episode: Int,
        channel: String,
        seenLinks: MutableSet<String>,
        seenSubUrls: MutableSet<String>,
        seenSubLabels: MutableSet<String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val candidates = mutableListOf<String>()
        if (backupEmbed?.available == true) {
            backupEmbed.url?.takeIf { it.startsWith("http") }?.let { candidates.add(it) }
        }
        // megaplay also serves ani and mal style addresses when the site lists no backup
        if (anilistId.isNotBlank()) {
            candidates.add("https://megaplay.buzz/stream/ani/$anilistId/$episode/$channel")
        }
        if (malId.isNotBlank()) {
            candidates.add("https://megaplay.buzz/stream/mal/$malId/$episode/$channel")
        }

        val playHeaders = mapOf(
            "User-Agent" to AniPMApi.USER_AGENT,
            "Referer" to MEGAPLAY_REFERER
        )

        for (embedUrl in candidates) {
            val stream = MegaPlayBackup.resolveStream(embedUrl, "$mainUrl/") ?: continue
            for ((label, url) in stream.subtitles) {
                emitSubtitle(label, url, playHeaders, seenSubUrls, seenSubLabels, subtitleCallback)
            }
            MegaPlayBackup.emitVariantLinks(
                name, "MegaPlay", stream.m3u8, MEGAPLAY_REFERER, playHeaders, seenLinks, callback,
                singleLink = true
            )
            return true
        }
        return false
    }

}
