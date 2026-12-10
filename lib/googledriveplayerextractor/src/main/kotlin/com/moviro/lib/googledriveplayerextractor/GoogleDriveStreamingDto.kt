package com.moviro.lib.googledriveplayerextractor

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class GoogleDriveStreamingResponse(
    @JsonProperty("mediaStreamingData") val mediaStreamingData: MediaStreamingData,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class MediaStreamingData(
    @JsonProperty("formatStreamingData") val formatStreamingData: FormatStreamingData,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class FormatStreamingData(
    @JsonProperty("progressiveTranscodes") val progressiveTranscodes: List<ProgressiveTranscode>,
    @JsonProperty("adaptiveTranscodes") val adaptiveTranscodes: List<AdaptiveTranscode>,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ProgressiveTranscode(
    val itag: Int,
    val url: String,
    @JsonProperty("transcodeMetadata") val transcodeMetadata: TranscodeMetadata,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AdaptiveTranscode(
    val itag: Int,
    val url: String,
    @JsonProperty("transcodeMetadata") val transcodeMetadata: AdaptiveTranscodeMetadata,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class TranscodeMetadata(
    val height: Int,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AdaptiveTranscodeMetadata(
    @JsonProperty("mimeType") val mimeType: String,
    val height: Int,
    @JsonProperty("maxContainerBitrate") val maxContainerBitrate: Int,
    @JsonProperty("audioCodecString") val audioCodecString: String? = null,
)
