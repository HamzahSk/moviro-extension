package com.moviro.lib.p2pextractor

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.moviro.lib.videonode.VideoNodeApi

/**
 * LK21 **P2P** player (the site's default, SD/480p server).
 *
 * Chain, verified against the live site:
 * ```
 * <videonode>/iframe3/p2p/<id>
 *   POST <videonode>/api.php {host=p2p, id=<id>}        -> { embedUrl: "https://playcdn.de/<slug>?cb=3" }
 *   GET  https://playcdn.de/verify/<slug>               -> { fileUrl: "https://stream.playcdn.de/playlist/<hash>/2/480.m3u8?x=1" }
 * ```
 * The returned playlist is a single 480p variant (P2P serves no higher
 * rendition), hardsubbed, so no subtitle callback fires. The signed
 * `fileUrl` must be played with the playcdn referer.
 */
object P2PResolver {
    /**
     * Resolve a videonode P2P player URL (`iframe3/p2p/<id>`) to HLS links.
     * Returns false when the player does not produce a playcdn stream, so the
     * caller can fall through to the next server.
     */
    suspend fun resolve(
        playerUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val embedUrl = VideoNodeApi.fetchEmbedUrl(playerUrl) ?: return false
        return resolveEmbed(embedUrl, "P2P", callback)
    }

    /**
     * Resolve an already-fetched playcdn embed URL. [label] is the server
     * name shown in the UI ("P2P", or the videonode server that produced the
     * embed for unknown/custom servers routed here by the provider).
     */
    suspend fun resolveEmbed(
        embedUrl: String,
        label: String = "P2P",
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        if (VideoNodeApi.hostOf(embedUrl)?.contains("playcdn.de") != true) return false
        val fileUrl = VideoNodeApi.fetchPlayCdnFileUrl(embedUrl) ?: return false
        val referer = "${VideoNodeApi.originOf(embedUrl) ?: "https://playcdn.de"}/"
        return VideoNodeApi.emitHlsLinks(
            sourceName = label,
            namePrefix = label,
            fileUrl = fileUrl,
            referer = referer,
            headers = mapOf(
                "Referer" to referer,
                "User-Agent" to VideoNodeApi.USER_AGENT,
            ),
            callback = callback,
        )
    }
}
