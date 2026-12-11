package com.moviro
import com.moviro.lib.egywatch.EgyWatchProviderPlayback.HostConfigItem

import com.moviro.lib.egywatch.EgyWatchProviderPlayback.MediaDetail

import com.moviro.lib.egywatch.EgyWatchProviderPlayback.Season

import com.moviro.lib.egywatch.EgyWatchProviderPlayback.Video

import com.moviro.lib.egywatch.*

import android.util.Base64
import android.util.Log
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder
import java.security.SecureRandom

class EgyWatchProvider : MainAPI() {
    private val playback by lazy { EgyWatchProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl: String
        get() = getKey<String>("EGYWATCH_SAVED_MAIN_URL") ?: playback.defaultUrl
        set(value) {
            setKey("EGYWATCH_SAVED_MAIN_URL", value)
        }

    override var name = "EgyWatch"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.Live)

     // الرابط الاحتياطي
    private val apiKey = "API_KEY_PLACEHOLDER"
    private val fbApiKey = "FB_API_KEY_PLACEHOLDER"
    private val fbAppId = "FB_APP_ID_PLACEHOLDER"
    private val fbProjectId = "egy-watch-new"
    private val fbProjectNumber = "1076822460914"
    private val fbPackageName = "com.linkletter.app"
    private val fbCertSha1 = "26B02D233509F4AECF56980032343456CEAB722A"

