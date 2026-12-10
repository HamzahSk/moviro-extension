package com.moviro.lib.kdesa

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

const val KdesaProviderPlaybackTAG = "Kdesa"

const val TMDB_IMG = "https://image.tmdb.org/t/p/w500"
const val TMDB_BACK = "https://image.tmdb.org/t/p/original"

const val KdesaProviderPlaybackUA =
    "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.0.0 Mobile Safari/537.36"

fun siteHeaders(referer: String): Map<String, String> {
    return mapOf(
        "Accept" to "*/*",
        "User-Agent" to KdesaProviderPlaybackUA,
        "Referer" to referer
    )
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class DiscoverItem(
    @JsonProperty("id") val id: Int? = null,
    @JsonProperty("title") val title: String? = null,
    @JsonProperty("year") val year: String? = null,
    @JsonProperty("rating") val rating: Double? = null,
    @JsonProperty("mediaType") val mediaType: String? = null,
    @JsonProperty("poster") val poster: String? = null,
    @JsonProperty("description") val description: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class DiscoverResp(val items: List<DiscoverItem>? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SearchResp(val results: List<DiscoverItem>? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
data class DetailGenre(val name: String? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
data class DetailSeason(
    @JsonProperty("season_number") val seasonNumber: Int? = null,
    @JsonProperty("episode_count") val episodeCount: Int? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class DetailJson(
    val id: Int? = null,
    val title: String? = null,
    val name: String? = null,
    val overview: String? = null,
    @JsonProperty("poster_path") val posterPath: String? = null,
    @JsonProperty("backdrop_path") val backdropPath: String? = null,
    @JsonProperty("release_date") val releaseDate: String? = null,
    @JsonProperty("first_air_date") val firstAirDate: String? = null,
    val runtime: Int? = null,
    @JsonProperty("vote_average") val voteAverage: Double? = null,
    val genres: List<DetailGenre>? = null,
    val status: String? = null,
    val seasons: List<DetailSeason>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class EpisodeListSeason(
    val season: Int? = null,
    val episodes: Int? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class EpisodeMeta(
    val episode: Int? = null,
    val name: String? = null,
    val runtime: Int? = null,
    val still: String? = null,
    val overview: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class EpisodesResp(
    val seasons: List<EpisodeListSeason>? = null,
    val episodes: List<EpisodeMeta>? = null
)

suspend fun fetchEpisodesIndex(tmdbId: Int, season: Int): EpisodesResp? {
    return try {
        val response = app.get(
            "$EMBED/api/episodes/$tmdbId/$season?v=2",
            headers = embedHeaders(),
            timeout = 30L
        )
        parseJson<EpisodesResp>(response.text)
    } catch (e: Exception) {
        Log.d(KdesaProviderPlaybackTAG, "episode index: ${e.message}")
        null
    }
}

// the detail json is embedded in the rsc flight stream, a brace scan is the
// only way to cut it out without pulling in a full rsc parser
fun extractDetailJson(rsc: String): String? {
    val key = "\"detail\":"
    val keyAt = rsc.indexOf(key)
    if (keyAt < 0) return null
    val start = rsc.indexOf('{', keyAt + key.length)
    if (start < 0) return null
    var depth = 0
    var inString = false
    var escaped = false
    var i = start
    while (i < rsc.length) {
        val c = rsc[i]
        if (inString) {
            when {
                escaped -> escaped = false
                c == '\\' -> escaped = true
                c == '"' -> inString = false
            }
        } else {
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return rsc.substring(start, i + 1)
                }
            }
        }
        i++
    }
    return null
}





class KdesaProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun payloadParts(raw: String): List<String> {
        val parts = raw.split("|")
        if (parts.isEmpty()) return emptyList()
        return listOf(parts[0].substringAfterLast('/')) + parts.drop(1)
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val parts = payloadParts(data)
        val type = if (parts.getOrNull(0) == "tv") "tv" else "movie"
        val tmdbId = parts.getOrNull(1)?.toIntOrNull() ?: return false

        val resolver = KdesaSources(mainUrl)
        return if (type == "movie") {
            resolver.resolveMovie(tmdbId, subtitleCallback, callback)
        } else {
            val season = parts.getOrNull(2)?.toIntOrNull() ?: return false
            val episode = parts.getOrNull(3)?.toIntOrNull() ?: return false
            resolver.resolveShow(tmdbId, season, episode, subtitleCallback, callback)
        }
    }

}
