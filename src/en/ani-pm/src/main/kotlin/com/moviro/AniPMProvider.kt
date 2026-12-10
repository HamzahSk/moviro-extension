package com.moviro

import com.moviro.lib.anipm.*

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

class AniPMProvider : MainAPI() {
    private val playback = AniPMProviderPlayback()
    override var mainUrl = AniPMApi.url()
    override var name = "AniPM"
    override var lang = "en"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    private companion object {
        const val SETTLAR_REFERER = "https://embed.settlar.io/"
        const val MEGAPLAY_REFERER = "https://megaplay.buzz/"

        val genericEpisodeTitle = Regex("""^Episode \d+(\.\d+)?$""")
    }

    override val mainPage = mainPageOf(
        "trending" to "Trending",
        "popular" to "Popular",
        "score" to "Top Rated",
        "latest" to "Latest Episodes",
        "movies" to "Movies",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        AniPMApi.refreshDomain()
        mainUrl = AniPMApi.url()
        return when (request.data) {
            "latest" -> latestPage(page, request.name)
            "movies" -> browsePage("popular", page, "Movie", request.name)
            "trending", "popular", "score" -> browsePage(request.data, page, null, request.name)
            else -> newHomePageResponse(request.name, emptyList(), hasNext = false)
        }
    }

    private suspend fun browsePage(
        sort: String,
        page: Int,
        format: String?,
        sectionName: String
    ): HomePageResponse {
        val res = AniPMApi.browse(sort, page, format)
        val list = res?.items.orEmpty().mapNotNull { titleResponse(it) }
        return newHomePageResponse(sectionName, list, hasNext = res?.hasNextPage == true)
    }

    private suspend fun latestPage(page: Int, sectionName: String): HomePageResponse {
        val res = AniPMApi.latestEpisodes(page)
        val list = res?.items.orEmpty().mapNotNull { item ->
            val id = usableId(item.id, item.anilistId) ?: return@mapNotNull null
            val title = item.title?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            newAnimeSearchResponse(title, "$mainUrl|$id", TvType.Anime) {
                posterUrl = AniPMApi.absolute(item.poster)
                addDubStatus(dubExist = item.dub == true, subExist = item.sub == true)
            }
        }
        return newHomePageResponse(sectionName, list, hasNext = res?.hasNextPage == true)
    }

    // unclaimed releases ride a 1_000_000 id offset, the series endpoint only answers to the anilist id
    private fun usableId(id: Int?, anilistId: String?): Int? {
        if (id == null) return null
        if (id >= 1_000_000) return anilistId?.toIntOrNull() ?: id
        return id
    }

