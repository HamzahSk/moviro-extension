package com.moviro

import com.moviro.lib.raghavanime.*

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.api.Log
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDate
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class RaghavAniLight : MainAPI() {
    private val playback = RaghavAniLightPlayback()
    override var mainUrl = "https://anilight.live"
    override var name = "AniLight"
    override var lang = "en"
    override val hasMainPage = false
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    override suspend fun search(query: String): List<SearchResponse> {
        RaghavAniLightApi.refreshDomain()
        mainUrl = RaghavAniLightApi.site()
        return RaghavAniLightApi.search(query).mapNotNull { media ->
            val slug = media.slug?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = media.title?.display() ?: return@mapNotNull null
            newAnimeSearchResponse(title, "$mainUrl/anime/$slug", tvTypeOf(media.format)) {
                this.posterUrl = media.coverImage?.best()
                this.year = media.seasonYear
                this.otherName = media.title?.romaji
                media.averageScore?.let { score = Score.from100(it) }
            }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        RaghavAniLightApi.refreshDomain()
        mainUrl = RaghavAniLightApi.site()
        val slug = url.trimEnd('/').substringAfterLast("/").takeIf { it.isNotBlank() } ?: return null
        val anime = RaghavAniLightApi.animeDetail(slug) ?: return null
        val title = anime.title?.display() ?: return null
        val animeId = anime.id ?: return null

        val watch = RaghavAniLightApi.watch(slug)
        val entries = watch?.episodes.orEmpty()

        val hasDub = entries.any { it.dub == true }
        val hasSub = entries.any { it.sub == true }

        // the app hides the sub dub switcher on movie types, so dual audio movies stay regular anime
        val tvType = when {
            anime.format == "MOVIE" && hasDub -> TvType.Anime
            else -> tvTypeOf(anime.format)
        }

        val subEpisodes = if (hasSub) {
            entries.filter { it.sub == true }.map { it.toEpisode(animeId, "sub") }
        } else {
            emptyList()
        }
        val dubEpisodes = if (hasDub) {
            entries.filter { it.dub == true }.map { it.toEpisode(animeId, "dub") }
        } else {
            emptyList()
        }

        val showStatus = when (anime.status) {
            "RELEASING" -> ShowStatus.Ongoing
            "FINISHED" -> ShowStatus.Completed
            else -> null
        }

        val response = newAnimeLoadResponse(title, "$mainUrl/anime/$slug", tvType) {
            this.engName = anime.title?.english
            this.japName = anime.title?.romaji ?: anime.title?.native
            this.posterUrl = anime.coverImage?.best()
            this.backgroundPosterUrl = anime.bannerImage?.takeIf { it.isNotBlank() }
            this.plot = anime.description?.let(::stripHtml)
            this.tags = anime.genres.orEmpty()
            this.year = anime.seasonYear
            this.duration = anime.duration
            this.showStatus = showStatus
            anime.averageScore?.let { score = Score.from100(it) }
            if (subEpisodes.isNotEmpty()) addEpisodes(DubStatus.Subbed, subEpisodes)
            if (dubEpisodes.isNotEmpty()) addEpisodes(DubStatus.Dubbed, dubEpisodes)
        }
        return response
    }

    private fun tvTypeOf(format: String?): TvType = when (format) {
        "MOVIE" -> TvType.AnimeMovie
        "OVA", "ONA", "SPECIAL" -> TvType.OVA
        else -> TvType.Anime
    }

    private fun AniLightEpisode.toEpisode(animeId: Int, audio: String): Episode {
        val num = number ?: 1
        val data = AniLightEpisodeData(
            animeId = animeId,
            episode = num,
            audio = audio
        ).toJson()
        return newEpisode(data) {
            this.episode = num
            // blank names fall back to the plain number so the row never shows gaps
            this.name = title?.takeIf { it.isNotBlank() } ?: "Episode $num"
            this.posterUrl = img?.takeIf { it.startsWith("http") }
            this.description = buildString {
                if (isFiller == true) append("Filler episode")
                airedAt?.let {
                    if (isNotEmpty()) append(" | ")
                    append("Aired ${it.substringBefore("T").take(10)}")
                }
                description?.takeIf { it.isNotBlank() }?.let {
                    if (isNotEmpty()) append(" | ")
                    append(stripHtml(it))
                }
            }.takeIf { it.isNotBlank() }
            parseAirDate(airedAt)?.let { addDate(it) }
        }
    }

    private fun parseAirDate(raw: String?): Date? {
        if (raw.isNullOrBlank()) return null
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            sdf.parse(raw.substringBefore("T").take(10))
        } catch (e: Exception) {
            null
        }
    }

    private fun stripHtml(html: String): String =
        html.replace(Regex("<br\\s*/?>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .trim()

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@RaghavAniLight.mainUrl
            name = this@RaghavAniLight.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
