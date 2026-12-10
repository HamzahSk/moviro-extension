package com.moviro.lib.movy

import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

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

