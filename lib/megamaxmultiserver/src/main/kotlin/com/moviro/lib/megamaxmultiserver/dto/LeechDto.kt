package com.moviro.lib.megamaxmultiserver.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class LeechResponse(
    val props: LeechProps,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class LeechProps(
    val streams: LeechStreams,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class LeechStreams(
    val data: List<LeechData>,
    val msg: String,
    val status: String,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class LeechData(
    val file: String,
    val label: String,
    val size: Long,
    val type: String,
)
