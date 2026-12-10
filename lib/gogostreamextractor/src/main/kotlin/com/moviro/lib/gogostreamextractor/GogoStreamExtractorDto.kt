package com.moviro.lib.gogostreamextractor

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class EncryptedDataDto(val data: String)

@JsonIgnoreProperties(ignoreUnknown = true)
data class DecryptedDataDto(val source: List<SourceDto>)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SourceDto(val file: String, val label: String = "", val type: String)
