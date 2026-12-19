package com.moviro.lib.videonode

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

/** A parsed videonode player reference: `<origin>/iframe3/<host>/<id>`. */
data class VideoNodeRef(
    val origin: String,
    val host: String,
    val id: String,
    val rawUrl: String,
)

/** How an `api.php` embed URL must be resolved further. */
enum class EmbedKind { PLAYCDN, HYDRAX_ABYSS, DIRECT_HLS, SPA, UNKNOWN }

/**
 * Shared first hop for every LK21 player (p2p, cast, hydrax):
 *
 * ```
 * <videonode>/iframe3/<server>/<id>
 *   POST <videonode>/api.php  {host=<server>, id=<id>}  ->  { "embedUrl": ... }
 * ```
 *
 * P2P embeds point at playcdn.de, whose `/verify/<slug>` endpoint answers with
 * the final HLS `fileUrl`; cast embeds point at a JS player page; hydrax embeds
 * point at the abyss player handled by `lib/hydrax`. All of that branching is
 * built on the helpers here. Pure parsing helpers ([parseRef], [playCdnSlug],
 * [classifyEmbed], [qualityFromFileUrl]) avoid the network so they can be
 * unit-tested offline.
 */
object VideoNodeApi {
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36"

    private val REF_REGEX = Regex("""(?:iframe\d*|mobile|player)/([^/]+)/([^/?#]+)""")
    private val QUALITY_FILE_REGEX = Regex("""/(1080|720|480|360)\.m3u8(?:[?#]|$)""")

    /** Parse `<origin>/iframe3/<server>/<id>` (also `/mobile/<server>/<id>`). */
    fun parseRef(rawUrl: String): VideoNodeRef? {
        val cleaned = rawUrl.trim().let { if (it.startsWith("//")) "https:$it" else it }
        if (cleaned.isBlank()) return null
        val match = REF_REGEX.find(cleaned) ?: return null
        val host = match.groupValues[1].lowercase()
        val id = match.groupValues[2]
        if (host.isBlank() || id.isBlank()) return null
        val origin = originOf(cleaned) ?: "https://videonode.de"
        return VideoNodeRef(origin = origin, host = host, id = id, rawUrl = cleaned)
    }

    fun originOf(url: String): String? {
        return try {
            val uri = URI(url.trim().let { if (it.startsWith("//")) "https:$it" else it })
            val scheme = uri.scheme ?: return null
            val authority = uri.authority ?: return null
            "$scheme://$authority"
        } catch (_: Exception) {
            null
        }
    }

    /** Host part of a URL (without scheme/port), or null when unparseable. */
    fun hostOf(url: String): String? {
        return try {
            URI(url.trim()).host?.lowercase()
        } catch (_: Exception) {
            null
        }
    }

    fun classifyEmbed(embedUrl: String, refHost: String? = null): EmbedKind {
        val host = hostOf(embedUrl) ?: return EmbedKind.UNKNOWN
        return when {
            host == "playcdn.de" || host.endsWith(".playcdn.de") -> EmbedKind.PLAYCDN
            host.contains("abyssplayer") || host.contains("playhydrax") || host.contains("hydrax") ->
                EmbedKind.HYDRAX_ABYSS
            Regex("""\.m3u8(?:[?#]|$)""", RegexOption.IGNORE_CASE).containsMatchIn(embedUrl) ->
                EmbedKind.DIRECT_HLS
            refHost.equals("hydrax", ignoreCase = true) -> EmbedKind.HYDRAX_ABYSS
            else -> EmbedKind.SPA
        }
    }

    /** playcdn embed slug: last path segment, `?cb=3` cache-buster dropped. */
    fun playCdnSlug(embedUrl: String): String? {
        val path = try {
            URI(embedUrl.trim()).path ?: return null
        } catch (_: Exception) {
            return null
        }
        return path.split('/').lastOrNull { it.isNotBlank() }
    }

    /**
     * Quality encoded in an HLS variant filename (`.../480.m3u8`), or
     * [Qualities.Unknown] for master playlists and unlabelled files. LK21's
     * P2P fileUrl is a single 480p variant playlist, so the filename is the
     * only honest quality label for it — neighbouring renditions are not
     * invented.
     */
    fun qualityFromFileUrl(fileUrl: String): Int {
        val quality = QUALITY_FILE_REGEX.find(fileUrl)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return when (quality) {
            1080 -> Qualities.P1080.value
            720 -> Qualities.P720.value
            480 -> Qualities.P480.value
            360 -> Qualities.P360.value
            else -> Qualities.Unknown.value
        }
    }

    /** POST `<origin>/api.php` with host/id and return the embed URL. */
    suspend fun fetchEmbedUrl(ref: VideoNodeRef): String? {
        val text = try {
            app.post(
                "${ref.origin}/api.php",
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Referer" to ref.rawUrl,
                    "Origin" to ref.origin,
                    "X-Requested-With" to "XMLHttpRequest",
                ),
                data = mapOf("host" to ref.host, "id" to ref.id),
            ).text
        } catch (_: Exception) {
            return null
        }
        val embedUrl = try {
            JSONObject(text).optString("embedUrl").ifBlank { null }
        } catch (_: Exception) {
            null
        } ?: return null
        return embedUrl.replace("\\/", "/")
    }

    suspend fun fetchEmbedUrl(playerUrl: String): String? {
        val ref = parseRef(playerUrl) ?: return null
        return fetchEmbedUrl(ref)
    }

    /** GET `<playcdn origin>/verify/<slug>` and return its `fileUrl`. */
    suspend fun fetchPlayCdnFileUrl(embedUrl: String): String? {
        val slug = playCdnSlug(embedUrl) ?: return null
        val origin = originOf(embedUrl) ?: return null
        val text = try {
            app.get(
                "$origin/verify/${URLEncoder.encode(slug, "UTF-8")}",
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Referer" to embedUrl,
                    "X-Requested-With" to "XMLHttpRequest",
                ),
            ).text
        } catch (_: Exception) {
            return null
        }
        val fileUrl = try {
            JSONObject(text).optString("fileUrl").ifBlank { null }
        } catch (_: Exception) {
            null
        } ?: return null
        return fileUrl.replace("\\/", "/")
    }

    /**
     * Emit playable HLS links for [fileUrl]. A labelled variant playlist
     * (e.g. P2P's `/480.m3u8`) is emitted as a single correctly-labelled link;
     * a master playlist is expanded through [M3u8Helper]. Falls back to a
     * single link when playlist expansion yields nothing.
     */
    suspend fun emitHlsLinks(
        sourceName: String,
        namePrefix: String,
        fileUrl: String,
        referer: String,
        headers: Map<String, String>,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val isMaster = fileUrl.contains("master.m3u8", ignoreCase = true)
        val quality = qualityFromFileUrl(fileUrl)
        if (!isMaster && quality != Qualities.Unknown.value) {
            callback(
                newExtractorLink(sourceName, "$namePrefix ${quality}p", fileUrl, type = ExtractorLinkType.M3U8) {
                    this.quality = quality
                    this.referer = referer
                    this.headers = headers
                }
            )
            return true
        }

        val links = try {
            M3u8Helper.generateM3u8(sourceName, fileUrl, referer, headers = headers)
        } catch (_: Exception) {
            emptyList()
        }
        if (links.isNotEmpty()) {
            links.forEach { callback(it) }
            return true
        }

        callback(
            newExtractorLink(sourceName, namePrefix, fileUrl, type = ExtractorLinkType.M3U8) {
                this.quality = quality
                this.referer = referer
                this.headers = headers
            }
        )
        return true
    }
}
