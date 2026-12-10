package com.moviro

import com.moviro.lib.movy.MovyExtractor
import com.moviro.lib.movy.VideasyServer

import android.util.Base64
import android.util.Log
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
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.SubtitleHelper
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Movy — movy.sx. TMDB-keyed movies, series and anime. Metadata comes from the
 * site's TMDB proxy (db.wecollege.net); playback is resolved through the Movy
 * lanes (api.wecollege.net) and mvm1 decrypted by [MovyExtractor].
 */
class Movy : MainAPI() {
    override var mainUrl = "https://movy.sx"
    override var name = "Movy"
    override var lang = "all"
    override val hasMainPage = true
    override val hasQuickSearch = true
    override val supportedTypes =
        setOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.AnimeMovie)

    private val apiUrl = "https://db.wecollege.net/3"
    private val headers = MovyExtractor.apiHeaders

    override val mainPage = mainPageOf(
        "trending" to "Trending This Week",
        "popular_movies" to "Popular Movies",
        "popular_tv" to "Popular TV Shows",
        "latest_movies" to "Latest Movies",
        "latest_tv" to "Latest TV Shows",
        "top_rated_movies" to "Top Rated Movies",
        "top_rated_tv" to "Top Rated TV Shows",
        "anime_popular" to "Popular Anime",
        "anime_latest" to "Latest Anime",
    )

    // ============================== Catalog ===============================

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val dto = runCatching {
            app.get(categoryUrl(request.data, page), headers = headers)
                .parsedSafe<MediaPageDto>()
        }.getOrNull() ?: MediaPageDto()

        val items = dto.results.mapNotNull { it.toSearchResponse() }
        return newHomePageResponse(request.name, items, dto.page < dto.totalPages)
    }

    private fun categoryUrl(category: String, page: Int): String {
        val language = "language=en-US"
        val date = today()
        val path = when (category) {
            "trending" -> "trending/all/week?$language"
            "popular_movies" -> "discover/movie?$language&sort_by=popularity.desc"
            "popular_tv" -> "discover/tv?$language&sort_by=popularity.desc"
            "latest_movies" ->
                "discover/movie?$language&sort_by=primary_release_date.desc" +
                    "&vote_count.gte=50&primary_release_date.lte=$date"
            "latest_tv" ->
                "discover/tv?$language&sort_by=first_air_date.desc" +
                    "&vote_count.gte=50&first_air_date.lte=$date"
            "top_rated_movies" ->
                "discover/movie?$language&sort_by=vote_average.desc&vote_count.gte=200"
            "top_rated_tv" ->
                "discover/tv?$language&sort_by=vote_average.desc&vote_count.gte=200"
            "anime_popular" ->
                "discover/tv?$language&sort_by=popularity.desc&with_genres=16" +
                    "&with_original_language=ja"
            "anime_latest" ->
                "discover/tv?$language&sort_by=first_air_date.desc&with_genres=16" +
                    "&with_original_language=ja&first_air_date.lte=$date"
            else -> "trending/all/week?$language"
        }
        return "$apiUrl/$path&page=$page"
    }

    // =============================== Search ===============================

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.startsWith("http", ignoreCase = true)) {
            return searchUrl(trimmed)
        }
        if (trimmed.isBlank()) return emptyList()

        val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
        val dto = runCatching {
            app.get("$apiUrl/search/multi?language=en-US&page=1&query=$encoded", headers = headers)
                .parsedSafe<MediaPageDto>()
        }.getOrNull() ?: return emptyList()

        return dto.results
            .filter { it.mediaType == "movie" || it.mediaType == "tv" }
            .mapNotNull { it.toSearchResponse() }
    }

    private suspend fun searchUrl(url: String): List<SearchResponse> {
        val (type, id) = parseMediaUrl(url) ?: return emptyList()

        val item = if (type == "movie") {
            val detail = fetchMovie(id) ?: return emptyList()
            mediaItemOf(
                id = detail.id,
                mediaType = "movie",
                title = detail.title,
                posterPath = detail.posterPath,
                date = detail.releaseDate,
                voteAverage = detail.voteAverage,
                countries = detail.countries,
                genreIds = emptyList(),
            )
        } else {
            val detail = fetchTv(id) ?: return emptyList()
            mediaItemOf(
                id = detail.id,
                mediaType = "tv",
                title = detail.name,
                posterPath = detail.posterPath,
                date = detail.firstAirDate,
                voteAverage = detail.voteAverage,
                countries = detail.countries,
                genreIds = emptyList(),
            )
        }
        return listOfNotNull(item.toSearchResponse())
    }

    private fun MediaItemDto.toSearchResponse(defaultType: String? = null): SearchResponse? {
        if (id <= 0) return null
        val type = mediaType ?: defaultType ?: if (title != null) "movie" else "tv"
        if (type != "movie" && type != "tv") return null
        val url = fixUrl("/$type/$id")
        val score = voteAverage?.takeIf { it > 0.0 }?.let { Score.from10(it) }

        return when {
            type == "movie" && isAnime -> newMovieSearchResponse(realTitle, url, TvType.AnimeMovie) {
                this.posterUrl = posterUrl()
                this.year = realYear
                this.score = score
            }
            type == "movie" -> newMovieSearchResponse(realTitle, url, TvType.Movie) {
                this.posterUrl = posterUrl()
                this.year = realYear
                this.score = score
            }
            isAnime -> newTvSeriesSearchResponse(realTitle, url, TvType.Anime) {
                this.posterUrl = posterUrl()
                this.year = realYear
                this.score = score
            }
            else -> newTvSeriesSearchResponse(realTitle, url, TvType.TvSeries) {
                this.posterUrl = posterUrl()
                this.year = realYear
                this.score = score
            }
        }
    }

    private fun MediaItemDto.posterUrl(): String? =
        posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }

    private fun mediaItemOf(
        id: Int,
        mediaType: String,
        title: String,
        posterPath: String?,
        date: String?,
        voteAverage: Double,
        countries: List<String>,
        genreIds: List<Int>,
    ) = MediaItemDto(
        id = id,
        posterPath = posterPath,
        mediaType = mediaType,
        title = if (mediaType == "movie") title else null,
        name = if (mediaType == "tv") title else null,
        releaseDate = if (mediaType == "movie") date else null,
        firstAirDate = if (mediaType == "tv") date else null,
        voteAverage = voteAverage,
        originCountries = countries,
        genreIds = genreIds,
    )

    // ================================ Load ================================

    // CloudStream passes absolute search URLs; older saved entries may be relative.
    private fun parseMediaUrl(url: String): Pair<String, Int>? {
        val path = runCatching { URI(url).path }.getOrNull()?.trim('/') ?: return null
        val match = Regex("""^(movie|tv)/(\d+)(?:/|$)""").find(path) ?: return null
        val id = match.groupValues[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
        return match.groupValues[1] to id
    }

    override suspend fun load(url: String): LoadResponse? {
        val (type, id) = parseMediaUrl(url) ?: return null

        return when (type) {
            "movie" -> loadMovie(id)
            "tv" -> loadTv(id)
            else -> null
        }
    }

    private suspend fun loadMovie(id: Int): LoadResponse? {
        val movie = fetchMovie(id) ?: return null
        val imdbId = movie.externalIds?.imdbId
        val data = "movie/$id#" + encodeMeta(movie.title, movie.releaseDate?.take(4)?.toIntOrNull(), imdbId, 0)
        val type = if (isAnimeDetail(movie.countries, movie.genres)) TvType.AnimeMovie else TvType.Movie
        val recommendations = loadRecommendations("movie", id)

        return newMovieLoadResponse(movie.title, fixUrl("/movie/$id"), type, data) {
            this.posterUrl = movie.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }
            this.backgroundPosterUrl = movie.backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }
            this.year = movie.releaseDate?.take(4)?.toIntOrNull()
            this.plot = buildPlot(
                overview = movie.overview,
                type = "Movie",
                score = movie.voteAverage,
                date = movie.releaseDate,
                countries = movie.countries,
                imdbId = imdbId,
                tagline = movie.tagline,
                extra = listOfNotNull(
                    movie.runtime?.takeIf { it > 0 }?.let { "Runtime: ${it}m" },
                    movie.homepage?.takeIf { s -> s.isNotBlank() }?.let { "Official site: $it" },
                ),
            )
            this.tags = movie.genres.map { it.name }
            this.duration = movie.runtime
            if (movie.voteAverage > 0.0) this.score = Score.from10(movie.voteAverage)
            this.recommendations = recommendations
        }
    }

    private suspend fun loadTv(id: Int): LoadResponse? {
        val tv = fetchTv(id) ?: return null
        val imdbId = tv.externalIds?.imdbId
        val seasons = tv.seasons.filter { it.seasonNumber > 0 }
        val totalSeasons = seasons.size
        val type = if (isAnimeDetail(tv.countries, tv.genres)) TvType.Anime else TvType.TvSeries

        val episodes = mutableListOf<Episode>()
        for (season in seasons) {
            val seasonDetail = runCatching {
                app.get(
                    "$apiUrl/tv/$id/season/${season.seasonNumber}?language=en-US",
                    headers = headers,
                ).parsedSafe<TvSeasonDetailDto>()
            }.getOrNull() ?: continue

            seasonDetail.episodes.reversed().forEach { episode ->
                val data = "tv/$id/${season.seasonNumber}/${episode.episodeNumber}#" +
                    encodeMeta(tv.name, tv.firstAirDate?.take(4)?.toIntOrNull(), imdbId, totalSeasons)
                episodes.add(
                    newEpisode(data) {
                        this.name = "S${season.seasonNumber} E${episode.episodeNumber} - ${episode.name}"
                        this.season = season.seasonNumber
                        this.episode = episode.episodeNumber
                        this.description = episode.overview?.takeIf { it.isNotBlank() }
                        this.posterUrl = episode.stillPath
                            ?.let { "https://image.tmdb.org/t/p/w500$it" }
                        this.date = parseDate(episode.airDate)
                        this.runTime = episode.runtime
                    },
                )
            }
        }

        val recommendations = loadRecommendations("tv", id)

        return newTvSeriesLoadResponse(tv.name, fixUrl("/tv/$id"), type, episodes) {
            this.posterUrl = tv.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }
            this.backgroundPosterUrl = tv.backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }
            this.year = tv.firstAirDate?.take(4)?.toIntOrNull()
            this.plot = buildPlot(
                overview = tv.overview,
                type = "TV Show",
                score = tv.voteAverage,
                date = tv.firstAirDate,
                countries = tv.countries,
                imdbId = imdbId,
                tagline = tv.tagline,
                extra = listOfNotNull(
                    tv.networks.takeIf { it.isNotEmpty() }?.joinToString { it.name }
                        ?.let { "Network: $it" },
                    tv.lastAirDate?.takeIf { it.isNotBlank() }?.let { "Last air date: $it" },
                    tv.homepage?.takeIf { s -> s.isNotBlank() }?.let { "Official site: $it" },
                ),
            )
            this.tags = tv.genres.map { it.name }
            this.showStatus = when (tv.status) {
                "Ended", "Canceled" -> ShowStatus.Completed
                else -> ShowStatus.Ongoing
            }
            if (tv.voteAverage > 0.0) this.score = Score.from10(tv.voteAverage)
            this.recommendations = recommendations
        }
    }

    private suspend fun fetchMovie(id: Int): MovieDetailDto? = runCatching {
        app.get("$apiUrl/movie/$id?append_to_response=external_ids,translations&language=en-US", headers = headers)
            .parsedSafe<MovieDetailDto>()
    }.getOrNull()

    private suspend fun fetchTv(id: Int): TvDetailDto? = runCatching {
        app.get("$apiUrl/tv/$id?append_to_response=external_ids,translations&language=en-US", headers = headers)
            .parsedSafe<TvDetailDto>()
    }.getOrNull()

    private suspend fun loadRecommendations(type: String, id: Int): List<SearchResponse> {
        val dto = runCatching {
            app.get("$apiUrl/$type/$id/recommendations?language=en-US&page=1", headers = headers)
                .parsedSafe<MediaPageDto>()
        }.getOrNull() ?: return emptyList()
        return dto.results.mapNotNull { it.toSearchResponse(type) }.take(20)
    }

    // ============================== Playback ==============================

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val core = data.substringBefore('#')
        val meta = decodeMeta(data.substringAfter('#', ""))
        val parts = core.split('/')

        val mediaType = parts.getOrNull(0) ?: return false
        val id = parts.getOrNull(1)?.toIntOrNull() ?: return false
        val season = parts.getOrNull(2)?.toIntOrNull()
        val episode = parts.getOrNull(3)?.toIntOrNull()

        var title = meta.title
        var year = meta.year
        var imdbId = meta.imdbId
        var totalSeasons = meta.totalSeasons

        // Episodes made by an older app version may not carry metadata.
        if (title.isBlank()) {
            if (mediaType == "movie") {
                val detail = fetchMovie(id) ?: return false
                title = detail.title
                year = detail.releaseDate?.take(4)?.toIntOrNull()
                imdbId = detail.externalIds?.imdbId
            } else {
                val detail = fetchTv(id) ?: return false
                title = detail.name
                year = detail.firstAirDate?.take(4)?.toIntOrNull()
                imdbId = detail.externalIds?.imdbId
                totalSeasons = detail.seasons.count { it.seasonNumber > 0 }
            }
        }
        if (title.isBlank()) return false

        val translations = if (mediaType == "movie") fetchMovie(id)?.translations else fetchTv(id)?.translations
        val translated = translations?.translations?.firstOrNull { it.language == "de" }?.data
        val germanTitle = (translated?.title ?: translated?.name)?.takeIf { it.isNotBlank() && it != title }
        val servers = MovyExtractor.VIDEASY_SERVERS
        val resolved = mutableListOf<Pair<VideasyServer, MovyExtractor.MovyPayload>>()

        // Miami + Boise first; then batches of three lanes until one answers.
        var start = 0
        while (start < servers.size) {
            val batchSize = if (start == 0) 2 else 3
            val batch = servers.drop(start).take(batchSize)
            val results = coroutineScope {
                batch.map { server ->
                    async {
                        val payload = runCatching {
                            MovyExtractor.resolve(
                                server = server,
                                mediaType = mediaType,
                                tmdbId = id,
                                title = title,
                                year = year,
                                imdbId = imdbId,
                                season = season,
                                episode = episode,
                                totalSeasons = totalSeasons,
                                germanTitle = germanTitle,
                            )
                        }.onFailure { Log.d(TAG, "${server.displayName} failed: $it") }.getOrNull()
                        server to payload
                    }
                }.awaitAll()
            }
            results.mapNotNull { (server, payload) ->
                payload?.takeIf { it.streams.isNotEmpty() }?.let { server to it }
            }.forEach { resolved.add(it) }
            start += batchSize
        }

        if (resolved.isEmpty()) {
            Log.d(TAG, "no stream for $core")
            return false
        }

        val emitted = mutableSetOf<String>()
        val payloadSubtitles = linkedMapOf<String, String>()
        var found = false

        for ((server, payload) in resolved) {
            payload.subtitles.forEach { payloadSubtitles.putIfAbsent(it.url, it.language) }

            for (stream in payload.streams) {
                val serverName = "Movy ${server.displayName}"
                val label = stream.quality?.takeIf { it.isNotBlank() } ?: "Auto"
                val lowerUrl = stream.url.lowercase()
                val isDash = ".mpd" in lowerUrl
                val hlsLike = ".m3u8" in lowerUrl || isDash || !isRealResolution(label)

                // Expand adaptive playlists so the quality list is real.
                if (hlsLike && !isRealResolution(label)) {
                    val expanded = runCatching {
                        M3u8Helper.generateM3u8(
                            source = serverName,
                            streamUrl = stream.url,
                            referer = "$mainUrl/",
                            headers = MovyExtractor.streamHeaders,
                        )
                    }.getOrDefault(emptyList())

                    val fresh = expanded.filter { emitted.add(it.url) }
                    if (fresh.isNotEmpty()) {
                        fresh.forEach(callback)
                        found = true
                        continue
                    }
                }

                if (!emitted.add(stream.url)) continue
                callback(
                    newExtractorLink(
                        serverName,
                        "$serverName · $label",
                        stream.url,
                        type = when {
                            isDash -> ExtractorLinkType.DASH
                            ".m3u8" in lowerUrl -> ExtractorLinkType.M3U8
                            else -> ExtractorLinkType.VIDEO
                        },
                    ) {
                        this.referer = "$mainUrl/"
                        this.headers = MovyExtractor.streamHeaders
                        this.quality = qualityValue(label)
                    },
                )
                found = true
            }
        }

        if (!found) return false

        val subtitles = if (payloadSubtitles.isNotEmpty()) {
            payloadSubtitles.entries.map { it.value to it.key }
        } else {
            fetchVidySubtitles(id, mediaType, season, episode)
        }

        subtitles.forEach { (language, subUrl) ->
            subtitleCallback(newSubtitleFile(languageName(language), subUrl))
        }

        return true
    }

    private suspend fun fetchVidySubtitles(
        id: Int,
        mediaType: String,
        season: Int?,
        episode: Int?,
    ): List<Pair<String, String>> {
        val url = buildString {
            append("https://subtitles.vidy.st/search?id=$id")
            if (mediaType == "tv") {
                append("&season=").append(season ?: 1)
                append("&episode=").append(episode ?: 1)
            }
        }

        val body = runCatching { app.get(url, headers = headers).text }.getOrNull() ?: return emptyList()
        val array = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()

        val subtitles = linkedMapOf<String, String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val subUrl = item.optString("url").takeIf { it.isNotBlank() } ?: continue
            val language = item.optString("display")
                .ifBlank { item.optString("language") }
                .ifBlank { "Undefined" }
            subtitles.putIfAbsent(subUrl, language)
            if (subtitles.size >= 30) break
        }
        return subtitles.entries.map { it.value to it.key }
    }

    private fun qualityValue(label: String?): Int {
        val value = label?.trim().orEmpty()
        if (value.contains("4k", ignoreCase = true)) return Qualities.P2160.value
        val number = Regex("""(\d{3,4})""").find(value)?.groupValues?.get(1)?.toIntOrNull()
            ?: return Qualities.Unknown.value
        return when {
            number >= 2000 -> Qualities.P2160.value
            number >= 1400 -> Qualities.P1440.value
            number >= 1000 -> Qualities.P1080.value
            number >= 700 -> Qualities.P720.value
            number >= 400 -> Qualities.P480.value
            number >= 300 -> Qualities.P360.value
            number >= 200 -> Qualities.P240.value
            number >= 100 -> Qualities.P144.value
            else -> Qualities.Unknown.value
        }
    }

    private fun isRealResolution(label: String?): Boolean {
        val value = label?.trim().orEmpty()
        if (value.isEmpty()) return false
        return value.contains("4k", ignoreCase = true) ||
            value.all { it.isDigit() } ||
            Regex("""\d{3,4}[pP]""").containsMatchIn(value)
    }

    private fun languageName(code: String): String {
        val lower = code.trim().lowercase()
        if (lower.isEmpty() || lower == "und" || lower == "undefined") return "Undefined"
        return SubtitleHelper.fromTagToEnglishLanguageName(lower)
            ?: SubtitleHelper.fromTwoLettersToLanguage(lower)
            ?: code
    }

    // ============================== Helpers ===============================

    private fun isAnimeDetail(countries: List<String>, genres: List<GenreDto>): Boolean =
        "JP" in countries && genres.any { it.name.equals("Animation", ignoreCase = true) }

    private fun buildPlot(
        overview: String?,
        type: String,
        score: Double,
        date: String?,
        countries: List<String>,
        imdbId: String?,
        tagline: String?,
        extra: List<String>,
    ): String = buildString {
        overview?.takeIf { it.isNotBlank() }?.let { append(it).append("\n\n") }
        val details = listOfNotNull(
            "Type: $type",
            score.takeIf { it > 0.0 }?.let {
                "Score: ★ ${String.format(Locale.US, "%.1f", it)}"
            },
            tagline?.takeIf { it.isNotBlank() }?.let { "Tagline: $it" },
            date?.takeIf { it.isNotBlank() }?.let { "Date: $it" },
            countries.takeIf { it.isNotEmpty() }?.let { "Country: ${it.joinToString()}" },
            imdbId?.takeIf { it.isNotBlank() }?.let { "IMDB: https://www.imdb.com/title/$it" },
        ) + extra
        if (details.isNotEmpty()) append(details.joinToString("\n"))
    }

    private fun parseDate(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).parse(value)?.time
        }.getOrNull()
    }

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(Date())

    private data class EpisodeMeta(
        val title: String,
        val year: Int?,
        val imdbId: String?,
        val totalSeasons: Int,
    )

    private fun encodeMeta(title: String, year: Int?, imdbId: String?, totalSeasons: Int): String {
        val raw = listOf(
            title,
            year?.toString() ?: "",
            imdbId ?: "",
            totalSeasons.toString(),
        ).joinToString("\n")
        return Base64.encodeToString(raw.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
    }

    private fun decodeMeta(encoded: String): EpisodeMeta {
        if (encoded.isBlank()) return EpisodeMeta("", null, null, 0)
        val raw = runCatching {
            String(Base64.decode(encoded, Base64.NO_WRAP or Base64.URL_SAFE), Charsets.UTF_8)
        }.getOrNull() ?: return EpisodeMeta("", null, null, 0)
        val parts = raw.split("\n", limit = 4)
        return EpisodeMeta(
            title = parts.getOrElse(0) { "" },
            year = parts.getOrNull(1)?.toIntOrNull(),
            imdbId = parts.getOrNull(2)?.takeIf { it.isNotBlank() },
            totalSeasons = parts.getOrNull(3)?.toIntOrNull() ?: 0,
        )
    }

    companion object {
        private const val TAG = "Movy"
    }
}
