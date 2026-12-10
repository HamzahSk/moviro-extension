package com.moviro

import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.moviro.lib.movy.SeedDto
import com.moviro.lib.movy.VideasyDecryptedResult
import com.moviro.lib.movy.VideasyServer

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
    ): MovyPayload? {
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
            append("&enc=2")
            append("&seed=").append(seed)
        }

        val encrypted = runCatching {
            app.get(url, headers = apiHeaders).text
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null

        val json = runCatching {
            decryptSources(encrypted, seed, tmdbId.toString())
        }.getOrNull() ?: return null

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

    private val MAGIC = byteArrayOf(109, 118, 109, 49) // "mvm1"

    private fun decryptSources(payload: String, seed: String, mediaId: String): String {
        val clean = payload.trim().trim('"').trim()
        val data = b64Decode(clean)
        val key = keystream(seed, mediaId.toIntOrNull() ?: 0, data.size)
        for (i in data.indices) {
            data[i] = (data[i].toInt() xor key[i].toInt()).toByte()
        }
        require(data.size >= MAGIC.size) { "Movy: short mvm1 payload" }
        for (i in MAGIC.indices) {
            require(data[i] == MAGIC[i]) { "Movy: mvm1 magic mismatch" }
        }
        return String(data, MAGIC.size, data.size - MAGIC.size, Charsets.UTF_8)
    }

    private fun initState(seed: String, mediaId: Int): KeystreamState {
        var fnv = 0x811c9dc5L.toInt()
        for (char in seed) {
            fnv = (fnv xor char.code) * 0x1000193
        }

        var n = mix(mix(fnv) xor mix(mediaId xor 0x9e3779b9L.toInt()))
        val s = IntArray(61)
        val used = BooleanArray(61)
        for (e in 0 until 8) {
            val index = mod61(n)
            n = Integer.rotateLeft(n + 0x9e3779b9L.toInt(), 7 + (7 and e))
            s[index] = n xor mix(n)
            used[index] = true
            n = mix(n + index)
        }
        return KeystreamState(s, used, mix(0xa5a5a5a5L.toInt() xor n))
    }

    private class KeystreamState(
        val s: IntArray,
        val used: BooleanArray,
        var acc: Int,
    )

    private fun keystream(seed: String, mediaId: Int, length: Int): ByteArray {
        val state = initState(seed, mediaId)
        val output = ByteArray(length)
        var counter = 0
        var index = 0

        while (index < length) {
            val slot = mod61(state.acc)
            val negIn = if (state.used[slot]) -1 else 0
            val r = state.s[slot]
            val cc = 0x9e3779b9L.toInt() * (counter + 1)
            val nn = r xor cc
            var b = (state.acc xor nn) or (state.acc and nn and negIn)
            b = Integer.rotateLeft(b + state.acc, slot and 31) xor
                Integer.rotateLeft(state.acc, (slot * 7) and 31)
            state.acc = mix(b + 0x9e3779b9L.toInt())
            state.s[slot] = state.acc
            state.used[slot] = true

            val word = state.acc
            counter++
            output[index++] = ((word) and 0xFF).toByte()
            if (index < length) output[index++] = ((word ushr 8) and 0xFF).toByte()
            if (index < length) output[index++] = ((word ushr 16) and 0xFF).toByte()
            if (index < length) output[index++] = ((word ushr 24) and 0xFF).toByte()
        }
        return output
    }

    private fun mix(value: Int): Int {
        var e = value
        e = e xor (e ushr 16)
        e *= 0x85ebca6bL.toInt()
        e = e xor (e ushr 13)
        e *= 0xc2b2ae35L.toInt()
        return e xor (e ushr 16)
    }

    private fun mod61(value: Int): Int = ((value.toLong() and 0xFFFFFFFFL) % 61).toInt()

    private fun b64Decode(text: String): ByteArray {
        val output = ByteArray(text.length * 3 / 4 + 3)
        var written = 0
        var buffer = 0
        var bits = 0

        for (char in text) {
            val value = when {
                char in 'A'..'Z' -> char.code - 65
                char in 'a'..'z' -> char.code - 97 + 26
                char in '0'..'9' -> char.code - 48 + 52
                char == '+' || char == '-' -> 62
                char == '/' || char == '_' -> 63
                else -> -1
            }
            if (value < 0) continue

            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                output[written++] = ((buffer ushr bits) and 0xFF).toByte()
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        return output.copyOf(written)
    }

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
