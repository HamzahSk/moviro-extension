package com.moviro

import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

// ============================== TMDB DTOs ===============================

@JsonIgnoreProperties(ignoreUnknown = true)
data class MediaPageDto(
    val page: Int = 1,
    val results: List<MediaItemDto> = emptyList(),
    @JsonProperty("total_pages")
    val totalPages: Int = 1,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class MediaItemDto(
    val id: Int = 0,
    @JsonProperty("poster_path")
    val posterPath: String? = null,
    @JsonProperty("media_type")
    val mediaType: String? = null,
    val title: String? = null,
    val name: String? = null,
    @JsonProperty("release_date")
    val releaseDate: String? = null,
    @JsonProperty("first_air_date")
    val firstAirDate: String? = null,
    @JsonProperty("vote_average")
    val voteAverage: Double? = null,
    @JsonProperty("original_language")
    val originalLanguage: String? = null,
    @JsonProperty("origin_country")
    val originCountries: List<String> = emptyList(),
    @JsonProperty("genre_ids")
    val genreIds: List<Int> = emptyList(),
) {
    val realTitle: String
        get() = title ?: name ?: "No Title"

    val realYear: Int?
        get() = (releaseDate ?: firstAirDate)?.take(4)?.toIntOrNull()

    val isAnime: Boolean
        get() = (originalLanguage == "ja" || "JP" in originCountries) &&
            ANIMATION_GENRE_ID in genreIds
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class ExternalIdsDto(
    @JsonProperty("imdb_id")
    val imdbId: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class GenreDto(val name: String = "")

@JsonIgnoreProperties(ignoreUnknown = true)
data class CompanyDto(val name: String = "")

@JsonIgnoreProperties(ignoreUnknown = true)
data class NetworkDto(val name: String = "")

// ============================= Movie Detail =============================

@JsonIgnoreProperties(ignoreUnknown = true)
data class MovieDetailDto(
    val id: Int = 0,
    val title: String = "",
    val genres: List<GenreDto> = emptyList(),
    val overview: String? = null,
    @JsonProperty("poster_path")
    val posterPath: String? = null,
    @JsonProperty("backdrop_path")
    val backdropPath: String? = null,
    val status: String? = null,
    @JsonProperty("release_date")
    val releaseDate: String? = null,
    @JsonProperty("vote_average")
    val voteAverage: Double = 0.0,
    @JsonProperty("production_companies")
    val productionCompanies: List<CompanyDto> = emptyList(),
    @JsonProperty("origin_country")
    val countries: List<String> = emptyList(),
    @JsonProperty("original_title")
    val originalTitle: String? = null,
    @JsonProperty("external_ids")
    val externalIds: ExternalIdsDto? = null,
    val tagline: String? = null,
    val homepage: String? = null,
    val runtime: Int? = null,
)

// ============================== TV Detail ==============================

@JsonIgnoreProperties(ignoreUnknown = true)
data class TvDetailDto(
    val id: Int = 0,
    val name: String = "",
    val genres: List<GenreDto> = emptyList(),
    val overview: String? = null,
    @JsonProperty("poster_path")
    val posterPath: String? = null,
    @JsonProperty("backdrop_path")
    val backdropPath: String? = null,
    val status: String? = null,
    @JsonProperty("first_air_date")
    val firstAirDate: String? = null,
    @JsonProperty("last_air_date")
    val lastAirDate: String? = null,
    val seasons: List<SeasonDto> = emptyList(),
    val networks: List<NetworkDto> = emptyList(),
    @JsonProperty("production_companies")
    val productionCompanies: List<CompanyDto> = emptyList(),
    @JsonProperty("vote_average")
    val voteAverage: Double = 0.0,
    @JsonProperty("origin_country")
    val countries: List<String> = emptyList(),
    @JsonProperty("original_name")
    val originalName: String? = null,
    @JsonProperty("external_ids")
    val externalIds: ExternalIdsDto? = null,
    val tagline: String? = null,
    val homepage: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SeasonDto(
    val id: Int = 0,
    val name: String = "",
    @JsonProperty("season_number")
    val seasonNumber: Int = 0,
    @JsonProperty("poster_path")
    val posterPath: String? = null,
    val overview: String? = null,
)

// =========================== TV Season Detail ===========================

@JsonIgnoreProperties(ignoreUnknown = true)
data class TvSeasonDetailDto(
    val episodes: List<EpisodeDto> = emptyList(),
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class EpisodeDto(
    val name: String = "",
    @JsonProperty("episode_number")
    val episodeNumber: Int = 0,
    @JsonProperty("air_date")
    val airDate: String? = null,
    val overview: String? = null,
    @JsonProperty("still_path")
    val stillPath: String? = null,
    val runtime: Int? = null,
)

// ============================ Stream Resolver ===========================

@JsonIgnoreProperties(ignoreUnknown = true)
data class SeedDto(
    val seed: String = "",
    @JsonProperty("ttlMs")
    val ttlMs: Long? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class VideasyDecryptedResult(
    // Current shape: each source is one playable URL with its own quality label.
    val sources: List<VideasySourceDto>? = null,
    // Site player's adaptive master playlist.
    val playlist: String? = null,
    // Legacy: multi-quality stream map.
    val streams: Map<String, String>? = null,
    // Legacy: single HLS playlist.
    val url: String? = null,
    val subtitles: List<MovySubtitleDto> = emptyList(),
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class VideasySourceDto(
    val url: String = "",
    val quality: String? = null,
)

// Subtitle field names vary by lane: {file,label}, {url,language}, {src,name,display}.
@JsonIgnoreProperties(ignoreUnknown = true)
data class MovySubtitleDto(
    @JsonAlias("file", "src")
    val url: String? = null,
    @JsonAlias("label", "lang", "name", "display")
    val language: String? = null,
)

// ============================ Server Catalog ============================

data class VideasyServer(
    val displayName: String,
    val path: String,
    // Sent as the ?language= query param (some backends filter on it).
    val language: String? = null,
    // Display-only audio-language hint.
    val audioLabel: String? = "Original",
)

const val ANIMATION_GENRE_ID = 16
