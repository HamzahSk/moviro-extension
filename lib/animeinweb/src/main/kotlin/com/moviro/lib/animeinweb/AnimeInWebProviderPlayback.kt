package com.moviro.lib.animeinweb

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addPoster
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap




    data class CachedBody(val text: String, val at: Long, val ttl: Long)


class AnimeInWebProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val responseCache = ConcurrentHashMap<String, CachedBody>()

    fun cacheTtl(url: String): Long = when {
        url.contains("/home/data") -> 60_000L
        url.contains("/schedule/data") -> 5 * 60_000L
        url.contains("/explore/movie") -> 60_000L
        url.contains("/movie/detail") -> 5 * 60_000L
        url.contains("/movie/episode") -> 5 * 60_000L
        else -> 30_000L
    }

    fun cacheGet(url: String): String? {
        if (!AnimeInWebSettings.cacheEnabled()) return null
        val hit = responseCache[url] ?: return null
        if (System.currentTimeMillis() - hit.at > hit.ttl) {
            responseCache.remove(url)
            return null
        }
        return hit.text
    }

    fun cachePut(url: String, text: String) {
        if (!AnimeInWebSettings.cacheEnabled()) return
        responseCache[url] = CachedBody(text, System.currentTimeMillis(), cacheTtl(url))
        if (responseCache.size > 96) {
            val cutoff = System.currentTimeMillis() - 5 * 60_000L
            responseCache.entries.removeIf { it.value.at < cutoff }
        }
    }

    fun apiUrl(path: String): String = "$mainUrl/api/proxy/3/2$path"

    suspend inline fun <reified T : Any> fetchJson(url: String): T {
        cacheGet(url)?.let { return parseJson<T>(it) }

        var headers = AnimeInWebAuth.authHeaders()
        var response = app.get(url, headers = headers, timeout = 20_000L)
        if (response.code == 401) {
            headers = AnimeInWebAuth.retryAfterAuthFailure()
            response = app.get(url, headers = headers, timeout = 20_000L)
        }
        if (response.code == 401) {
            AnimeInWebAuth.clear()
            throw AnimeInWebLoginRequired()
        }
        if (!response.isSuccessful) {
            throw Exception("AnimeInWeb error ${response.code}")
        }
        val text = response.text
        if (text.isBlank()) throw Exception("AnimeInWeb returned an empty response.")
        if (text.contains("\"error\":true") && text.contains("\"data\":null")) {
            if (text.contains("AUTH_REQUIRED") || text.contains("INVALID_ACCESS_TOKEN")) {
                throw AnimeInWebLoginRequired()
            }
            throw Exception("AnimeInWeb returned an error response.")
        }
        cachePut(url, text)
        return parseJson<T>(text)
    }

    fun qualityValue(label: String?): Int = when {
        label?.contains("1080") == true -> Qualities.P1080.value
        label?.contains("720") == true -> Qualities.P720.value
        label?.contains("480") == true -> Qualities.P480.value
        label?.contains("360") == true -> Qualities.P360.value
        else -> Qualities.Unknown.value
    }

    // the schedule API only answers full Indonesian day names
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (data.isBlank()) return false
        // some app builds hand back the episode url instead of the raw id
        val epId = data.trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() } ?: return false
        val stream = fetchJson<StreamEnvelope>("${apiUrl("/episode/streamnew")}/$epId").data
        var found = false

        val direct = stream.server.filter { it.type == "direct" && !it.link.isNullOrBlank() }
        val ordered = if (AnimeInWebSettings.bestQualityFirst()) {
            direct.sortedByDescending { qualityValue(it.quality) }
        } else {
            direct
        }
        for (server in ordered) {
            val link = server.link ?: continue
            val label = server.name?.takeIf { it.isNotBlank() } ?: "RAPSODI"
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = label,
                    url = link,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.quality = qualityValue(server.quality)
                    this.referer = "$mainUrl/"
                }
            )
            found = true
        }

        if (AnimeInWebSettings.showAllServers()) {
            for (server in stream.server) {
                if (server.type == "direct") continue
                val link = server.link?.takeIf { it.isNotBlank() } ?: continue
                // the site's player only streams direct servers, the rest are legacy
                val host = runCatching { URI(link).host ?: "" }.getOrDefault("")
                if (host == "www.blogger.com" || host == "gdplayer.to") {
                    try {
                        if (loadExtractor(link, "$mainUrl/", subtitleCallback, callback)) found = true
                    } catch (e: Exception) {
                        android.util.Log.d("AnimeInWeb", "embed extraction failed: ${e.message}")
                    }
                }
            }
        }

        return found
    }

    companion object {
        const val EXPLORE_PAGE_SIZE = 60
        const val EPISODES_PER_PAGE = 30
        const val PAGE_BATCH = 6
        const val MAX_EPISODE_PAGES = 60

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class MovieItem(
            val id: String = "",
            val title: String? = null,
            val synopsis: String? = null,
            val synonyms: String? = null,
            val image_poster: String? = null,
            val image_cover: String? = null,
            val type: String? = null,
            val year: String? = null,
            val day: String? = null,
            val status: String? = null,
            val studio: String? = null,
            val aired_start: String? = null,
            val genre: String? = null
        )

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class EpisodeItem(
            val id: String = "",
            val index: String? = null,
            val title: String? = null,
            val id_movie: String? = null,
            val key_time: String? = null,
            val image: String? = null
        )

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class ServerItem(
            val id: String = "",
            val link: String? = null,
            val quality: String? = null,
            val key_file_size: String? = null,
            val name: String? = null,
            val type: String? = null,
            val domain: String? = null,
            val username: String? = null,
            val server_id: String? = null
        )

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class HomeData(
            val hot: List<MovieItem> = emptyList(),
            val new: List<MovieItem> = emptyList(),
            val popular: List<MovieItem> = emptyList(),
            val waiting: List<MovieItem> = emptyList(),
            val random: List<MovieItem> = emptyList(),
            val today: List<MovieItem> = emptyList()
        )

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class HomeEnvelope(val data: HomeData = HomeData())

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class ExploreData(val movie: List<MovieItem> = emptyList())

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class ExploreEnvelope(val data: ExploreData = ExploreData())

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class ScheduleData(val movie: List<MovieItem> = emptyList())

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class ScheduleEnvelope(val data: ScheduleData = ScheduleData())

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class DetailData(val movie: MovieItem = MovieItem(), val episode: EpisodeItem? = null)

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class DetailEnvelope(val data: DetailData = DetailData())

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class EpisodeListData(val episode: List<EpisodeItem> = emptyList())

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class EpisodeListEnvelope(val data: EpisodeListData = EpisodeListData())

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class StreamData(
            val episode: EpisodeItem? = null,
            val episode_next: EpisodeItem? = null,
            val server: List<ServerItem> = emptyList()
        )

        @JsonIgnoreProperties(ignoreUnknown = true)
        data class StreamEnvelope(val data: StreamData = StreamData())
    }

}
