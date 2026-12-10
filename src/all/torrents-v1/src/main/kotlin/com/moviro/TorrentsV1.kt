package com.moviro

import com.moviro.lib.torrentsv1.*

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.CommonActivity.activity
import com.lagradost.cloudstream3.LoadResponse.Companion.addAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.addImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addTMDbId
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

class TorrentsV1 : MainAPI() {
    private val playback = TorrentsV1Playback()
    override var mainUrl = "https://graphql.anilist.co"
    override var name = "TorrentsV1"
    override val hasMainPage = true
    override var lang = "all"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Anime, TvType.AnimeMovie, TvType.OVA,
        TvType.Movie, TvType.TvSeries, TvType.Torrent
    )

    private val anilistSections = listOf(
        "anilist_trending" to "Anime: Trending",
        "anilist_popular" to "Anime: Popular",
        "anilist_top" to "Anime: Top Rated",
        "anilist_action" to "Anime: Action",
        "anilist_fantasy" to "Anime: Fantasy",
        "anilist_comedy" to "Anime: Comedy",
        "anilist_drama" to "Anime: Drama",
        "anilist_scifi" to "Anime: Sci-Fi",
        "anilist_romance" to "Anime: Romance",
        "anilist_movies" to "Anime: Movies"
    )

    private val tmdbSections = listOf(
        "tmdb_trending" to "Trending Movies & TV",
        "tmdb_popular_movies" to "Popular Movies",
        "tmdb_popular_tv" to "Popular TV Shows",
        "tmdb_top_movies" to "Top Rated Movies",
        "tmdb_top_tv" to "Top Rated TV Shows",
        "tmdb_netflix" to "Netflix",
        "tmdb_amazon" to "Amazon Prime",
        "tmdb_disney" to "Disney+",
        "tmdb_hbo" to "HBO",
        "tmdb_korean" to "Korean Shows"
    )

    // the chosen catalog leads the home page, read on every access so a
    // restart is all it takes to swap the order
    override val mainPage: List<MainPageData>
        get() = if (getSetting(KEY_TMDB_ON_TOP, false)) mainPageOf(*(tmdbSections + anilistSections).toTypedArray())
        else mainPageOf(*(anilistSections + tmdbSections).toTypedArray())

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val items = try {
            when {
                request.data.startsWith("anilist_") -> {
                    if (!getSetting(KEY_ANILIST, true)) emptyList()
                    else {
                        isAniListDown()
                        fetchAniListHome(request.data, page)
                    }
                }
                request.data.startsWith("tmdb_") -> {
                    if (!getSetting(KEY_TMDB, true)) emptyList()
                    else fetchTmdbHome(request.data, page)
                }
                else -> emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
        return newHomePageResponse(request.name, items)
    }

    private suspend fun fetchAniListHome(data: String, page: Int): List<SearchResponse> {
        val variables = mutableMapOf<String, Any?>("page" to page, "perPage" to 20)
        when (data) {
            "anilist_trending" -> variables["sort"] = listOf("TRENDING_DESC", "POPULARITY_DESC")
            "anilist_popular" -> variables["sort"] = listOf("POPULARITY_DESC")
            "anilist_top" -> variables["sort"] = listOf("SCORE_DESC")
            "anilist_action" -> { variables["sort"] = listOf("TRENDING_DESC"); variables["genreIn"] = listOf("Action") }
            "anilist_fantasy" -> { variables["sort"] = listOf("TRENDING_DESC"); variables["genreIn"] = listOf("Fantasy") }
            "anilist_comedy" -> { variables["sort"] = listOf("TRENDING_DESC"); variables["genreIn"] = listOf("Comedy") }
            "anilist_drama" -> { variables["sort"] = listOf("TRENDING_DESC"); variables["genreIn"] = listOf("Drama") }
            "anilist_scifi" -> { variables["sort"] = listOf("TRENDING_DESC"); variables["genreIn"] = listOf("Sci-Fi") }
            "anilist_romance" -> { variables["sort"] = listOf("TRENDING_DESC"); variables["genreIn"] = listOf("Romance") }
            "anilist_movies" -> { variables["sort"] = listOf("SCORE_DESC"); variables["format"] = "MOVIE" }
            else -> variables["sort"] = listOf("TRENDING_DESC")
        }
        return try {
            val response = parseJson<AniListResponse>(anilistQuery(ANILIST_HOMEPAGE, variables))
            val media = response.data?.Page?.media ?: emptyList()
            if (media.isNotEmpty()) homePageCache["${data}_$page"] = media
            media.mapNotNull { it.toSearchResponse() }
        } catch (_: Throwable) {
            homePageCache["${data}_$page"]?.mapNotNull { it.toSearchResponse() } ?: emptyList()
        }
    }

    private suspend fun fetchTmdbHome(data: String, page: Int): List<SearchResponse> {
        val results = mutableListOf<SearchResponse>()
        when (data) {
            "tmdb_trending" -> {
                val json = tmdbGet("/trending/all/day?page=$page")
                parseJson<TmdbResponse>(json).results?.forEach { item ->
                    val type = item.media_type ?: return@forEach
                    if (type == "movie" || type == "tv") { item.toSearchResponse(type)?.let { results.add(it) } }
                }
            }
            "tmdb_popular_movies" -> { parseJson<TmdbResponse>(tmdbGet("/movie/popular?page=$page")).results?.forEach { it.toSearchResponse("movie")?.let { r -> results.add(r) } } }
            "tmdb_popular_tv" -> { parseJson<TmdbResponse>(tmdbGet("/tv/popular?page=$page")).results?.forEach { it.toSearchResponse("tv")?.let { r -> results.add(r) } } }
            "tmdb_top_movies" -> { parseJson<TmdbResponse>(tmdbGet("/movie/top_rated?page=$page")).results?.forEach { it.toSearchResponse("movie")?.let { r -> results.add(r) } } }
            "tmdb_top_tv" -> { parseJson<TmdbResponse>(tmdbGet("/tv/top_rated?page=$page")).results?.forEach { it.toSearchResponse("tv")?.let { r -> results.add(r) } } }
            "tmdb_netflix" -> { parseJson<TmdbResponse>(tmdbGet("/discover/tv?page=$page&with_networks=213")).results?.forEach { it.toSearchResponse("tv")?.let { r -> results.add(r) } } }
            "tmdb_amazon" -> { parseJson<TmdbResponse>(tmdbGet("/discover/tv?page=$page&with_networks=1024")).results?.forEach { it.toSearchResponse("tv")?.let { r -> results.add(r) } } }
            "tmdb_disney" -> { parseJson<TmdbResponse>(tmdbGet("/discover/tv?page=$page&with_networks=2739")).results?.forEach { it.toSearchResponse("tv")?.let { r -> results.add(r) } } }
            "tmdb_hbo" -> { parseJson<TmdbResponse>(tmdbGet("/discover/tv?page=$page&with_networks=49")).results?.forEach { it.toSearchResponse("tv")?.let { r -> results.add(r) } } }
            "tmdb_korean" -> { parseJson<TmdbResponse>(tmdbGet("/discover/tv?page=$page&with_original_language=ko")).results?.forEach { it.toSearchResponse("tv")?.let { r -> results.add(r) } } }
        }
        return results
    }

    private fun AniListMedia.toSearchResponse(): SearchResponse? {
        val id = id ?: return null
        val title = title?.english ?: title?.romaji ?: return null
        val poster = coverImage?.extraLarge ?: coverImage?.large
        return newAnimeSearchResponse(title, "$mainUrl/anilist/$id", TvType.Anime) {
            this.posterUrl = poster
        }
    }

    private fun TmdbItem.toSearchResponse(mediaType: String): SearchResponse? {
        val id = id ?: return null
        val title = if (mediaType == "movie") title ?: name else name ?: title
        if (title.isNullOrBlank()) return null
        val poster = poster_path?.let { "$TMDB_IMG$it" }
        val url = "https://api.themoviedb.org/3/$mediaType/$id"
        return if (mediaType == "movie") {
            newMovieSearchResponse(title, url, TvType.Movie) { this.posterUrl = poster }
        } else {
            newTvSeriesSearchResponse(title, url, TvType.TvSeries) { this.posterUrl = poster }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val results = mutableListOf<SearchResponse>()
        runAllAsync(
            {
                if (getSetting(KEY_ANILIST, true)) {
                    try {
                        isAniListDown()
                        val response = parseJson<AniListResponse>(
                            anilistQuery(ANILIST_SEARCH, mapOf("search" to query, "page" to 1, "perPage" to 15))
                        )
                        response.data?.Page?.media?.mapNotNull { it.toSearchResponse() }?.let { results.addAll(it) }
                    } catch (_: Throwable) {}
                }
            },
            {
                if (getSetting(KEY_TMDB, true)) {
                    try {
                        val json = tmdbGet("/search/multi?query=${URLEncoder.encode(query, "UTF-8")}&page=1")
                        parseJson<TmdbResponse>(json).results?.forEach { item ->
                            val type = item.media_type ?: return@forEach
                            if (type == "movie" || type == "tv") {
                                item.toSearchResponse(type)?.let { results.add(it) }
                            }
                        }
                    } catch (_: Throwable) {}
                }
            }
        )
        return results
    }

    override suspend fun load(url: String): LoadResponse? {
        return when {
            url.contains("/anilist/") -> loadAniList(url)
            url.contains("/3/movie/") -> loadTmdb(url, "movie")
            url.contains("/3/tv/") -> loadTmdb(url, "tv")
            else -> null
        }
    }

    private suspend fun loadAniList(url: String): LoadResponse? {
        val anilistId = Regex("""/anilist/(\d+)""").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        isAniListDown()
        val media = try {
            parseJson<AniListResponse>(anilistQuery(ANILIST_INFO, mapOf("id" to anilistId))).data?.Media
        } catch (_: Throwable) { null } ?: return null
        val title = media.title?.english ?: media.title?.romaji ?: "Unknown"
        val jpTitle = media.title?.romaji
        val posterUrl = media.coverImage?.extraLarge ?: media.coverImage?.large
        val plot = media.description?.replace(Regex("<[^>]*>"), "")
        val year = media.seasonYear
        val tags = media.genres ?: emptyList()
        val format = media.format
        val tvType = when (format) {
            "MOVIE" -> TvType.AnimeMovie
            "OVA", "ONA" -> TvType.OVA
            else -> TvType.Anime
        }
        val showStatus = when (media.status) {
            "RELEASING" -> ShowStatus.Ongoing
            "FINISHED" -> ShowStatus.Completed
            else -> null
        }

        val aniZip = try {
            val resp = app.get("$ANIZIP_API/mappings?anilist_id=$anilistId")
            if (resp.isSuccessful) parseJson<AniZipResponse>(resp.text) else null
        } catch (_: Exception) { null }

        val malId = aniZip?.mappings?.mal_id
        val kitsuId = aniZip?.mappings?.kitsu_id
        val imdbId = aniZip?.mappings?.imdb_id

        val anizipEpCount = aniZip?.episodes?.keys?.count { it.toIntOrNull() != null } ?: 0
        var totalEps = media.episodes ?: anizipEpCount
        // anilist keeps counting specials the tracker never lists as aired
        media.nextAiringEpisode?.episode?.let { nextEp ->
            if (totalEps >= nextEp) totalEps = nextEp - 1
        }
        if (format == "MOVIE" && totalEps == 0) totalEps = 1
        if (totalEps == 0) totalEps = 1

        val episodes = mutableListOf<Episode>()
        for (i in 1..totalEps) {
            val epData = aniZip?.episodes?.get(i.toString())
            val epTitle = epData?.title?.get("en") ?: epData?.title?.get("ja")
                ?: epData?.title?.get("x-jat") ?: "Episode $i"
            val linkData = LinkData(
                source = "anilist", anilistId = anilistId, malId = malId,
                kitsuId = kitsuId, imdbId = imdbId, title = title, jpTitle = jpTitle,
                episode = i, season = null, year = year, format = format
            ).toJson()
            episodes.add(newEpisode(linkData) {
                this.episode = i
                this.name = epTitle
                this.posterUrl = epData?.image ?: posterUrl
            })
        }

        return newAnimeLoadResponse(title, url, tvType) {
            this.posterUrl = posterUrl
            this.backgroundPosterUrl = media.bannerImage
            this.year = year
            this.plot = plot
            this.tags = tags
            if (media.averageScore != null) this.score = Score.from10(((media.averageScore ?: 0) / 10.0).toString())
            this.showStatus = showStatus
            addAniListId(anilistId)
            addEpisodes(DubStatus.Subbed, episodes)
            addEpisodes(DubStatus.Dubbed, episodes)
        }
    }

    private suspend fun loadTmdb(url: String, type: String): LoadResponse? {
        val tmdbId = Regex("""/3/(movie|tv)/(\d+)""").find(url)?.groupValues?.get(2)?.toIntOrNull() ?: return null
        val detail = parseJson<TmdbDetail>(tmdbGet("/$type/$tmdbId"))
        val title = if (type == "movie") detail.title ?: detail.name ?: "Unknown" else detail.name ?: detail.title ?: "Unknown"
        val posterUrl = detail.poster_path?.let { "$TMDB_IMG$it" }
        val bannerUrl = detail.backdrop_path?.let { "$TMDB_IMG_ORIG$it" }
        val plot = detail.overview
        val year = (if (type == "movie") detail.release_date else detail.first_air_date)?.substringBefore("-")?.toIntOrNull()
        val tags = detail.genres?.mapNotNull { it.name } ?: emptyList()

        val extIds = parseJson<TmdbExternalIds>(tmdbGet("/$type/$tmdbId/external_ids"))
        val imdbId = extIds.imdb_id

        return if (type == "movie") {
            val linkData = LinkData(
                source = "tmdb", tmdbId = tmdbId, imdbId = imdbId,
                title = title, episode = 1, season = null, year = year, format = "MOVIE"
            ).toJson()
            newMovieLoadResponse(title, url, TvType.Movie, linkData) {
                this.posterUrl = posterUrl
                this.backgroundPosterUrl = bannerUrl
                this.year = year
                this.plot = plot
                this.tags = tags
                if (detail.vote_average != null) this.score = Score.from10(detail.vote_average.toString())
                if (imdbId != null) addImdbId(imdbId)
                addTMDbId(tmdbId.toString())
            }
        } else {
            val seasons = detail.seasons?.filter { (it.season_number ?: 0) > 0 } ?: emptyList()
            val episodes = mutableListOf<Episode>()
            for (season in seasons) {
                val seasonNum = season.season_number ?: continue
                val epCount = season.episode_count ?: 0
                for (ep in 1..epCount) {
                    val linkData = LinkData(
                        source = "tmdb", tmdbId = tmdbId, imdbId = imdbId,
                        title = title, episode = ep, season = seasonNum, year = year, format = "TV"
                    ).toJson()
                    episodes.add(newEpisode(linkData) {
                        this.season = seasonNum
                        this.episode = ep
                        this.name = "${season.name ?: "Season $seasonNum"} E$ep"
                    })
                }
            }
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = posterUrl
                this.backgroundPosterUrl = bannerUrl
                this.year = year
                this.plot = plot
                this.tags = tags
                if (detail.vote_average != null) this.score = Score.from10(detail.vote_average.toString())
                if (imdbId != null) addImdbId(imdbId)
                addTMDbId(tmdbId.toString())
            }
        }
    }

    override suspend fun loadLinks(
        data: String, isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@TorrentsV1.mainUrl
            name = this@TorrentsV1.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

    private suspend fun isAniListDown(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastDownCheckTime < DOWN_CHECK_INTERVAL) {
            return anilistDownPopupShown
        }
        if (!downCheckLock.tryLock()) return anilistDownPopupShown
        try {
            lastDownCheckTime = now
            val testQuery = "query { Page(page:1, perPage:1) { media(type: ANIME) { id } } }"
            val responseText = try { anilistQuery(testQuery, emptyMap()) } catch (_: Exception) { return false }

            if (responseText.contains("temporarily disabled")) {
                showAniListDownPopup()
                return true
            }

            if (responseText.contains("\"data\"") && !responseText.contains("\"data\":null")) {
                anilistDownPopupShown = false
                return false
            }
            return false
        } finally {
            downCheckLock.unlock()
        }
    }

    private fun showAniListDownPopup() {
        if (anilistDownPopupShown) return
        anilistDownPopupShown = true
        val ctx = activity ?: return
        ctx.runOnUiThread {
            try {
                val cBg = Color.parseColor("#0A0A0A")
                val cAccent = Color.parseColor("#E53935")
                val cTextSub = Color.parseColor("#9E9E9E")
                val d = ctx.resources.displayMetrics.density
                fun Int.dp() = (this * d).toInt()

                val container = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(24.dp(), 28.dp(), 24.dp(), 24.dp())
                    setBackgroundColor(cBg)
                }

                container.addView(TextView(ctx).apply {
                    text = "AniList API is Down"
                    textSize = 20f
                    setTextColor(cAccent)
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, 12.dp())
                })

                container.addView(TextView(ctx).apply {
                    text = "TorrentsV1 depends on the AniList API for anime metadata, search, and homepage content.\n\nThis may be because the AniList API is disabled from their end, or something is wrong from our end. Whichever the case, it will soon be fixed.\n\nIf AniList is disabled from their end, everything will work again once AniList restores services.\n\nTMDB content keeps working in the meantime."
                    textSize = 13f
                    setTextColor(cTextSub)
                    setLineSpacing(1.4f, 1.0f)
                    setPadding(0, 0, 0, 20.dp())
                })

                val scroll = ScrollView(ctx).apply { addView(container) }
                val dialog = AlertDialog.Builder(ctx).setView(scroll).create()

                container.addView(Button(ctx).apply {
                    text = "Got it"
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    background = GradientDrawable().apply {
                        cornerRadius = 12 * d
                        setColor(cAccent)
                    }
                    setPadding(0, 14.dp(), 0, 14.dp())
                    setOnClickListener { dialog.dismiss() }
                })

                dialog.show()
                dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            } catch (_: Exception) {}
        }
    }

    companion object {
        private val homePageCache = mutableMapOf<String, List<AniListMedia>>()
        @Volatile private var anilistDownPopupShown = false
        private val downCheckLock = Mutex()
        @Volatile private var lastDownCheckTime = 0L
        private const val DOWN_CHECK_INTERVAL = 60_000L
    }
}
