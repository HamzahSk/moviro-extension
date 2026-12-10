@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package com.moviro.lib.cartoony

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.*
import org.json.JSONObject
import com.moviro.lib.spacetoongo.SpaceToonEnvelope

class CartoonyPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    private fun buildHeaders(): Map<String, String> = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36",
        "Accept-Language" to "ar,en-US;q=0.9,en;q=0.8",
        "Referer" to "$mainUrl/",
        "Origin" to mainUrl,
        "Accept" to "application/json"
    )

    suspend fun get(url: String): String? = withTimeoutOrNull(12000) {
        try {
            SpaceToonEnvelope.decode(app.get(url, headers = buildHeaders()).text)
        } catch (t: Throwable) {

            null
        }
    }

    suspend fun legacyGet(path: String): String? =
        get("$mainUrl/api/$path")

    // SP POST /api/sp/episode/link — returns JSON with 'link' field (vod.spacetoongo.com HLS URL)

    private suspend fun spLink(epId: Int, showId: Int?): String? = withTimeoutOrNull(12000) {
        try {
            val body = mutableMapOf("episodeId" to epId.toString())
            if (showId != null) body["showId"] = showId.toString()
            SpaceToonEnvelope.decode(app.post("$mainUrl/api/sp/episode/link", headers = buildHeaders(), data = body).text)
        } catch (t: Throwable) {

            null
        }
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        val isSp = data.startsWith("sp:")
        val raw = data.substringAfter(":")

        // Parse key=value format: sp:v=<vid>&e=<epId>&s=<showId>
        val map = raw.split("&").associate {
            val p = it.split("=", limit = 2)
            p.getOrElse(0) { "" } to p.getOrElse(1) { "" }
        }

        val videoId   = map["v"]?.takeIf { it.isNotBlank() && it.lowercase() != "null" }
        val episodeId = map["e"]?.takeIf { it.isNotBlank() && it.lowercase() != "null" }?.toIntOrNull()
        val showId    = map["s"]?.takeIf { it.isNotBlank() && it.lowercase() != "null" }?.toIntOrNull()

        var linkFound = false

        if (isSp) {
            // ── SP PATH ──────────────────────────────────────────────────────
            // POST /api/sp/episode/link → returns 'link' (vod.spacetoongo.com HLS URL)
            if (episodeId != null) {
                var txt: String? = null
                for (attempt in 1..2) {
                    txt = spLink(episodeId, showId)
                    if (txt != null) break
                    if (attempt < 2) delay(800)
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

            // Fallback: Pegasus HLS (old-style episodes that have a hex video_id)
            if (!linkFound && videoId != null && videoId.length > 20) {
                val pegUrl = "https://pegasus.5387692.xyz/api/hls/$videoId/playlist.m3u8"

                callback(ExtractorLink(name, "$name HLS", pegUrl, "", Qualities.Unknown.value, true))
                linkFound = true
            }
        } else {
            // ── LEGACY PATH ──────────────────────────────────────────────────
            // Stage 1: Pegasus HLS with the videoId stored at episode list time
            if (videoId != null && videoId.length > 10) {
                val pegUrl = "https://pegasus.5387692.xyz/api/hls/$videoId/playlist.m3u8"

                callback(ExtractorLink(name, "$name HLS", pegUrl, "", Qualities.Unknown.value, true))
                linkFound = true
            }

            // Stage 2: Legacy streamUrl via legacy episode API
            if (!linkFound && episodeId != null && showId != null) {
                val legTxt = legacyGet("episode?episodeId=$episodeId&showId=$showId")
                    ?: legacyGet("episode?episodeId=$episodeId")
                if (legTxt != null) {
                    val obj = try { JSONObject(legTxt) } catch (e: Exception) { null }
                    val su = obj?.optString("streamUrl", "")?.trim()?.takeIf { it.startsWith("http") }
                    if (su != null) {

                        callback(ExtractorLink(name, "$name Legacy", su, "", Qualities.Unknown.value, su.contains(".m3u8")))
                        linkFound = true
                    }
                }
            }
        }

        return linkFound
    }

}
