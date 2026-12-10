package com.moviro.lib.burstcloudextractor

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class BurstCloudDto(val purchase: Purchase)

@JsonIgnoreProperties(ignoreUnknown = true)
data class Purchase(val cdnUrl: String)
