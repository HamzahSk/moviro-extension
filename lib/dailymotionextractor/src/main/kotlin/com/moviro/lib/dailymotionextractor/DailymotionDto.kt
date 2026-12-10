package com.moviro.lib.dailymotionextractor

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
class DailyQuality(
    val qualities: Auto? = null,
    val subtitles: Subtitle? = null,
    val error: Error? = null,
    val id: String? = null,
    @JsonProperty("stream_formats") private val streamFormats: Map<String, String>? = null,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    class Error(val type: String)

    /** Whether every quality is served as fMP4 HLS (`EXT-X-MAP` init segments) rather than MPEG-TS. */
    val isFmp4: Boolean
        get() = !streamFormats.isNullOrEmpty() && streamFormats.values.all { it.equals("fMP4", ignoreCase = true) }
}

@JsonIgnoreProperties(ignoreUnknown = true)
class Auto(val auto: List<Item>) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    class Item(val url: String)
}

@JsonIgnoreProperties(ignoreUnknown = true)
class Subtitle(
    @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = SubtitleListDeserializer::class)
    val data: List<SubtitleDto>,
)

@JsonIgnoreProperties(ignoreUnknown = true)
class SubtitleDto(val label: String, val urls: List<String>)

class SubtitleListDeserializer : com.fasterxml.jackson.databind.JsonDeserializer<List<SubtitleDto>>() {
    override fun deserialize(parser: com.fasterxml.jackson.core.JsonParser, context: com.fasterxml.jackson.databind.DeserializationContext): List<SubtitleDto> {
        val node = parser.codec.readTree<com.fasterxml.jackson.databind.JsonNode>(parser)
        return if (node.isObject) node.elements().asSequence().mapNotNull {
            runCatching { parser.codec.treeToValue(it, SubtitleDto::class.java) }.getOrNull()
        }.toList() else emptyList()
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
class TokenResponse(
    @JsonProperty("access_token") val accessToken: String,
    @JsonProperty("token_type") val tokenType: String,
)

@JsonIgnoreProperties(ignoreUnknown = true)
class ProtectedResponse(val data: DataObject) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    class DataObject(val video: VideoObject) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        class VideoObject(val xid: String)
    }
}
