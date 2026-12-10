package com.moviro

import com.moviro.lib.raghavanime.*

import android.util.Base64
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class RaghavXanime : MainAPI() {
    private val playback = RaghavXanimePlayback()
    override var mainUrl = "https://xanime.me"
    override var name = "Xanime"
    override var lang = "en"
    override val hasMainPage = false
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    override suspend fun search(query: String): List<SearchResponse> {
        RaghavXanimeApi.refreshDomain()
        mainUrl = RaghavXanimeApi.host()
        return RaghavXanimeApi.search(query).mapNotNull {
            newAnimeSearchResponse(it.title, it.aniId, tvTypeOf(it.types)) {
                this.posterUrl = it.poster
                this.year = it.year
            }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        RaghavXanimeApi.refreshDomain()
        mainUrl = RaghavXanimeApi.host()
        // cloudstream can glue mainUrl in front of the id, only the tail is the ani id
        val aniId = url.substringBefore('?').substringAfterLast('/')
            .takeIf { it.isNotBlank() } ?: return null
        val detail = RaghavXanimeApi.detail(aniId) ?: return null

        val episodes = RaghavXanimeApi.episodes(aniId)
        val siteType = tvTypeOf(detail.types)

        val subEps = ArrayList<Episode>()
        val dubEps = ArrayList<Episode>()
        for (ep in episodes) {
            val hasSub = ep.audio.any { it == "sub" }
            val hasDub = ep.audio.any { it == "dub" }
            val hasRaw = ep.audio.any { it == "raw" }
            val number = if (ep.index > 0) ep.index else subEps.size + dubEps.size + 1
            if (hasSub || (!hasDub && hasRaw)) {
                val audio = if (hasSub) "sub" else "raw"
                subEps.add(newEpisode(episodeData(ep.epId, audio)) {
                    this.episode = number
                    this.name = ep.title
                })
            }
            if (hasDub) {
                dubEps.add(newEpisode(episodeData(ep.epId, "dub")) {
                    this.episode = number
                    this.name = ep.title
                })
            }
        }

        // dual audio movies are typed as anime so the sub/dub switcher stays reachable
        val tvType = if (siteType == TvType.AnimeMovie && dubEps.isNotEmpty()) {
            TvType.Anime
        } else {
            siteType
        }

        return newAnimeLoadResponse(detail.title, aniId, tvType) {
            this.posterUrl = detail.poster
            this.plot = detail.description
            this.year = detail.year
            this.showStatus = when (detail.status) {
                "currently_airing" -> ShowStatus.Ongoing
                "finished_airing" -> ShowStatus.Completed
                else -> null
            }
            addEpisodes(DubStatus.Subbed, subEps)
            if (dubEps.isNotEmpty()) addEpisodes(DubStatus.Dubbed, dubEps)
        }
    }

    // the audio tab rides along in the id so loadLinks only emits matching streams
    private fun episodeData(epId: String, audio: String): String = "$epId|$audio"

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@RaghavXanime.mainUrl
            name = this@RaghavXanime.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

    private fun tvTypeOf(types: List<String>): TvType = when {
        types.any { it.equals("Movie", true) } -> TvType.AnimeMovie
        types.any {
            it.equals("OVA", true) || it.equals("ONA", true) || it.equals("Special", true)
        } -> TvType.OVA
        else -> TvType.Anime
    }

}
