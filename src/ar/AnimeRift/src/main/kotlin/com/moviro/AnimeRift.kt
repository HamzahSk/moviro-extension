package com.moviro

import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.API_VERSION
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.APP_VERSION
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.CLIENT_UA
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.INSTALL_SOURCE
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.DEVICE_OS_ID
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.BASE_URL
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.fid
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.deviceId
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.syntheticDeviceInfoJson
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.isRegistered
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.lastRequestAt
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.paceMutex
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.initMutex
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.mapper
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.getCacheFile
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.saveToDisk
import com.moviro.lib.animerift.AnimeRiftPlayback.Companion.loadFromDisk

import com.moviro.lib.animerift.*

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class AnimeRift : MainAPI() {
    private val playback by lazy { AnimeRiftPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://gateway.kindlewick.xyz/api/v5"
    override var name = "AnimeRift"
    override var lang = "ar"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA,
        TvType.TvSeries,
        TvType.Movie
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        if (page > 1) {
            return newHomePageResponse(emptyList(), hasNext = false)
        }

        val url = "$BASE_URL/library/home_content?with_genres=true"
        val json = apiCall(url)

        val homeLists = mutableListOf<HomePageList>()
        val sections = json.get("sections") ?: return newHomePageResponse(emptyList(), hasNext = false)

        sections.forEach { section ->
            val title = section.get("sectionTitle")?.asText() ?: ""
            val items = section.get("items")
            val list = mutableListOf<SearchResponse>()

            items?.forEach { item ->
                val id = item.get("_id")?.asText() ?: ""
                val animeTitle = item.get("title_translations")?.get("ar")?.asText()?.ifBlank { null }
                    ?: item.get("title")?.asText() ?: ""
                val ratingFloat = item.get("myAnimeList_rating")?.asDouble()?.toFloat()

                if (id.isNotEmpty() && animeTitle.isNotEmpty()) {
                    list.add(
                        newAnimeSearchResponse(
                            name = animeTitle,
                            url = "$BASE_URL/library/details/$id"
                        ) {
                            this.posterUrl = item.get("main_picture")?.asText()
                                ?: item.get("medium_picture")?.asText()
                            this.year = item.get("release_year")?.asInt()
                            this.score = ratingFloat?.let { Score.from10(it) }
                        }
                    )
                }
            }

            if (list.isNotEmpty()) {
                homeLists.add(HomePageList(title, list, isHorizontalImages = true))
            }
        }

        return newHomePageResponse(homeLists, hasNext = false)
    } }

    override suspend fun search(query: String): List<SearchResponse>? {
        return search(query, 1)?.items
    }

    override suspend fun search(query: String, page: Int): SearchResponseList? { with(playback) {
        val apiPage = (page - 1).coerceAtLeast(0)
        val url = "$BASE_URL/library/search?page=$apiPage&sort_by=release_year&sort_direction=1&text_direction=jp"

        return try {
            val json = apiCall(url, method = "POST", body = mapOf("query" to query))
            val items = json.get("items") ?: return null

            val results = mutableListOf<SearchResponse>()
            items.forEach { item ->
                val id = item.get("_id")?.asText() ?: return@forEach
                val animeTitle = item.get("title_translations")?.get("ar")?.asText()?.ifBlank { null }
                    ?: item.get("title")?.asText() ?: ""
                val ratingFloat = item.get("myAnimeList_rating")?.asDouble()?.toFloat()

                results.add(
                    newAnimeSearchResponse(
                        name = animeTitle,
                        url = "$BASE_URL/library/details/$id"
                    ) {
                        this.posterUrl = item.get("main_picture")?.asText()
                            ?: item.get("medium_picture")?.asText()
                        this.year = item.get("release_year")?.asInt()
                        this.score = ratingFloat?.let { Score.from10(it) }
                    }
                )
            }

            val hasNext = json.get("hasNext")?.asBoolean() ?: false
            newSearchResponseList(results, hasNext)
        } catch (_: Exception) {
            null
        }
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        val animeId = url.substringAfterLast("/").substringBefore("?")
        val detailUrl = "$BASE_URL/library/details/$animeId?with_reviewed=1"
        val json = apiCall(detailUrl)
        val item = json.get("item") ?: throw ErrorLoadingException("Failed to load anime details")

        val allRelated = mutableListOf<AnimeSearchResponse>()
        json.get("others")?.get("recommendations")?.forEach { rec ->
            val recId = rec.get("_id")?.asText() ?: return@forEach
            val recRating = rec.get("myAnimeList_rating")?.asDouble()?.toFloat()
            allRelated.add(
                newAnimeSearchResponse(
                    name = rec.get("title")?.asText() ?: "",
                    url = "$BASE_URL/library/details/$recId"
                ) {
                    this.posterUrl = rec.get("main_picture")?.asText()
                    this.score = recRating?.let { Score.from10(it) }
                } as AnimeSearchResponse
            )
        }

        val episodesList = mutableListOf<Episode>()
        try {
            val episodeUrl = "$BASE_URL/library/episodes/$animeId?sort_by_latest=1&with_arcs=true&with_favorites=true"
            val epJson = apiCall(episodeUrl)
            epJson.get("items")?.forEach { ep ->
                val epNumber = ep.get("episode_number")?.asInt() ?: 1
                val epId = ep.get("_id")?.asText() ?: ""
                if (epId.isNotEmpty()) {
                    val arName = ep.get("title_translations")?.get("ar")?.asText()?.ifBlank { null }
                    episodesList.add(
                        newEpisode(data = "$animeId|$epId|$epNumber") {
                            this.name = arName ?: "الحلقة $epNumber"
                            this.episode = epNumber
                            this.season = 1
                            this.posterUrl = ep.get("thumbnail")?.asText()
                        }
                    )
                }
            }
        } catch (_: Exception) {}

        val title = item.get("title_translations")?.get("ar")?.asText()?.ifBlank { null }
            ?: item.get("title")?.asText() ?: ""
        val ratingFloat = item.get("myAnimeList_rating")?.asDouble()?.toFloat()

        return newAnimeLoadResponse(
            name = title,
            url = url,
            type = TvType.Anime
        ) {
            this.posterUrl = item.get("main_picture")?.asText()
                ?: item.get("large_picture")?.asText()
                ?: item.get("medium_picture")?.asText()
            this.plot = item.get("synopsis")?.asText()
            this.year = item.get("release_year")?.asInt()
            this.score = ratingFloat?.let { Score.from10(it) }
            this.tags = item.get("genreLabels")?.mapNotNull { it.get("label")?.asText() }
            this.showStatus = when (item.get("release_status")?.asText()) {
                "on_going" -> ShowStatus.Ongoing
                "finished" -> ShowStatus.Completed
                else -> null
            }
            this.recommendations = allRelated
            addEpisodes(DubStatus.Subbed, episodesList)
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)

}
