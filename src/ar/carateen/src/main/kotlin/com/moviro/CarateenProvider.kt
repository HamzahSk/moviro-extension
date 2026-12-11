package com.moviro

import com.moviro.lib.carateenplayback.*

import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newLiveSearchResponse
import com.lagradost.cloudstream3.newLiveStreamLoadResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class CarateenProvider : MainAPI() {
    private val legacy = LegacyCarateen()

    private val playback by lazy { CarateenProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var name = "Carateen"
    override var mainUrl = "https://carateen.tv"
    override var lang = "ar"
    override val supportedTypes =
        setOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.Cartoon, TvType.Live)
    override val hasMainPage = true

    override val mainPage = mainPageOf(
        "legacy" to "Carateen — الأرشيف",
        "sp" to "سبيستون غو",
        "tg" to "كرتون أيام زمان",
        "live" to "البث المباشر",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data == "legacy") return legacy.getMainPage(page, request)
        with(playback) {
        if (request.data == "live") {
            val items = getChannels().mapNotNull { it.toLiveSearch() }
            return newHomePageResponse(request.name, items, false)
        }
        val items = getShows(request.data).mapNotNull { it.toSearch(request.data) }
        return newHomePageResponse(request.name, items, false)
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val current = listOf("sp", "tg").flatMap { kind ->
            getShows(kind)
                .filter { it.title(kind)?.contains(q, ignoreCase = true) == true }
                .mapNotNull { it.toSearch(kind) }
                .take(40) // keep both catalogs visible in the results
        }
        val old = try { legacy.search(query).orEmpty() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
        return (current + old).distinctBy { it.url }
    } }

    override suspend fun load(url: String): LoadResponse? {
        if (url.contains("/watch/")) return legacy.load(url)
        with(playback) {
        val parts = url.substringAfter("$mainUrl/").split("|")
        val kind = parts.getOrNull(0) ?: return null
        val showId = parts.getOrNull(1) ?: return null

        if (kind == "live") {
            val channel = getChannels().firstOrNull { it.str("id") == showId } ?: return null
            val channelName = channel.str("name") ?: return null
            return newLiveStreamLoadResponse(channelName, url, url) {
                this.posterUrl = channel.str("logo")
                    ?.let { if (it.startsWith("http")) it else "$mainUrl$it" }
            }
        }
        val show = getShows(kind).firstOrNull { it.str("id") == showId } ?: return null
        val title = show.title(kind) ?: return null
        val poster = show.poster(kind)
        val plot = show.plot(kind)
        val score = show.str("rating")?.toDoubleOrNull()?.let { Score.from5(it) }
        val tags = listOfNotNull(show.str(if (kind == "sp") "planet_name" else "category"))

        if (show.isMovie(kind)) {
            return newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = plot
                this.score = score
                this.tags = tags
                this.year = show.year(kind)
            }
        }

        val episodes = fetchEpisodes(kind, showId).mapNotNull { ep ->
            val epId = ep.episodeId(kind) ?: return@mapNotNull null
            newEpisode("$kind|$showId|$epId") {
                this.name = ep.str(if (kind == "sp") "pref" else "title")
                this.episode = ep.str(if (kind == "sp") "number" else "order_id")?.toIntOrNull()
                this.posterUrl = ep.episodePoster(kind) ?: poster
                if (kind == "sp") this.description = ep.str("season") // arc name, e.g. "آرك زعيم الدمار بيروس"
            }
        }

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
            this.posterUrl = poster
            this.plot = plot
            this.score = score
            this.tags = tags
            this.year = show.year(kind)
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        if (!data.contains("|")) return legacy.loadLinks(data, isCasting, subtitleCallback, callback)
        return playback.loadLinks(data, isCasting, subtitleCallback, callback)
    }

    private suspend fun getShows(kind: String): List<JsonObject> = with(playback) {  shows[kind] ?: run {
        val path = if (kind == "sp") "/api/sp/tvshows" else "/api/tvshows"
        val list = (get(path) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
        if (list.isNotEmpty()) shows[kind] = list
        list
    } }

    /** Unwraps the AES envelope; plain JSON is returned as is. */

    private fun JsonObject.title(kind: String) = with(playback) {  str(if (kind == "sp") "name" else "title") }

    private fun JsonObject.poster(kind: String) = with(playback) {
        if (kind == "sp") str("cover_full_path")
        else str("poster_cover")?.let { "$mainUrl/assets/img/posters/$it" } }

    private fun JsonObject.plot(kind: String) = with(playback) {  str(if (kind == "sp") "pref" else "description") }

    private fun JsonObject.year(kind: String) = with(playback) {
        if (kind == "sp") null else str("release_year")?.take(4)?.toIntOrNull() }

    private fun JsonObject.isMovie(kind: String) = with(playback) {
        if (kind == "sp") str("is_movie") == "1" else str("episodes_count") == "1" }

    private fun JsonObject.episodePoster(kind: String) = with(playback) {
        if (kind == "sp") str("cover_full_path")
        else str("thumbnail")?.let { "$mainUrl/assets/img/thumbnails/$it" } }

    private fun JsonObject.toSearch(kind: String): SearchResponse? { with(playback) {
        val id = str("id") ?: return null
        val title = title(kind) ?: return null
        val poster = poster(kind)
        val score = str("rating")?.toDoubleOrNull()?.let { Score.from5(it) }
        val data = "$kind|$id"

        return if (isMovie(kind)) {
            newMovieSearchResponse(title, data, TvType.Movie) {
                this.posterUrl = poster
                this.score = score
            }
        } else {
            newTvSeriesSearchResponse(title, data, TvType.TvSeries) {
                this.posterUrl = poster
                this.score = score
            }
        }
    } }

    private fun JsonObject.toLiveSearch(): SearchResponse? { with(playback) {
        val id = str("id") ?: return null
        val channelName = str("name") ?: return null
        return newLiveSearchResponse(channelName, "live|$id") {
            this.posterUrl = str("logo")?.let { if (it.startsWith("http")) it else "$mainUrl$it" }
        }
    } }
}
