package com.moviro.lib.movy

import kotlinx.coroutines.delay
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson

/**
 * Movy (movy.sx) stream resolver.
 *
 * The catalog is TMDB data served by db.wecollege.net; playback is resolved through
 * api.wecollege.net. Every lane (miami, boise, ...) is a separate scraper. The lane
 * answers with a base64url payload of "mvm1" || JSON XORed with a keystream derived
 * from the short-lived seed and the TMDB id.
 */
object MovyExtractor {

    private const val API_BASE = "https://api.wecollege.net"
    private const val SITE = "https://www.movy.sx"
    private const val SITE_URL = "$SITE/"
    private const val CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    val apiHeaders = mapOf(
        "User-Agent" to CHROME_UA,
        "Origin" to SITE,
        "Referer" to SITE_URL,
        "Accept" to "application/json, text/plain, */*",
    )

    val streamHeaders = mapOf(
        "User-Agent" to "okhttp/4.12.0",
        "Origin" to SITE,
        "Referer" to SITE_URL,
    )

    // ============================== Servers ===============================

    // Original-audio lanes first, then the dubbed lanes. Order matches movy.sx.
    val VIDEASY_SERVERS = listOf(
        VideasyServer("Miami", "miami"),
        VideasyServer("Boise", "boise"),
        VideasyServer("Nashville", "nashville"),
        VideasyServer("Chicago", "chicago"),
        VideasyServer("Vegas", "vegas"),
        VideasyServer("Reno", "reno"),
        VideasyServer("Oakland", "oakland"),
        VideasyServer("Seattle", "seattle"),
        VideasyServer("Phoenix", "phoenix"),
        VideasyServer("Atlanta", "atlanta"),
        VideasyServer("Portland", "portland"),
        VideasyServer("Austin", "austin"),
        VideasyServer("Dallas", "dallas"),
        VideasyServer("Tampa", "tampa"),
        VideasyServer("Orlando", "orlando"),
        VideasyServer("Munich", "munich", language = "german", audioLabel = "German"),
        VideasyServer("Berlin", "berlin", audioLabel = "German"),
        VideasyServer("Paris", "paris", audioLabel = "French"),
        VideasyServer("Delhi", "delhi", audioLabel = "Hindi"),
        VideasyServer("Cancun", "cancun", audioLabel = "Spanish"),
    )

    val SERVER_DISPLAY_NAMES: List<String> = VIDEASY_SERVERS.map { it.displayName }

    // ============================== Resolve ===============================

    data class MovyStream(val url: String, val quality: String?)

    data class MovySubtitle(val url: String, val language: String)

    data class MovyPayload(
        val streams: List<MovyStream>,
        val subtitles: List<MovySubtitle>,
    )

    suspend fun resolve(
        server: VideasyServer,
        mediaType: String,
        tmdbId: Int,
        title: String,
        year: Int?,
        imdbId: String?,
        season: Int?,
        episode: Int?,
        totalSeasons: Int,
        germanTitle: String? = null,
    ): MovyPayload? {
        for (attempt in 0 until 5) {
        val seed = fetchSeed(tmdbId) ?: return null
        val isTv = mediaType == "tv"

        val url = buildString {
            append(API_BASE).append('/').append(server.path).append("/sources")
            append("?title=").append(doubleEncode(title))
            append("&mediaType=").append(mediaType)
            append("&year=").append(year ?: "")
            append("&totalSeasons=").append(if (isTv) totalSeasons else 0)
            append("&episodeId=").append(if (isTv) episode ?: 1 else 1)
            append("&seasonId=").append(if (isTv) season ?: 1 else 1)
            append("&tmdbId=").append(tmdbId)
            if (!imdbId.isNullOrBlank()) append("&imdbId=").append(imdbId)
            server.language?.let { append("&language=").append(it) }
            if (server.path == "berlin" && !germanTitle.isNullOrBlank()) append("&altTitle=").append(doubleEncode(germanTitle))
            append("&enc=2")
            append("&seed=").append(seed)
        }

        val response = try {
            app.get(url, headers = apiHeaders, timeout = 30L)
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            if (attempt == 0) { delay(500); continue }
            return null
        }
        if (response.code == 401 || response.code == 429) {
            if (response.code == 429 || attempt >= 2) synchronized(seedCache) { seedCache.remove(tmdbId) }
            delay(if (response.code == 429) 2500 else 250)
            continue
        }
        if (response.code != 200) return null
        val json = runCatching { MovyCipher.decrypt(response.text, seed, tmdbId.toString()) }.getOrNull()
        if (json == null) {
            if (attempt >= 1) synchronized(seedCache) { seedCache.remove(tmdbId) }
            delay(250)
            continue
        }

        val parsed = tryParseJson<VideasyDecryptedResult>(json) ?: return null

        val streams = buildList {
            parsed.playlist?.takeIf { it.isNotBlank() }?.let { add(MovyStream(it, "Auto")) }
            parsed.sources.orEmpty().forEach { source ->
                if (source.url.isNotBlank()) add(MovyStream(source.url, source.quality))
            }
            parsed.streams.orEmpty().forEach { (quality, streamUrl) ->
                if (streamUrl.isNotBlank()) add(MovyStream(streamUrl, quality))
            }
            if (isEmpty()) {
                parsed.url?.takeIf { it.isNotBlank() }?.let { add(MovyStream(it, "Auto")) }
            }
        }.distinctBy { it.url }

        val subtitles = parsed.subtitles.mapNotNull { subtitle ->
            val subUrl = subtitle.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val language = subtitle.language?.takeIf { it.isNotBlank() } ?: "Undefined"
            MovySubtitle(subUrl, language)
        }.distinctBy { it.url }

        return MovyPayload(streams, subtitles)
        }
        return null
    }

    // ================================ Seed ================================

    private data class CachedSeed(val seed: String, val expiresAt: Long)

    private val seedCache = mutableMapOf<Int, CachedSeed>()

    private suspend fun fetchSeed(mediaId: Int): String? {
        val now = System.currentTimeMillis()
        synchronized(seedCache) {
            seedCache[mediaId]?.takeIf { it.expiresAt > now }?.let { return it.seed }
        }

        val dto = runCatching {
            app.get("$API_BASE/seed?mediaId=$mediaId", headers = apiHeaders).parsedSafe<SeedDto>()
        }.getOrNull() ?: return null

        val seed = dto.seed.takeIf { it.isNotBlank() } ?: return null
        val ttl = (dto.ttlMs ?: 30_000L).coerceAtLeast(5_000L)
        synchronized(seedCache) {
            seedCache[mediaId] = CachedSeed(seed, now + ttl - 5_000L)
        }
        return seed
    }

    // ============================== Crypto ================================

    // ============================ URL helpers =============================

    private fun pctEncode(input: String): String {
        val bytes = input.toByteArray(Charsets.UTF_8)
        val out = StringBuilder(bytes.size * 3)
        for (raw in bytes) {
            val c = raw.toInt() and 0xFF
            val unreserved = (c in 0x30..0x39) || (c in 0x41..0x5A) ||
                (c in 0x61..0x7A) || c == 0x2D || c == 0x2E || c == 0x5F || c == 0x7E
            if (unreserved) {
                out.append(c.toChar())
            } else {
                out.append('%')
                out.append(HEX[(c ushr 4) and 0x0F])
                out.append(HEX[c and 0x0F])
            }
        }
        return out.toString()
    }

    // The site already double-encodes the title, and its backend expects that.
    private fun doubleEncode(input: String): String = pctEncode(pctEncode(input))

    private const val HEX = "0123456789ABCDEF"
}
