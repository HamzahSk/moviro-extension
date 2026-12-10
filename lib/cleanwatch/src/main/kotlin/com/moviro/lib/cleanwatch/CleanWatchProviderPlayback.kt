package com.moviro.lib.cleanwatch

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

/**
 * CleanWatchProvider
 *
 * A Cloudstream plugin that:
 *  1. Fetches an M3U playlist from raw GitHub.
 *  2. Parses each #EXTINF entry to get the media title and stream URL.
 *  3. Scrapes TMDB for metadata (poster, overview, year) based on the title.
 *  4. Presents all media as playable Movie / TvSeries / Live entries in Cloudstream.
 */

class CleanWatchProviderPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    fun decodeStreamUrl(data: String): String =
        data.removePrefix("cw|").substringAfter("|")

    // ── Cloudstream API ───────────────────────────────────────────────────────

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val streamUrl = decodeStreamUrl(data)

        // ── HLS (.m3u8) / plain MP4 pass-through ─────────────────────────────
        if (streamUrl.endsWith(".m3u8") || streamUrl.contains(".m3u8?") ||
            streamUrl.endsWith(".mp4")  || streamUrl.contains(".mp4?")) {
            val type = if (streamUrl.contains(".m3u8")) ExtractorLinkType.M3U8
                       else ExtractorLinkType.VIDEO
            callback(
                newExtractorLink(name, "$name Direct", streamUrl, type) {
                    this.referer = mainUrl
                    this.quality = Qualities.Unknown.value
                }
            )
            return true
        }

        // ── myvidplay.com / Doodstream embed ──────────────────────────────────
        // Both use the same Doodstream infrastructure; loadExtractor handles them.
        return try {
            loadExtractor(streamUrl, mainUrl, subtitleCallback, callback)
            true
        } catch (e: Exception) {

            // Last-resort: push raw URL
            callback(
                newExtractorLink(name, "$name Direct", streamUrl, ExtractorLinkType.VIDEO) {
                    this.referer = mainUrl
                    this.quality = Qualities.Unknown.value
                }
            )
            false
        }
    }

    companion object {
        private const val TAG = "CleanWatchProvider"
    }

}
