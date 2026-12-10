package com.moviro.lib.youtubeextractor

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubeContext(val client: Map<String, String>)

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubeVisitorRequest(val context: YoutubeContext)

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubePlayerRequest(
    val context: YoutubeContext,
    val videoId: String,
    val cpn: String,
    val contentCheckOk: Boolean,
    val racyCheckOk: Boolean,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubeVisitorResponse(val responseContext: YoutubeResponseContext)

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubeResponseContext(val visitorData: String)

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubePlayerResponse(
    val playabilityStatus: YoutubePlayabilityStatus,
    val streamingData: YoutubeStreamingData? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubePlayabilityStatus(val status: String, val reason: String? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubeStreamingData(
    val hlsManifestUrl: String? = null,
    val formats: List<YoutubeFormat> = emptyList(),
    val adaptiveFormats: List<YoutubeFormat> = emptyList(),
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubeFormat(
    val url: String? = null,
    val mimeType: String,
    val qualityLabel: String? = null,
    val height: Int? = null,
    val fps: Int? = null,
    val bitrate: Int? = null,
    val averageBitrate: Long? = null,
    val audioTrack: YoutubeAudioTrack? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal class YoutubeAudioTrack(
    val id: String? = null,
    val displayName: String? = null,
    val audioIsDefault: Boolean = false,
)
