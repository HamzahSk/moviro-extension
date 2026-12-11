package com.moviro.lib.carateenplayback

import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newLiveSearchResponse
import com.lagradost.cloudstream3.newLiveStreamLoadResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

private const val UA =
    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

class CarateenProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val json = Json { ignoreUnknownKeys = true }

 val shows = java.util.concurrent.ConcurrentHashMap<String, List<JsonObject>>()

 val requestHeaders get() = mapOf(
        "User-Agent" to UA,
        "Referer" to "$mainUrl/",
    )

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val parts = data.substringAfter("$mainUrl/").split("|")
        val kind = parts.getOrNull(0) ?: return false
        val showId = parts.getOrNull(1) ?: return false

        if (kind == "live") {
            val channel = getChannels().firstOrNull { it.str("id") == showId } ?: return false
            val streamUrl = channel.str("url") ?: return false
            val link = if (streamUrl.startsWith("http")) streamUrl else "$mainUrl$streamUrl"
            val headers = if (channel.str("isLegacy") == "true") mapOf("User-Agent" to UA)
            else requestHeaders
            callback(
                newExtractorLink(name, channel.str("name") ?: name, link, ExtractorLinkType.M3U8) {
                    this.headers = headers
                },
            )
            return true
        }
        val targets: List<Pair<String, String?>> = parts.getOrNull(2)?.let { listOf(it to null) }
            ?: fetchEpisodes(kind, showId).mapNotNull { ep ->
                val epId = ep.episodeId(kind) ?: return@mapNotNull null
                epId to ep.str(if (kind == "sp") "number" else "order_id")
            }

        var found = false
        for ((epId, number) in targets) {
            val link = if (kind == "sp") spLink(epId) else tgLink(epId, showId)
            if (link == null) continue
            val label = if (targets.size > 1 && number != null) "$name - $number" else name
            callback(
                newExtractorLink(name, label, link, ExtractorLinkType.M3U8) {
                    this.headers = requestHeaders
                },
            )
            found = true
        }
        return found
    }

 suspend fun getChannels(): List<JsonObject> = shows["live"] ?: run {
        val list = ((get("/api/sp/live") as? JsonObject)?.get("channels") as? JsonArray)
            ?.mapNotNull { it as? JsonObject } ?: emptyList()
        if (list.isNotEmpty()) shows["live"] = list
        list
    }

 suspend fun fetchEpisodes(kind: String, showId: String): List<JsonObject> {
        val path = if (kind == "sp") "/api/sp/episodes?id=$showId" else "/api/episodes?id=$showId"
        return (get(path) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
    }

 suspend fun spLink(episodeId: String): String? =
        (post("/api/sp/episode/link", mapOf("episodeId" to episodeId)) as? JsonObject)?.str("link")

 suspend fun tgLink(episodeId: String, showId: String): String? =
        (get("/api/episode?episodeId=$episodeId&showId=$showId") as? JsonObject)?.str("streamUrl")

 suspend fun get(path: String): JsonElement? = try {
        decode(app.get("$mainUrl$path", headers = requestHeaders).text)
    } catch (_: Exception) {
        null
    }

 suspend fun post(path: String, body: Map<String, String>): JsonElement? = try {
        decode(app.post("$mainUrl$path", json = body, headers = requestHeaders).text)
    } catch (_: Exception) {
        null
    }

 fun decode(text: String): JsonElement? =
        com.moviro.lib.spacetoongo.SpaceToonEnvelope.decode(text)?.let {
            runCatching { json.parseToJsonElement(it) }.getOrNull()
        }

 fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }

 fun JsonObject.episodeId(kind: String) =
        if (kind == "sp") str("slug") ?: str("id") else str("id")
}