    private fun titleResponse(item: AniPMTitle): SearchResponse? {
        val id = usableId(item.id, item.anilistId) ?: return null
        val title = item.title?.takeIf { it.isNotBlank() } ?: return null
        return newAnimeSearchResponse(title, "$mainUrl|$id", TvType.Anime) {
            posterUrl = AniPMApi.absolute(item.poster)
            year = item.year
            addDubStatus(
                dubExist = (item.dubCount ?: 0) > 0,
                subExist = (item.subCount ?: 0) > 0
            )
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        AniPMApi.refreshDomain()
        mainUrl = AniPMApi.url()
        return AniPMApi.search(query).mapNotNull { titleResponse(it) }
    }

    private fun expandRanges(ranges: List<List<Int>>?): Set<Int> {
        if (ranges.isNullOrEmpty()) return emptySet()
        val out = mutableSetOf<Int>()
        for (range in ranges) {
            if (range.isEmpty()) continue
            val start = range[0]
            val end = range.getOrElse(1) { start }
            if (start > 0 && end >= start) out.addAll(start..end)
        }
        return out
    }

    private fun parseDuration(value: String?): Int? {
        if (value.isNullOrBlank()) return null
        val hours = Regex("(\\d+)\\s*hr").find(value)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val minutes = Regex("(\\d+)\\s*min").find(value)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (hours > 0 || minutes > 0) return hours * 60 + minutes
        return value.filter { it.isDigit() }.takeIf { it.isNotEmpty() }?.toInt()
    }

    override suspend fun load(url: String): LoadResponse? {
        AniPMApi.refreshDomain()
        mainUrl = AniPMApi.url()
        val id = url.substringAfterLast("|").trim().toIntOrNull() ?: return null
        val series = AniPMApi.series(id)
            ?: (id.takeIf { it >= 1_000_000 }?.let { AniPMApi.series(it - 1_000_000) })
            ?: return null
        val title = series.title?.takeIf { it.isNotBlank() } ?: return null

        val filler = AniPMApi.filler(series.anilistId, title)
        val fillerNumbers = expandRanges(filler?.filler)
        val mixedNumbers = expandRanges(filler?.mixed)
        val packages = AniPMApi.packages(series.anilistId)

        // the bootstrap call wants the id the series response names, which is
        // not the url id when an offset id had to be retried
        val seriesId = series.id ?: id

        fun episodeData(number: Int, dub: Boolean): String {
            val channel = if (dub) "dub" else "sub"
            val hard = packages?.episodes?.get(number.toString())
                ?.let { if (dub) it.dubhard == true else it.subhard == true } == true
            return "$mainUrl|$seriesId|$number|$channel|${if (hard) "hs" else ""}" +
                "|${series.anilistId.orEmpty()}|${series.malId.orEmpty()}"
        }

        fun episodeList(dub: Boolean): List<Episode> {
            return series.episodes.orEmpty().mapNotNull { ep ->
                val number = ep.number ?: return@mapNotNull null
                if (number < 1) return@mapNotNull null
                if (if (dub) ep.dub != true else ep.sub != true) return@mapNotNull null
                val mark = when (number) {
                    in fillerNumbers -> " (Filler)"
                    in mixedNumbers -> " (Mixed)"
                    else -> ""
                }
                val realName = ep.title?.takeIf { it.isNotBlank() && !genericEpisodeTitle.matches(it) }
                newEpisode(episodeData(number, dub)) {
                    this.name = realName?.let { "$it$mark" } ?: "Episode $number$mark"
                    this.episode = number
                    this.description = ep.description?.takeIf { it.isNotBlank() }
                    this.posterUrl = AniPMApi.absolute(ep.thumbnail)
                }
            }
        }

        val subEpisodes = episodeList(dub = false)
        val dubEpisodes = episodeList(dub = true)

        val format = series.type?.lowercase()
        val tvType = when {
            format == "movie" && dubEpisodes.isNotEmpty() -> TvType.Anime
            format == "movie" -> TvType.AnimeMovie
            format == "ova" || format == "ona" || format == "special" || format == "music" -> TvType.OVA
            else -> TvType.Anime
        }

        val statusLower = series.status?.lowercase()
        val showStatus = when {
            statusLower == null -> null
            statusLower.startsWith("releasing") || statusLower.startsWith("ongoing") ||
                statusLower.startsWith("currently") -> ShowStatus.Ongoing
            statusLower.startsWith("finished") || statusLower.startsWith("completed") -> ShowStatus.Completed
            else -> null
        }

        return newAnimeLoadResponse(title, url, tvType) {
            posterUrl = AniPMApi.absolute(series.poster)
            backgroundPosterUrl = AniPMApi.absolute(series.banner)
            year = series.year
            plot = series.synopsis?.replace(Regex("<[^>]*>"), "")
            tags = series.genres.orEmpty()
            series.score?.takeIf { it > 0 }?.let { score = Score.from10(it.toString()) }
            showStatus?.let { this.showStatus = it }
            duration = parseDuration(series.duration)
            contentRating = series.rating?.takeIf { it.isNotBlank() }
            series.anilistId?.toIntOrNull()?.let { addAniListId(it) }
            series.malId?.toIntOrNull()?.let { addMalId(it) }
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
            mainUrl = this@AniPMProvider.mainUrl
            name = this@AniPMProvider.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
