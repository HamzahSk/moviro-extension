package com.moviro

import com.moviro.lib.roarzone.*

import com.lagradost.cloudstream3.Actor
import com.lagradost.cloudstream3.ActorData
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchQuality
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.AppUtils
import com.lagradost.cloudstream3.utils.ExtractorLink
import java.net.URLEncoder

class RoarZoneProvider : MainAPI() {
    private val playback = RoarZonePlayback({ mainUrl }, { name })

    override var mainUrl = "http://160.187.56.254:8096"
    override var name = "(BDIX) RoarZone"
    override var lang = "bn"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val hasQuickSearch = false
    override val hasChromecastSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.Cartoon,
        TvType.AsianDrama,
        TvType.Documentary,
        TvType.Others
    )

    override val mainPage = mainPageOf(
        "462860" to "Trending Movies",
        "462862" to "Trending Series",
        "276190" to "English Movies",
        "264103" to "Hindi Movies",
        "268386" to "South Indian Movies",
        "268388" to "Korean Movies",
        "329966" to "Animation Movies",
        "275358" to "Foreign Movies",
        "268390" to "Spanish Movies",
        "233902" to "TV Shows",
        "459899" to "TV Series Hindi",
        "313375" to "TV Series Korean",
        "276418" to "TV Shows Bangla"
    )

    private val itemFields =
        "PrimaryImageAspectRatio,ProductionYear,CommunityRating,Genres,MediaSources"
    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val limit = 30
        val startIndex = ((page - 1).coerceAtLeast(0)) * limit
        val resp = playback.embyRequest(
            pathBuilder = { userId ->
                "/Users/$userId/Items" +
                    "?ParentId=${request.data}" +
                    "&Recursive=true" +
                    "&IncludeItemTypes=Movie,Series" +
                    "&SortBy=DateCreated,SortName" +
                    "&SortOrder=Descending" +
                    "&StartIndex=$startIndex" +
                    "&Limit=$limit" +
                    "&Fields=$itemFields"
            },
            cacheTimeMinutes = 15
        )
        if (resp.code !in 200..299) {
            throw ErrorLoadingException("Failed to load ${request.name} (HTTP ${resp.code})")
        }
        val data = AppUtils.parseJson<EmbyItemsResponse>(resp.text)
        val items = data.items.mapNotNull(::toSearchResponse)
        val hasNext = (startIndex + data.items.size) < data.totalRecordCount
        return newHomePageResponse(request.name, items, hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val resp = playback.embyRequest(
            pathBuilder = { userId ->
                "/Users/$userId/Items" +
                    "?SearchTerm=$encoded" +
                    "&Recursive=true" +
                    "&IncludeItemTypes=Movie,Series" +
                    "&Limit=40" +
                    "&Fields=$itemFields"
            },
            cacheTimeMinutes = 0
        )
        if (resp.code !in 200..299) return emptyList()
        return AppUtils.parseJson<EmbyItemsResponse>(resp.text)
            .items
            .mapNotNull(::toSearchResponse)
    }

    override suspend fun load(url: String): LoadResponse {
        val itemId = playback.extractItemId(url)
            ?: throw ErrorLoadingException("Invalid RoarZone item URL: $url")

        val itemResp = playback.embyRequest(
            pathBuilder = { userId -> "/Users/$userId/Items/$itemId" },
            cacheTimeMinutes = 15
        )
        if (itemResp.code !in 200..299) {
            throw ErrorLoadingException("Failed to load item $itemId (HTTP ${itemResp.code})")
        }
        val item = AppUtils.parseJson<EmbyItem>(itemResp.text)
        val canonicalUrl = itemWebUrl(item.id)
        val poster = buildPosterUrl(item, maxHeight = 900)
        val backdrop = buildBackdropUrl(item, maxWidth = 1280)
        val tags = item.genres
            .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
            .distinct()
            .takeIf { it.isNotEmpty() }
        val actors = buildActors(item)
        val recommendations = fetchRecommendations(item.id)
        val trailers = buildTrailerUrls(item)
        val plot = buildPlot(item)
        val ratingScore = item.communityRating?.let { Score.from10(it) }

        return if (item.type.equals("Series", ignoreCase = true)) {
            val episodes = fetchSeriesEpisodes(item.id)
            newTvSeriesLoadResponse(item.name, canonicalUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.year = item.productionYear
                this.plot = plot
                this.tags = tags
                this.score = ratingScore
                if (actors.isNotEmpty()) this.actors = actors
                if (recommendations.isNotEmpty()) this.recommendations = recommendations
                if (trailers.isNotEmpty()) addTrailer(trailers)
            }
        } else {
            newMovieLoadResponse(item.name, canonicalUrl, TvType.Movie, item.id) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.year = item.productionYear
                this.plot = plot
                this.duration = ticksToMinutes(item.runTimeTicks)
                this.tags = tags
                this.score = ratingScore
                if (actors.isNotEmpty()) this.actors = actors
                if (recommendations.isNotEmpty()) this.recommendations = recommendations
                if (trailers.isNotEmpty()) addTrailer(trailers)
            }
        }
    }

    private suspend fun fetchSeriesEpisodes(seriesId: String): List<com.lagradost.cloudstream3.Episode> {
        val epResp = playback.embyRequest(
            pathBuilder = { userId ->
                "/Shows/$seriesId/Episodes" +
                    "?UserId=$userId" +
                    "&Fields=Overview,RunTimeTicks,MediaSources" +
                    "&Limit=2000"
            },
            cacheTimeMinutes = 15
        )
        if (epResp.code !in 200..299) return emptyList()
        val epData = AppUtils.parseJson<EmbyItemsResponse>(epResp.text)
        return epData.items.mapIndexed { idx, ep ->
            newEpisode(ep.id) {
                this.name = ep.name.trim().takeIf { it.isNotEmpty() }
                this.season = ep.parentIndexNumber ?: 1
                this.episode = ep.indexNumber ?: (idx + 1)
                this.description = ep.overview?.trim()?.takeIf { it.isNotEmpty() }
                this.runTime = ticksToMinutes(ep.runTimeTicks)
            }
        }
    }

    private suspend fun fetchRecommendations(itemId: String): List<SearchResponse> {
        return try {
            val resp = playback.embyRequest(
                pathBuilder = { userId ->
                    "/Items/$itemId/Similar?UserId=$userId&Limit=12&Fields=$itemFields"
                },
                cacheTimeMinutes = 30
            )
            if (resp.code !in 200..299) return emptyList()
            AppUtils.parseJson<EmbyItemsResponse>(resp.text)
                .items
                .mapNotNull(::toSearchResponse)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun toSearchResponse(item: EmbyItem): SearchResponse? {
        if (item.id.isBlank() || item.name.isBlank()) return null
        val url = itemWebUrl(item.id)
        val poster = buildPosterUrl(item, maxHeight = 600)
        val quality = inferSearchQuality(item)

        return if (item.type.equals("Series", ignoreCase = true)) {
            newTvSeriesSearchResponse(item.name, url, TvType.TvSeries) {
                this.posterUrl = poster
                this.quality = quality
            }
        } else if (item.type.equals("Movie", ignoreCase = true)) {
            newMovieSearchResponse(item.name, url, TvType.Movie) {
                this.posterUrl = poster
                this.year = item.productionYear
                this.quality = quality
            }
        } else {
            null
        }
    }

    private fun buildPosterUrl(item: EmbyItem, maxHeight: Int): String? {
        item.imageTags?.primary?.takeIf { it.isNotBlank() }?.let { tag ->
            return "$mainUrl/Items/${item.id}/Images/Primary?tag=$tag&maxHeight=$maxHeight&quality=90"
        }
        item.imageTags?.thumb?.takeIf { it.isNotBlank() }?.let { tag ->
            return "$mainUrl/Items/${item.id}/Images/Thumb?tag=$tag&maxHeight=$maxHeight&quality=90"
        }
        item.backdropImageTags.firstOrNull()?.takeIf { it.isNotBlank() }?.let { tag ->
            return "$mainUrl/Items/${item.id}/Images/Backdrop/0?tag=$tag&maxHeight=$maxHeight&quality=90"
        }
        item.imageTags?.banner?.takeIf { it.isNotBlank() }?.let { tag ->
            return "$mainUrl/Items/${item.id}/Images/Banner?tag=$tag&maxHeight=$maxHeight&quality=90"
        }
        return null
    }

    private fun buildBackdropUrl(item: EmbyItem, maxWidth: Int): String? {
        val tag = item.backdropImageTags.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return "$mainUrl/Items/${item.id}/Images/Backdrop/0?tag=$tag&maxWidth=$maxWidth&quality=90"
    }

    private fun buildActors(item: EmbyItem): List<ActorData> {
        return item.people
            .filter { person ->
                person.name.isNotBlank() &&
                    (person.type == null || person.type.equals("Actor", ignoreCase = true))
            }
            .take(20)
            .map { person ->
                val imgUrl = person.primaryImageTag?.takeIf { it.isNotBlank() && person.id.isNotBlank() }?.let { tag ->
                    "$mainUrl/Items/${person.id}/Images/Primary?tag=$tag&maxHeight=400&quality=90"
                }
                ActorData(
                    actor = Actor(person.name, imgUrl),
                    roleString = person.role?.trim()?.takeIf { it.isNotEmpty() }
                )
            }
    }

    private fun buildTrailerUrls(item: EmbyItem): List<String> {
        return item.remoteTrailers
            .mapNotNull { trailer ->
                val raw = trailer.url?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                if (raw.startsWith("http://", ignoreCase = true)) {
                    "https://${raw.substring(7)}"
                } else {
                    raw
                }
            }
            .distinct()
    }

    private fun buildPlot(item: EmbyItem): String? {
        val metaLines = buildList {
            item.officialRating?.trim()?.takeIf { it.isNotEmpty() }?.let { add("Rated: $it") }
            val ms = item.mediaSources.firstOrNull()
            val videoInfo = ms?.mediaStreams
                ?.firstOrNull { it.type.equals("Video", ignoreCase = true) }
                ?.displayTitle
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val containerInfo = item.container?.uppercase()?.takeIf { it.isNotEmpty() }
            val formatLine = listOfNotNull(videoInfo, containerInfo).joinToString(" · ")
            if (formatLine.isNotEmpty()) add("Format: $formatLine")

            val audioLangs = ms?.mediaStreams
                ?.filter { it.type.equals("Audio", ignoreCase = true) }
                ?.mapNotNull { it.displayLanguage?.trim()?.takeIf(String::isNotEmpty) ?: it.language?.uppercase() }
                ?.distinct()
                ?.takeIf { it.isNotEmpty() }
            audioLangs?.let { add("Audio: ${it.joinToString(", ")}") }
        }

        val sections = buildList {
            if (metaLines.isNotEmpty()) add(metaLines.joinToString("<br>"))
            item.overview?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        return sections.joinToString("<br><br>").ifEmpty { null }
    }

    private fun inferSearchQuality(item: EmbyItem): SearchQuality? {
        val height = item.mediaSources
            .firstOrNull()
            ?.mediaStreams
            ?.firstOrNull { it.type.equals("Video", ignoreCase = true) }
            ?.height
            ?: return null
        return when {
            height >= 2160 -> SearchQuality.FourK
            height >= 720 -> SearchQuality.HD
            else -> null
        }
    }

    private fun itemWebUrl(itemId: String): String = "$mainUrl/web/index.html#!/item?id=$itemId"

    private fun ticksToMinutes(ticks: Long?): Int? {
        if (ticks == null || ticks <= 0L) return null
        val mins = (ticks / 600_000_000L).toInt()
        return mins.takeIf { it > 0 }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.resolve(data, isCasting, subtitleCallback, callback)
}
