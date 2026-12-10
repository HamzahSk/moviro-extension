@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package com.moviro.lib.carateen

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.*
import org.json.JSONObject
import com.moviro.lib.spacetoongo.SpaceToonEnvelope

class CarateenPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    private fun buildHeaders(): Map<String, String> = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36",
        "Accept-Language" to "ar,en-US;q=0.9,en;q=0.8",
        "Referer" to "$mainUrl/",
        "Origin" to mainUrl,
        "Accept" to "application/json"
    )

    // ── Data classes ──────────────────────────────────────────────────────────

    suspend fun get(url: String): String? = withTimeoutOrNull(12000) {
        try {
            SpaceToonEnvelope.decode(app.get(url, headers = buildHeaders()).text)
        } catch (t: Throwable) {

            null
        }
    }

    private suspend fun spLink(epId: Int, showId: Int?): String? = withTimeoutOrNull(12000) {
        try {
            val body = mutableMapOf("episodeId" to epId.toString())
            if (showId != null) body["showId"] = showId.toString()
            SpaceToonEnvelope.decode(app.post("$mainUrl/api/sp/episode/link", headers = buildHeaders(), data = body).text)
        } catch (t: Throwable) {

            null
        }
    }

    // ── Show mapping ──────────────────────────────────────────────────────────

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        // All links are SP-based: sp:v=<vid>&e=<epId>&s=<showId>
        val raw = data.substringAfter(":")
        val map = raw.split("&").associate {
            val p = it.split("=", limit = 2)
            p.getOrElse(0) { "" } to p.getOrElse(1) { "" }
        }

        val videoId   = map["v"]?.takeIf { it.isNotBlank() && it.lowercase() != "null" }
        val episodeId = map["e"]?.takeIf { it.isNotBlank() }?.toIntOrNull()
        val showId    = map["s"]?.takeIf { it.isNotBlank() }?.toIntOrNull()

        var linkFound = false

        // Strategy 1: POST /api/sp/episode/link → get HLS link or CDN asset
        if (episodeId != null) {
            var txt: String? = null
            for (attempt in 1..3) {
                txt = spLink(episodeId, showId)
                if (txt != null) break
                if (attempt < 3) delay(700)
            }
            val obj = txt?.let { try { JSONObject(it) } catch (e: Exception) { null } }
            if (obj != null) {
                val link = obj.optString("link", "").trim().takeIf { it.startsWith("http") }
                if (link != null) {

                    callback(ExtractorLink(name, "$name SP", link, "", Qualities.Unknown.value, link.contains(".m3u8")))
                    linkFound = true
                }
                val cdn = obj.optString("cdn_stream_private_id", "").trim()
                    .takeIf { it.isNotBlank() && it.lowercase() != "null" }
                if (cdn != null) {
                    val cdnUrl = "https://vod.spacetoongo.com/asset/$cdn/play_video/index.m3u8"

                    callback(ExtractorLink(name, "$name VOD", cdnUrl, "", Qualities.Unknown.value, true))
                    linkFound = true
                }
            }
        }

        // Strategy 2: Pegasus HLS fallback (older episodes with a stored video_id hash)
        if (!linkFound && videoId != null && videoId.length > 20) {
            val pegUrl = "https://pegasus.5387692.xyz/api/hls/$videoId/playlist.m3u8"

            callback(ExtractorLink(name, "$name HLS", pegUrl, "", Qualities.Unknown.value, true))
            linkFound = true
        }

        return linkFound
    }

}
