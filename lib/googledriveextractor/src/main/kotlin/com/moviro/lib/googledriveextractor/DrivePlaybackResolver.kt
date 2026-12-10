package com.moviro.lib.googledriveextractor

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject

class DrivePlaybackResolver(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    private fun extractDriveFileId(url: String): String? {
        return Regex("""(?:/d/|[?&]id=|/uc\?id=|/file/d/)([a-zA-Z0-9_-]{20,})""")
            .find(url)
            ?.groupValues
            ?.get(1)
    }

    private fun parseHeight(format: JSONObject): Int {
        val directHeight = format.optInt("height", 0)
        if (directHeight > 0) return directHeight
        val label = format.optString("qualityLabel")
        return Regex("""(\d{3,4})p""").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    // ── IMDb / Cinemeta Metadata ─────────────────────────────────────────────

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        if (!data.contains("drive.google.com")) {
            callback(
                newExtractorLink(name, "$name Link", data, ExtractorLinkType.VIDEO) {
                    this.referer = mainUrl
                    this.quality = Qualities.Unknown.value
                }
            )
            return true
        }

        // Extract the file ID
        val id = extractDriveFileId(data)
        if (id == null) {

            return false
        }

        // ── Step 1: Try CloudStream's built-in extractor system with normalized Drive watch URL
        val normalizedWatchUrl = "https://drive.google.com/file/d/$id/view"
        if (loadExtractor(normalizedWatchUrl, "https://drive.google.com/", subtitleCallback, callback)) {

            return true
        }

        // ── Step 2: Prefer real streaming URLs from Drive video info (avoids HTML container parsing errors)
        try {
            val infoUrl = "https://drive.google.com/get_video_info?docid=$id"
            val infoResp = app.get(
                infoUrl,
                referer = "https://drive.google.com/"
            ).text

            val infoMap = DriveVideoInfo.parseFormEncoded(infoResp)
            val playerResponseRaw = infoMap["player_response"]
            val hlsvp = infoMap["hlsvp"]?.takeIf { it.startsWith("http") }

            if (!hlsvp.isNullOrBlank()) {

                callback(
                    newExtractorLink(name, "Google Drive HLS", hlsvp, ExtractorLinkType.M3U8) {
                        this.referer = "https://drive.google.com/"
                        this.quality = Qualities.Unknown.value
                    }
                )
                return true
            }

            if (!playerResponseRaw.isNullOrBlank()) {
                val playerResponse = JSONObject(playerResponseRaw)
                val streamingData = playerResponse.optJSONObject("streamingData")
                val hlsManifestUrl = streamingData?.optString("hlsManifestUrl")?.takeIf { it.startsWith("http") }

                data class DriveCandidate(
                    val url: String,
                    val height: Int,
                    val hasAudio: Boolean
                )

                val candidates = mutableListOf<DriveCandidate>()
                val arrays = listOf(
                    streamingData?.optJSONArray("formats"),
                    streamingData?.optJSONArray("adaptiveFormats")
                )
                arrays.forEach { arr ->
                    if (arr == null) return@forEach
                    for (i in 0 until arr.length()) {
                        val format = arr.optJSONObject(i) ?: continue
                        val mimeType = format.optString("mimeType")
                        if (!mimeType.contains("video")) continue
                        val directUrl = format.optString("url").takeIf { it.startsWith("http") }
                            ?: format.optString("signatureCipher").let { DriveVideoInfo.urlFromCipher(it) }
                            ?: format.optString("cipher").let { DriveVideoInfo.urlFromCipher(it) }
                        if (directUrl.isNullOrBlank()) continue
                        val height = parseHeight(format)
                        val hasAudio = format.optInt("audioChannels", 0) > 0 ||
                            mimeType.contains("mp4a") || mimeType.contains("opus") || mimeType.contains("vorbis")
                        candidates.add(DriveCandidate(directUrl, height, hasAudio))
                    }
                }

                val bestMuxed = candidates.filter { it.hasAudio }.maxByOrNull { it.height }
                if (bestMuxed != null) {

                    callback(
                        newExtractorLink(name, "Google Drive ${bestMuxed.height}p", bestMuxed.url, ExtractorLinkType.VIDEO) {
                            this.referer = "https://drive.google.com/"
                            this.quality = if (bestMuxed.height > 0) bestMuxed.height else Qualities.Unknown.value
                        }
                    )
                    return true
                }

                if (!hlsManifestUrl.isNullOrBlank()) {

                    callback(
                        newExtractorLink(name, "Google Drive HLS", hlsManifestUrl, ExtractorLinkType.M3U8) {
                            this.referer = "https://drive.google.com/"
                            this.quality = Qualities.P1080.value
                        }
                    )
                    return true
                }

                val bestAny = candidates.maxByOrNull { it.height }
                if (bestAny != null) {

                    callback(
                        newExtractorLink(name, "Google Drive ${bestAny.height}p", bestAny.url, ExtractorLinkType.VIDEO) {
                            this.referer = "https://drive.google.com/"
                            this.quality = if (bestAny.height > 0) bestAny.height else Qualities.Unknown.value
                        }
                    )
                    return true
                }
            }
        } catch (e: Exception) {

        }

        // Reuse the global cookie/form implementation before legacy /uc confirmation fallbacks.
        try {
            var found = false
            GoogleDriveExtractor().getUrl(normalizedWatchUrl, "https://drive.google.com/", subtitleCallback) {
                found = true
                callback(it)
            }
            if (found) return true
        } catch (_: Exception) {
            // Older /uc pages may embed a UUID in text instead of a form.
        }

        // ── Step 3: Fetch the virus-scan confirmation page and extract the real download URL
        try {
            val headers = mapOf(
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            )
            val pageResp = app.get(
                "https://drive.google.com/uc?export=download&id=$id",
                referer  = "https://drive.google.com/",
                headers  = headers
            )
            val finalUrl = pageResp.url
            val html     = pageResp.text

            // Redirected directly to a non-Google URL → real file
            if (!finalUrl.contains("drive.google.com") &&
                !finalUrl.contains("accounts.google.com") &&
                finalUrl.startsWith("http")) {

                callback(
                    newExtractorLink(name, "Google Drive", finalUrl, ExtractorLinkType.VIDEO) {
                        this.referer = "https://drive.google.com/"
                        this.quality = Qualities.Unknown.value
                    }
                )
                return true
            }

            // Strategy A: grab the full usercontent URL embedded in the confirmation page
            // (works regardless of HTML attribute order)
            val ucontentMatch = Regex(
                """(https://drive\.usercontent\.google\.com/download\?[^"'\s<>\\]+)"""
            ).find(html)?.groupValues?.get(1)
                ?.replace("&amp;", "&")
                ?.replace("\\u003d", "=")
                ?.replace("\\u0026", "&")

            if (ucontentMatch != null && ucontentMatch.contains("uuid=")) {

                callback(
                    newExtractorLink(name, "Google Drive", ucontentMatch, ExtractorLinkType.VIDEO) {
                        this.referer = "https://drive.google.com/"
                        this.quality = Qualities.Unknown.value
                    }
                )
                return true
            }

            // Strategy B: extract UUID value from hidden input fields (both attribute orders)
            val uuid = Regex("""name=.uuid.\s+value=.([^"'>\s]+)""").find(html)?.groupValues?.get(1)
                ?: Regex("""value=.([^"'>\s]+).\s+name=.uuid.""").find(html)?.groupValues?.get(1)
                ?: Regex("""[?&]uuid=([^&"'\s<>]+)""").find(html)?.groupValues?.get(1)

            if (uuid != null) {
                val confirmUrl = "https://drive.usercontent.google.com/download" +
                    "?id=$id&export=download&authuser=0&confirm=t&uuid=$uuid"

                callback(
                    newExtractorLink(name, "Google Drive", confirmUrl, ExtractorLinkType.VIDEO) {
                        this.referer = "https://drive.google.com/"
                        this.quality = Qualities.Unknown.value
                    }
                )
                return true
            }

        } catch (e: Exception) {

        }

        // ── Step 4: usercontent.google.com without UUID (sometimes works for smaller/shared files)
        val ucontentUrl = "https://drive.usercontent.google.com/download" +
            "?id=$id&export=download&authuser=0&confirm=t"

        callback(
            newExtractorLink(name, "Google Drive (Direct)", ucontentUrl, ExtractorLinkType.VIDEO) {
                this.referer = "https://drive.google.com/"
                this.quality = Qualities.Unknown.value
            }
        )
        return true
    }

    companion object {
        private const val TAG = "PGMEDProvider"
    }

}
