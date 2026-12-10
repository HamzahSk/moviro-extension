package com.moviro.lib.reanime

import com.moviro.lib.flixcloud.FlixDownload
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.addAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.addMalId
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDate
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean




    data class EpisodeRef(
        val slug: String,
        val ep: Int,
        val lang: String,
        val anilistId: Int?,
        val tmdbId: Int?,
        val season: Int?
    )


class ReAnimeProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val ref = try {
            parseJson<EpisodeRef>(data)
        } catch (_: Exception) {
            null
        } ?: return false
        if (ref.ep <= 0) return false

        val servers = ReAnimeApi.flixServers(ref.anilistId, ref.tmdbId, ref.season, ref.ep)
        if (servers.isEmpty()) return false

        // Every server of an episode (HD-1/HD-2, sub/dub) points at the same flixcloud file:
        // one MKV with both the Japanese and English audio and all subtitles inside
        val embeds = servers.mapNotNull { s ->
            s.dataLink?.takeIf { it.startsWith("http") && FlixDownload.embedId(it) != null }
        }.distinctBy { FlixDownload.embedId(it) }

        val any = AtomicBoolean(false)

        coroutineScope {
            embeds.map { embedUrl ->
                async {
                    val file = FlixDownload.resolve(embedUrl) ?: return@async
                    any.set(true)
                    val label = "Re:ANIME - Sub & Dub" + (file.size?.let { " ($it)" } ?: "")
                    callback.invoke(
                        newExtractorLink(label, label, file.url, type = ExtractorLinkType.VIDEO) {
                            file.quality?.let { this.quality = it }
                            this.headers = file.headers
                        }
                    )
                }
            }
        }.forEach { it.join() }

        return any.get()
    }

}
