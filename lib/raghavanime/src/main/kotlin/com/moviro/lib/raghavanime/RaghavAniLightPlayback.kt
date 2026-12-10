package com.moviro.lib.raghavanime

import com.moviro.lib.megaplay.MegaPlayHelper
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.api.Log
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDate
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone




object RaghavAniLightApi {

    const val TAG = "AniLight"

    const val DEFAULT_SITE = "https://anilight.live"
    const val DEFAULT_API = "https://api.anilight.live/api"

    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Safari/537.36"

    @Volatile
    var site = DEFAULT_SITE

    @Volatile
    var api = DEFAULT_API

    fun site(): String = site

    fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8")

    // the api lives on an api. subdomain of the site so both follow one stored domain
    suspend fun refreshDomain() {
        val domain = FirebaseDomainHelper.getDomain("anilight")?.removeSuffix("/") ?: return
        if (domain == site) return
        val host = domain.substringAfter("://").substringBefore('/')
        site = domain
        api = "${domain.substringBefore("://")}://api.$host/api"
        // a session minted against the old host is worthless after a domain swap
        sessionToken = null
        sessionExpiresAt = 0L
    }

    fun browserHeaders(): Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT,
        "Accept" to "application/json, text/plain, */*",
        "Accept-Language" to "en-US,en;q=0.9",
        "Referer" to "$site/"
    )

    suspend fun getJson(url: String, timeout: Long = 20L): String? {
        return try {
            val res = app.get(url, headers = browserHeaders(), timeout = timeout)
            if (res.isSuccessful) res.text else null
        } catch (e: Exception) {
            Log.d(TAG, "GET $url: ${e.message}")
            null
        }
    }

    // the site falls back to a direct verify token when the sources/session handshake is refused, every sources call carries the header the api demands
    @Volatile
    var sessionToken: String? = null
    @Volatile
    var sessionExpiresAt: Long = 0L

    suspend fun session(force: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!force && sessionToken != null && now < sessionExpiresAt - 60_000L) {
            return sessionToken
        }
        return try {
            val res = app.post(
                "$api/sources/verify",
                headers = browserHeaders(),
                json = mapOf("token" to "direct"),
                timeout = 15L
            )
            if (!res.isSuccessful) return sessionToken
            val parsed = parseJson<AniLightSession>(res.text)
            val token = parsed.sessionToken?.takeIf { it.isNotBlank() } ?: return sessionToken
            sessionToken = token
            sessionExpiresAt = parsed.expiresAt ?: (now + 24 * 60 * 60 * 1000L)
            token
        } catch (e: Exception) {
            Log.d(TAG, "session: ${e.message}")
            sessionToken
        }
    }

    suspend fun sources(id: Int, episode: Int, language: String, backup: Boolean): AniLightSources? {
        val url = "$api/sources?id=$id&episode=$episode&language=$language" +
            if (backup) "&backup=true" else ""
        for (attempt in 0..1) {
            val token = session(attempt == 1) ?: return null
            try {
                val res = app.get(
                    url,
                    headers = browserHeaders() + mapOf("x-source-session" to token),
                    timeout = 20L
                )
                if (res.code == 401 || res.code == 403) {
                    if (attempt == 0) continue
                    return null
                }
                if (res.code == 404) return null
                if (!res.isSuccessful) return null
                return parseJson<AniLightSources>(res.text)
            } catch (e: Exception) {
                Log.d(TAG, "sources: ${e.message}")
                if (attempt == 1) return null
            }
        }
        return null
    }

    // every stream token resolves through the load balancer, the cdn link behind the redirect is what the player gets
    suspend fun resolveStream(token: String): String? {
        return try {
            val res = app.get(
                "$api/lb/e/$token",
                headers = browserHeaders(),
                allowRedirects = false,
                timeout = 15L
            )
            val location = res.headers["location"]?.trim().orEmpty()
            if (location.startsWith("http")) {
                location
            } else if (res.code in 300..399) {
                "$api/lb/e/$token"
            } else {
                null
            }
        } catch (e: Exception) {
            Log.d(TAG, "lb resolve: ${e.message}")
            null
        }
    }

    // backup mirrors sometimes answer forbidden for a title the scraper never captured, the playlist is fetched up front so dead mirrors are dropped
    suspend fun hlsMaster(url: String): Pair<String, String>? {
        return try {
            val res = app.get(url, headers = browserHeaders(), timeout = 20L)
            if (!res.isSuccessful) return null
            val body = res.text
            if (!body.startsWith("#EXTM3U")) return null
            url to body
        } catch (e: Exception) {
            Log.d(TAG, "hls master: ${e.message}")
            null
        }
    }

    fun captionsUrl(token: String): String = "$api/proxy/captions?token=${urlEncode(token)}"

    suspend fun search(query: String): List<AniLightMedia> {
        val body = getJson("$api/search?q=${urlEncode(query)}&hideAdult=true") ?: return emptyList()
        return try {
            parseJson<List<AniLightMedia>>(body).filter { it.isAdult != true }
        } catch (e: Exception) {
            Log.d(TAG, "search parse: ${e.message}")
            emptyList()
        }
    }

    suspend fun animeDetail(slug: String): AniLightMedia? {
        val body = getJson("$api/anime/$slug") ?: return null
        return try {
            parseJson<AniLightMedia>(body)
        } catch (e: Exception) {
            Log.d(TAG, "detail parse: ${e.message}")
            null
        }
    }

    suspend fun watch(slug: String): AniLightWatch? {
        val body = getJson("$api/watch/$slug") ?: return null
        return try {
            parseJson<AniLightWatch>(body)
        } catch (e: Exception) {
            Log.d(TAG, "watch parse: ${e.message}")
            null
        }
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightTitles(
    val romaji: String? = null,
    val english: String? = null,
    val native: String? = null,
    val userPreferred: String? = null
) {
    fun display(): String? = english?.takeIf { it.isNotBlank() }
        ?: romaji?.takeIf { it.isNotBlank() }
        ?: userPreferred?.takeIf { it.isNotBlank() }
        ?: native?.takeIf { it.isNotBlank() }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightCover(
    val extraLarge: String? = null,
    val large: String? = null,
    val medium: String? = null
) {
    fun best(): String? = extraLarge?.takeIf { it.isNotBlank() }
        ?: large?.takeIf { it.isNotBlank() }
        ?: medium?.takeIf { it.isNotBlank() }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightMedia(
    val id: Int? = null,
    val slug: String? = null,
    val anilistId: Int? = null,
    val idMal: Int? = null,
    val title: AniLightTitles? = null,
    val coverImage: AniLightCover? = null,
    val bannerImage: String? = null,
    val description: String? = null,
    val format: String? = null,
    val status: String? = null,
    val duration: Int? = null,
    val genres: List<String>? = null,
    val averageScore: Double? = null,
    val isAdult: Boolean? = null,
    val seasonYear: Int? = null,
    val trailer: AniLightTrailer? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightTrailer(
    val id: String? = null,
    val site: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightWatch(
    val id: Int? = null,
    val episodes: List<AniLightEpisode>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightEpisode(
    val number: Int? = null,
    val title: String? = null,
    val description: String? = null,
    val img: String? = null,
    val isFiller: Boolean? = null,
    val airedAt: String? = null,
    val sub: Boolean? = null,
    val dub: Boolean? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightSources(
    val tracks: List<AniLightCaption>? = null,
    val sources: List<AniLightSourceEntry>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightCaption(
    val url: String? = null,
    val kind: String? = null,
    val lang: String? = null,
    val label: String? = null
)

// the self hosted rows carry one token per quality entry while the backup row packs every mirror token into a single list
@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightSourceEntry(
    val url: Any? = null,
    val quality: String? = null
) {
    fun tokens(): List<String> = when (val u = url) {
        is String -> if (u.isBlank()) emptyList() else listOf(u)
        is List<*> -> u.filterIsInstance<String>().filter { it.isNotBlank() }
        else -> emptyList()
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class AniLightSession(
    val sessionToken: String? = null,
    val expiresAt: Long? = null
)

data class AniLightEpisodeData(
    val animeId: Int? = null,
    val episode: Int? = null,
    val audio: String? = null
)


class RaghavAniLightPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val ref = try {
            parseJson<AniLightEpisodeData>(data)
        } catch (e: Exception) {
            Log.d("AniLight", "episode data parse: ${e.message}")
            return false
        }
        val animeId = ref.animeId ?: return false
        val episode = ref.episode ?: return false
        val language = if (ref.audio == "dub") "dub" else "sub"
        val audioLabel = if (language == "dub") "DUB" else "SUB"

        val seenSubs = mutableSetOf<String>()
        val seenLinks = mutableSetOf<String>()
        var emitted = false

        // the site's own library, one row per quality, direct mp4 files
        val own = RaghavAniLightApi.sources(animeId, episode, language, backup = false)
        own?.sources.orEmpty().forEach { entry ->
            val token = entry.tokens().firstOrNull() ?: return@forEach
            val streamUrl = RaghavAniLightApi.resolveStream(token) ?: return@forEach
            if (!seenLinks.add(streamUrl)) return@forEach
            val height = qualityHeight(entry.quality)
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = buildString {
                        append("AniLight ").append(audioLabel)
                        height?.let { append(" ${it}p") }
                    },
                    url = streamUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    height?.let { quality = it }
                }
            )
            emitted = true
        }
        own?.tracks.orEmpty().let { emitSubtitles(it, seenSubs, subtitleCallback) }

        // the megaplay scraped mirrors, hls playlists behind the same balancer
        val backup = RaghavAniLightApi.sources(animeId, episode, language, backup = true)
        backup?.sources.orEmpty().forEach { entry ->
            val tokens = entry.tokens()
            val results = coroutineScope {
                tokens.mapIndexed { index, token ->
                    async(Dispatchers.IO) {
                        val streamUrl = RaghavAniLightApi.resolveStream(token) ?: return@async null
                        val master = RaghavAniLightApi.hlsMaster(streamUrl) ?: return@async null
                        index to master
                    }
                }
            }.mapNotNull { it.await() }

            results.sortedBy { it.first }.forEach { (_, master) ->
                val variants = MegaPlayHelper.parseVariants(master.first, master.second)
                if (variants.isEmpty()) {
                    if (!seenLinks.add(master.first)) return@forEach
                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = "MegaPlay $audioLabel",
                            url = master.first,
                            type = ExtractorLinkType.M3U8
                        )
                    )
                    emitted = true
                } else {
                    variants.forEach { v ->
                        val height = v.quality ?: return@forEach
                        if (!seenLinks.add(v.url)) return@forEach
                        callback.invoke(
                            newExtractorLink(
                                source = name,
                                name = "MegaPlay $audioLabel ${height}p",
                                url = v.url,
                                type = ExtractorLinkType.M3U8
                            ) {
                                quality = height
                            }
                        )
                        emitted = true
                    }
                }
            }
        }
        backup?.tracks.orEmpty().let { emitSubtitles(it, seenSubs, subtitleCallback) }

        return emitted
    }

    // only caption rows are kept, sprite tracks cannot be played by the player
    suspend fun emitSubtitles(
        tracks: List<AniLightCaption>,
        seen: MutableSet<String>,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        tracks.forEach { track ->
            if (track.kind != null && track.kind != "captions") return@forEach
            val token = track.url?.takeIf { it.isNotBlank() } ?: return@forEach
            val rawLabel = track.label?.takeIf { it.isNotBlank() }
                ?: track.lang?.takeIf { it.isNotBlank() }
                ?: return@forEach
            val label = prettifySubtitleLabel(rawLabel)
            if (label.isBlank() || !seen.add(label.lowercase())) return@forEach
            try {
                subtitleCallback.invoke(
                    newSubtitleFile(label, RaghavAniLightApi.captionsUrl(token))
                )
            } catch (e: Exception) {
                Log.d("AniLight", "subtitle emit: ${e.message}")
            }
        }
    }

    // iso codes are expanded so the player list reads the same language on both rows
    fun prettifySubtitleLabel(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return trimmed
        if (trimmed.any { it.isWhitespace() || it.isUpperCase() }) return trimmed
        val parts = trimmed.split("-")
        val base = when (parts.first().lowercase()) {
            "ar" -> "Arabic"
            "baq" -> "Basque"
            "cat" -> "Catalan"
            "cze" -> "Czech"
            "dan" -> "Danish"
            "de" -> "German"
            "dut" -> "Dutch"
            "en" -> "English"
            "es" -> "Spanish"
            "fil" -> "Filipino"
            "fin" -> "Finnish"
            "fr" -> "French"
            "glg" -> "Galician"
            "gre" -> "Greek"
            "heb" -> "Hebrew"
            "hrv" -> "Croatian"
            "hun" -> "Hungarian"
            "id" -> "Indonesian"
            "it" -> "Italian"
            "ja" -> "Japanese"
            "ko" -> "Korean"
            "may" -> "Malay"
            "nob" -> "Norwegian"
            "pol" -> "Polish"
            "pt" -> "Portuguese"
            "ro", "rum" -> "Romanian"
            "ru" -> "Russian"
            "swe" -> "Swedish"
            "th" -> "Thai"
            "tur" -> "Turkish"
            "ukr" -> "Ukrainian"
            "vi" -> "Vietnamese"
            "zh" -> "Chinese"
            else -> return trimmed
        }
        return when (parts.getOrNull(1)) {
            null -> base
            "signs" -> "$base (Signs)"
            "sdh" -> "$base (SDH)"
            else -> "$base (${parts.drop(1).joinToString("-")})"
        }
    }

    // quality labels arrive as pixel heights like 1080p or 1036p
    fun qualityHeight(label: String?): Int? {
        val digits = label?.filter { it.isDigit() } ?: return null
        return digits.toIntOrNull()?.takeIf { it in 100..4320 }
    }

}
