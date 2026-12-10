package com.moviro.lib.kodikextractor

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * Signed parameters the Kodik player embeds in the page as a JSON blob assigned to
 * `urlParams`. They have to be posted back to the player to get the actual stream URLs.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
class KodikFormData(
    val d: String = "",
    @JsonProperty("d_sign") val dSign: String = "",
    val pd: String = "",
    @JsonProperty("pd_sign") val pdSign: String = "",
    val ref: String = "",
    @JsonProperty("ref_sign") val refSign: String = "",
)

@JsonIgnoreProperties(ignoreUnknown = true)
class KodikVideoInfo(val src: String)

@JsonIgnoreProperties(ignoreUnknown = true)
class KodikVideoQuality(
    @JsonProperty("360") val ugly: List<KodikVideoInfo> = emptyList(),
    @JsonProperty("480") val bad: List<KodikVideoInfo> = emptyList(),
    @JsonProperty("720") val good: List<KodikVideoInfo> = emptyList(),
    @JsonProperty("1080") val full: List<KodikVideoInfo> = emptyList(),
)

@JsonIgnoreProperties(ignoreUnknown = true)
class KodikData(val links: KodikVideoQuality)
