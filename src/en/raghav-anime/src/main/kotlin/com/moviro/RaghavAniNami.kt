package com.moviro

import com.moviro.lib.remotedomains.FirebaseDomainHelper
import com.moviro.lib.raghavanime.*

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.CancellationException

class RaghavAniNami : MainAPI() {
    private val playback = RaghavAniNamiPlayback()
    override var mainUrl = "https://www.aninami.site"
    override var name = "AniNami"
    override val hasMainPage = false
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    private val apiHeaders = mapOf(
        "Accept" to "application/json",
        "Referer" to "$mainUrl/"
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    override suspend fun load(url: String): LoadResponse? {
        mainUrl = FirebaseDomainHelper.getDomain("aninami") ?: mainUrl
        val anilistId = Regex("""/anime/(\d+)""").find(url)?.groupValues?.get(1)?.toIntOrNull()
            ?: return null

        val epsText = try {
            app.get("$mainUrl/api/episodes/$anilistId", headers = apiHeaders).textLarge
        } catch (e: Exception) {
            return null
        }
        val providers = try {
            parseJson<EpisodesResponse>(epsText).results?.providers ?: emptyMap()
        } catch (e: Exception) {
            return null
        }

        val subIdsByNumber = sortedMapOf<Int, MutableList<String>>()
        val dubIdsByNumber = sortedMapOf<Int, MutableList<String>>()

        for ((provName, prov) in providers) {
            try {
                prov.episodes?.sub?.forEach { ep ->
                    val num = ep.number ?: return@forEach
                    val id = ep.id ?: return@forEach
                    subIdsByNumber.getOrPut(num) { mutableListOf() }.add(id)
                }
                prov.episodes?.dub?.forEach { ep ->
                    val num = ep.number ?: return@forEach
                    val id = ep.id ?: return@forEach
                    dubIdsByNumber.getOrPut(num) { mutableListOf() }.add(id)
                }
            } catch (e: Throwable) { if (e is CancellationException) throw e }
        }

        val subEpisodes = subIdsByNumber.map { (num, ids) ->
            newEpisode("sub|${ids.joinToString(";;")}") {
                this.episode = num
                this.name = "Episode $num"
            }
        }
        val dubEpisodes = dubIdsByNumber.map { (num, ids) ->
            newEpisode("dub|${ids.joinToString(";;")}") {
                this.episode = num
                this.name = "Episode $num"
            }
        }

        return newAnimeLoadResponse("AniNami", url, TvType.Anime) {
            if (subEpisodes.isNotEmpty()) addEpisodes(DubStatus.Subbed, subEpisodes)
            if (dubEpisodes.isNotEmpty()) addEpisodes(DubStatus.Dubbed, dubEpisodes)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@RaghavAniNami.mainUrl
            name = this@RaghavAniNami.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
