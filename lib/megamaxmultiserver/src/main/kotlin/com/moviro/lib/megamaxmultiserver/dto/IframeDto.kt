package com.moviro.lib.megamaxmultiserver.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class IframeResponse(
    val props: Props,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class Props(
    val streams: Streams,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class Streams(
    val data: List<Data>,
    val msg: String,
    val status: String,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class Data(
    val mirrors: List<Mirror>,
    val resolution: String,
    val size: Long,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class Mirror(
    val driver: String,
    val link: String,
)