    override val mainPage = mainPageOf(
        "home" to "الصفحة الرئيسية"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse? { with(playback) {
        CoroutineScope(Dispatchers.IO).launch {
            checkAndUpdateUrlFromFirebase()
        }
        val currentApiUrl = "$mainUrl/media/homecontent/$apiKey"
        val responseText = try {
            safeGet(currentApiUrl, headers = appHeaders).text
        } catch (e: Exception) {
            return null
        }

        val json = JSONObject(responseText)
        val sectionsArray = json.optJSONArray("sections") ?: return null

        val homeItems = mutableListOf<HomePageList>()

        for (i in 0 until sectionsArray.length()) {
            val sectionObj = sectionsArray.optJSONObject(i) ?: continue
            val title = sectionObj.optString("title").trim().ifEmpty { sectionObj.optString("type") }
            val sectionType = sectionObj.optString("type").lowercase()
            val dataArray = sectionObj.optJSONArray("data") ?: continue

            val searchResponses = mutableListOf<SearchResponse>()
            for (j in 0 until dataArray.length()) {
                val itemObj = dataArray.optJSONObject(j) ?: continue

                val id = itemObj.optInt("featured_id", 0).takeIf { it > 0 }
                    ?: itemObj.optInt("id", -1).takeIf { it != -1 }
                    ?: continue

                val itemTitle = itemObj.optString("title").ifEmpty { itemObj.optString("name") }
                if (itemTitle.isEmpty()) continue

                val rawType = itemObj.optString("type").lowercase()
                val isAnime = sectionType == "animes" || rawType == "anime" || itemObj.optInt("is_anime", 0) == 1

                val posterPath = itemObj.optString("poster_path").ifEmpty {
                    itemObj.optString("profile_path")
                }.takeIf { it.isNotEmpty() }

                val directApiUrl = when {
                    sectionType == "channels" || rawType == "channel" -> "$mainUrl/stream/show/$id/$apiKey"
                    sectionType == "collections" -> "$mainUrl/collections/media/show/$id"
                    sectionType == "actors" -> "$mainUrl/filmographie/detail/$id/$apiKey"
                    rawType == "movie" -> "$mainUrl/media/detail/$id/$apiKey"
                    isAnime -> "$mainUrl/animes/show/$id/$apiKey"
                    else -> "$mainUrl/series/show/$id/$apiKey"
                }

                val searchRes = when {
                    sectionType == "channels" -> newMovieSearchResponse(itemTitle, directApiUrl, TvType.Live) {
                        this.posterUrl = posterPath
                    }
                    sectionType == "collections" || sectionType == "actors" -> newTvSeriesSearchResponse(itemTitle, directApiUrl, TvType.TvSeries) {
                        this.posterUrl = posterPath
                    }
                    rawType == "movie" -> newMovieSearchResponse(itemTitle, directApiUrl, TvType.Movie) {
                        this.posterUrl = posterPath
                    }
                    isAnime -> newTvSeriesSearchResponse(itemTitle, directApiUrl, TvType.Anime) {
                        this.posterUrl = posterPath
                    }
                    else -> newTvSeriesSearchResponse(itemTitle, directApiUrl, TvType.TvSeries) {
                        this.posterUrl = posterPath
                    }
                }
                searchResponses.add(searchRes)
            }

            if (searchResponses.isNotEmpty()) {
                homeItems.add(HomePageList(title, searchResponses))
            }
        }

        return newHomePageResponse(homeItems)
    } }

    private suspend fun checkAndUpdateUrlFromFirebase() { with(playback) {
        try {
            val savedEtag = getKey<String>("EGYWATCH_SAVED_ETAG")
            var savedToken = getKey<String>("EGYWATCH_SAVED_AUTH_TOKEN")
            var savedFid = getKey<String>("EGYWATCH_SAVED_FID")
            if (savedToken.isNullOrEmpty() || savedFid.isNullOrEmpty()) {
                val newFid = generateFid()
                val installUrl = "https://firebaseinstallations.googleapis.com/v1/projects/$fbProjectId/installations"
                val installHeaders = mapOf(
                    "Content-Type" to "application/json",
                    "Accept" to "application/json",
                    "x-goog-api-key" to fbApiKey,
                    "X-Android-Package" to fbPackageName,
                    "X-Android-Cert" to fbCertSha1
                )
                val installPayload = mapOf(
                    "fid" to newFid,
                    "appId" to fbAppId,
                    "authVersion" to "FIS_v2",
                    "sdkVersion" to "a:17.0.1"
                )

                val installRes = app.post(installUrl, headers = installHeaders, json = installPayload).text
                val token = JSONObject(installRes).optJSONObject("authToken")?.optString("token")

                if (!token.isNullOrEmpty()) {
                    savedToken = token
                    savedFid = newFid
                    setKey("EGYWATCH_SAVED_AUTH_TOKEN", token)
                    setKey("EGYWATCH_SAVED_FID", newFid)
                } else {
                    return
                }
            }
            val configUrl = "https://firebaseremoteconfig.googleapis.com/v1/projects/$fbProjectNumber/namespaces/firebase:fetch"
            val configHeaders = mutableMapOf(
                "X-Goog-Api-Key" to fbApiKey,
                "X-Android-Package" to fbPackageName,
                "X-Android-Cert" to fbCertSha1,
                "X-Goog-Firebase-Installations-Auth" to savedToken,
                "Content-Type" to "application/json",
                "Accept" to "application/json"
            )
            if (!savedEtag.isNullOrEmpty()) {
                configHeaders["If-None-Match"] = savedEtag
            }

            val configPayload = mapOf(
                "appInstanceId" to savedFid,
                "appId" to fbAppId,
                "packageName" to fbPackageName,
                "appInstanceIdToken" to savedToken,
                "appVersion" to "5.0.0",
                "appBuild" to "50"
            )

            val configResponse = app.post(configUrl, headers = configHeaders, json = configPayload)
            if (configResponse.code == 200) {
                val json = JSONObject(configResponse.text)
                val state = json.optString("state")

                if (state == "UPDATE") {
                    val entries = json.optJSONObject("entries")
                    val rawUrl = entries?.optString("EgywatchV5") ?: entries?.optString("EgywatchV5_fallback")

                    if (!rawUrl.isNullOrEmpty()) {
                        val cleanUrl = rawUrl.trim().removeSuffix("/")
                        mainUrl = cleanUrl
                        configResponse.headers["etag"]?.let { newEtag ->
                            setKey("EGYWATCH_SAVED_ETAG", newEtag)
                        }
                    }
                } else if (state == "NO_CHANGE") {
                }
            }
        } catch (e: Exception) {
        }
    } }

    private fun generateFid(): String { with(playback) {
        val randomBytes = ByteArray(17)
        SecureRandom().nextBytes(randomBytes)
        randomBytes[0] = ((0b01110000) or (randomBytes[0].toInt() and 0b00001111)).toByte()
        return Base64.encodeToString(
            randomBytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        ).take(22)
    } }

    override suspend fun search(query: String): List<SearchResponse>? { with(playback) {
        val encodedQuery = URLEncoder.encode("$query|vide", "UTF-8")
        val searchUrl = "$mainUrl/search/$encodedQuery/$apiKey"
        val responseText = try {
            safeGet(searchUrl, headers = appHeaders).text
        } catch (e: Exception) {
            return emptyList()
        }
        val json = JSONObject(responseText)

        val results = mutableListOf<SearchResponse>()

        val searchArray = json.optJSONArray("search")
        if (searchArray != null) {
            for (i in 0 until searchArray.length()) {
                val item = searchArray.optJSONObject(i) ?: continue
                val id = item.optInt("id", -1).takeIf { it != -1 } ?: continue
                val title = item.optString("title").ifEmpty { item.optString("name") }
                if (title.isEmpty()) continue

                val type = item.optString("type").lowercase()
                val isAnime = type == "anime" || item.optInt("is_anime", 0) == 1
                val posterPath = item.optString("poster_path").takeIf { it.isNotEmpty() }

                val (directApiUrl, tvType) = when {
                    type == "movie" -> "$mainUrl/media/detail/$id/$apiKey" to TvType.Movie
                    isAnime -> "$mainUrl/animes/show/$id/$apiKey" to TvType.Anime
                    else -> "$mainUrl/series/show/$id/$apiKey" to TvType.TvSeries
                }

                val res = if (tvType == TvType.Movie) {
                    newMovieSearchResponse(title, directApiUrl, tvType) {
                        this.posterUrl = posterPath
                    }
                } else {
                    newTvSeriesSearchResponse(title, directApiUrl, tvType) {
                        this.posterUrl = posterPath
                    }
                }
                results.add(res)
            }
            return results
        }

        return results
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        if (url.contains("/stream/show/")) {
            val res = safeGet(url, headers = appHeaders).parsedSafe<MediaDetail>() ?: return null
            val videosJson = res.videos?.toJson() ?: ""

            return newMovieLoadResponse(res.name ?: res.title ?: "بث مباشر", url, TvType.Live, videosJson) {
                this.posterUrl = res.posterPath
                this.plot = res.overview
            }
        }

        if (url.contains("/collections/media/show/")) {
            val episodes = mutableListOf<Episode>()
            var collectionName = "سلسلة أفلام"
            var poster: String? = null

            for (page in 1..3) {
                val pageRes = try {
                    safeGet("$url?page=$page", headers = appHeaders).text
                } catch (e: Exception) {
                    break
                }
                val json = JSONObject(pageRes)
                val dataArray = json.optJSONArray("data") ?: break
                if (dataArray.length() == 0) break

                for (i in 0 until dataArray.length()) {
                    val m = dataArray.optJSONObject(i) ?: continue
                    val mId = m.optInt("id")
                    val mTitle = m.optString("name").ifEmpty { m.optString("title") }
                    val mPoster = m.optString("poster_path")
                    if (poster == null) poster = mPoster

                    val movieApiUrl = "$mainUrl/media/detail/$mId/$apiKey"
                    episodes.add(
                        newEpisode(movieApiUrl) {
                            this.name = mTitle
                            this.episode = episodes.size + 1
                            this.posterUrl = mPoster
                        }
                    )
                }

                val lastPage = json.optInt("last_page", 1)
                if (page >= lastPage) break
            }

            return newTvSeriesLoadResponse(collectionName, url, TvType.Movie, episodes) {
                this.posterUrl = poster
            }
        }

        if (url.contains("/filmographie/detail/")) {
            val actorId = url.substringAfter("/detail/").substringBefore("/")
            val castInfo = safeGet("$mainUrl/cast/detail/$actorId/$apiKey", headers = appHeaders).parsedSafe<MediaDetail>()

            val episodes = mutableListOf<Episode>()
            for (page in 1..3) {
                val pageRes = try {
                    safeGet("$url?page=$page", headers = appHeaders).text
                } catch (e: Exception) {
                    break
                }
                val json = JSONObject(pageRes)
                val dataArray = json.optJSONArray("data") ?: break
                if (dataArray.length() == 0) break

                for (i in 0 until dataArray.length()) {
                    val m = dataArray.optJSONObject(i) ?: continue
                    val mId = m.optInt("id")
                    val mTitle = m.optString("name").ifEmpty { m.optString("title") }
                    val mPoster = m.optString("poster_path")

                    val movieApiUrl = "$mainUrl/media/detail/$mId/$apiKey"
                    episodes.add(
                        newEpisode(movieApiUrl) {
                            this.name = mTitle
                            this.episode = episodes.size + 1
                            this.posterUrl = mPoster
                        }
                    )
                }
                val lastPage = json.optInt("last_page", 1)
                if (page >= lastPage) break
            }

            return newTvSeriesLoadResponse(castInfo?.name ?: "أفلام الممثل", url, TvType.TvSeries, episodes) {
                this.posterUrl = castInfo?.profilePath ?: castInfo?.posterPath
                this.plot = castInfo?.biography ?: "أعمال ومشاركات الممثل"
            }
        }

        if (url.contains("/media/detail/")) {
            val res = safeGet(url, headers = appHeaders).parsedSafe<MediaDetail>() ?: return null
            val videosJson = res.videos?.toJson() ?: ""

            return newMovieLoadResponse(res.title ?: res.name ?: "", url, TvType.Movie, videosJson) {
                this.posterUrl = res.posterPath
                this.plot = res.overview
                this.year = res.releaseDate?.substringBefore("-")?.toIntOrNull()
                this.score = res.voteAverage?.let { Score.from10(it) }
            }
        }
        val isAnime = url.contains("/animes/")
        val seasonEndpoint = if (isAnime) "animes/season" else "series/season"
        val tvType = if (isAnime) TvType.Anime else TvType.TvSeries

        val res = safeGet(url, headers = appHeaders).parsedSafe<MediaDetail>() ?: return null
        val episodes = mutableListOf<Episode>()

        res.seasons?.parallelMap { season ->
            val seasonId = season.id ?: return@parallelMap
            val seasonRes = safeGet("$mainUrl/$seasonEndpoint/$seasonId/$apiKey", headers = appHeaders).parsedSafe<SeasonDetail>()

            seasonRes?.episodes?.forEach { ep ->
                val epVideosJson = ep.videos?.toJson() ?: ""

                synchronized(episodes) {
                    episodes.add(
                        newEpisode(epVideosJson) {
                            this.name = ep.name ?: ep.episodeName ?: "الحلقة ${ep.episodeNumber}"
                            this.season = season.seasonNumber
                            this.episode = ep.episodeNumber
                            this.posterUrl = ep.stillPath ?: ep.posterPath
                        }
                    )
                }
            }
        }

        return newTvSeriesLoadResponse(res.name ?: res.title ?: "", url, tvType, episodes) {
            this.posterUrl = res.posterPath
            this.plot = res.overview
            this.score = res.voteAverage?.let { Score.from10(it) }
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SeasonDetail(@JsonProperty("episodes") val episodes: List<EpisodeItem>?)

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class EpisodeItem(
        @JsonProperty("name") val name: String?,
        @JsonProperty("episode_name") val episodeName: String?,
        @JsonProperty("episode_number") val episodeNumber: Int?,
        @JsonProperty("still_path") val stillPath: String?,
        @JsonProperty("poster_path") val posterPath: String?,
        @JsonProperty("videos") val videos: List<Video>?
    )

}
