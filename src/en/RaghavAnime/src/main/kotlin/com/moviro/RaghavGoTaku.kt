package com.moviro

import com.moviro.lib.gotaku.GoTakuApi
import com.moviro.lib.raghavanime.GoTakuEpisodeData
import com.moviro.lib.raghavanime.RaghavGoTakuPlayback

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class RaghavGoTaku : MainAPI() {
    private val playback = RaghavGoTakuPlayback()
    override var mainUrl = "https://gotaku.to"
    override var name = "GoTaku"
    override var lang = "en"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA
    )

    override val mainPage = mainPageOf(
        "trending_day" to "Trending Today",
        "trending_week" to "Trending This Week",
        "latest" to "Recently Updated",
        "track:sub" to "Latest Sub",
        "track:dub" to "Latest Dub",
        "type:MOVIE" to "Anime Movies",
        "type:ONA" to "ONA"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        GoTakuApi.refreshDomain()
        mainUrl = GoTakuApi.site()
        val params = mutableMapOf(
            "sort" to "latest",
            "limit" to "28",
            "page" to page.toString()
        )
        when {
            request.data == "trending_day" || request.data == "trending_week" -> params["sort"] = request.data
            request.data.startsWith("track:") -> params["track"] = request.data.removePrefix("track:")
            request.data.startsWith("type:") -> params["type"] = request.data.removePrefix("type:")
        }
        val (titles, hasMore) = GoTakuApi.fetchTitles(params)
        val items = titles.mapNotNull { it.toSearchResponse() }
        return newHomePageResponse(request.name, items, hasNext = hasMore)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        if (query.isBlank()) return emptyList()
        GoTakuApi.refreshDomain()
        mainUrl = GoTakuApi.site()
        val (titles, _) = GoTakuApi.fetchTitles(mapOf("q" to query, "limit" to "28"))
        return titles.mapNotNull { it.toSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse? {
        GoTakuApi.refreshDomain()
        mainUrl = GoTakuApi.site()
        val titleId = url.substringAfter("title/").substringBefore("?").takeIf { it.isNotBlank() } ?: return null
        // the detail page and the episode list are separate calls, both go out together
        val (detail, episodes) = coroutineScope {
            val detailDeferred = async { GoTakuApi.fetchTitleDetail(titleId) }
            val episodesDeferred = async { GoTakuApi.fetchEpisodes(titleId) }
            detailDeferred.await() to episodesDeferred.await()
        }
        val title = detail?.name ?: return null
        if (episodes.isEmpty()) return null

        val poster = detail.poster_url
        val backdrop = detail.backdrop_url
        val plot = detail.synopsis?.takeIf { it.isNotBlank() }
        val year = detail.year
        val tags = detail.genres.orEmpty().mapNotNull { it.name }
        val duration = detail.duration_minutes?.takeIf { it > 0 }
        val rating = detail.age_rating

        val tvType = when (detail.format) {
            "OVA", "ONA", "SPECIAL" -> TvType.OVA
            else -> TvType.Anime
        }

        val subEpisodes = mutableListOf<Episode>()
        val dubEpisodes = mutableListOf<Episode>()
        for (entry in episodes) {
            val id = entry.id ?: continue
            val builder: (Episode).() -> Unit = {
                this.name = episodeDisplayName(entry)
                this.episode = entry.number
                this.posterUrl = entry.thumbnail_url
                this.description = buildString {
                    entry.is_filler?.let { if (it) append("Filler episode") }
                    entry.aired_at?.let {
                        if (isNotEmpty()) append(" | ")
                        append("Aired ${it.substringBefore("T")}")
                    }
                }.takeIf { it.isNotBlank() }
            }
            if (entry.sub == true) {
                subEpisodes.add(newEpisode(GoTakuEpisodeData(id, "hard_sub").toJson(), builder))
            }
            if (entry.dub == true) {
                dubEpisodes.add(newEpisode(GoTakuEpisodeData(id, "dub").toJson(), builder))
            }
        }
        if (subEpisodes.isEmpty() && dubEpisodes.isEmpty()) return null

        return newAnimeLoadResponse(title, url, tvType) {
            this.posterUrl = poster ?: backdrop
            this.backgroundPosterUrl = backdrop
            this.plot = plot
            this.tags = tags
            this.year = year
            this.duration = duration
            this.contentRating = rating
            if (subEpisodes.isNotEmpty()) addEpisodes(DubStatus.Subbed, subEpisodes)
            if (dubEpisodes.isNotEmpty()) addEpisodes(DubStatus.Dubbed, dubEpisodes)
        }
    }

    // a non numeric label like CAM marks a different cut of the episode
    private fun episodeDisplayName(entry: GoTakuApi.EpisodeEntry): String {
        val base = entry.name?.takeIf { it.isNotBlank() }
            ?: return "Episode ${entry.number ?: entry.label ?: ""}".trim()
        val label = entry.label ?: return base
        return if (base != label && !label.matches(Regex("""\d+"""))) "$base ($label)" else base
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@RaghavGoTaku.mainUrl
            name = this@RaghavGoTaku.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

    private fun GoTakuApi.TitleEntry.toSearchResponse(): SearchResponse? {
        val name = this.name ?: return null
        val id = this.id ?: return null
        val poster = this.poster_url ?: this.backdrop_url
        val tvType = when (this.format) {
            "OVA", "ONA", "SPECIAL" -> TvType.OVA
            else -> TvType.Anime
        }
        return newAnimeSearchResponse(name, "$mainUrl/title/$id", tvType) {
            this.posterUrl = poster
            this.year = this@toSearchResponse.year
            val subCount = this@toSearchResponse.episodes?.latest_sub
            val dubCount = this@toSearchResponse.episodes?.latest_dub
            addDubStatus(
                dubExist = (dubCount ?: 0) > 0,
                subExist = (subCount ?: 0) > 0,
                dubEpisodes = dubCount,
                subEpisodes = subCount
            )
        }
    }
}
