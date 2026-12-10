package com.moviro.lib.torrentsv1

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.CommonActivity.activity
import com.lagradost.cloudstream3.LoadResponse.Companion.addAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.addImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addTMDbId
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

const val ANILIST_URL = "https://graphql.anilist.co"
const val ANIZIP_API = "https://api.ani.zip"
const val TMDB_API = "https://api.themoviedb.org/3"
val TMDB_KEY get() = RuntimeConfig.TMDB_KEY
const val TMDB_IMG = "https://image.tmdb.org/t/p/w500"
const val TMDB_IMG_ORIG = "https://image.tmdb.org/t/p/original"

const val TORRENTIO_BASE = "https://torrentio.strem.fun"
const val TORRENTSDB_BASE = "https://torrentsdb.com"
const val TORRENTSDB_CFG = "eyJsaW1pdCI6IjMiLCJkZWJyaWRvcHRpb25zIjpbIm5vZG93bmxvYWRsaW5rcyJdfQ=="

// the old animetosho.xyz domain now bounces to the main site which dropped
// the json feeds, everything lives on the feed host now
const val ANIMETOSHO_API = "https://feed.animetosho.net"

const val BROWSER_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

val ANILIST_HEADERS = mapOf(
    "Accept" to "application/json",
    "Content-Type" to "application/json",
    "User-Agent" to BROWSER_UA,
    "Origin" to "https://anilist.co",
    "Referer" to "https://anilist.co/"
)

val HARDCODED_TRACKERS = listOf(
    "udp://tracker.opentrackr.org:1337/announce",
    "udp://open.demonii.com:1337/announce",
    "udp://open.stealth.si:80/announce",
    "udp://exodus.desync.com:6969/announce",
    "udp://tracker.torrent.eu.org:451/announce"
)

const val KEY_ANILIST = "torrentsv1_anilist"
const val KEY_TMDB = "torrentsv1_tmdb"
const val KEY_TMDB_ON_TOP = "torrentsv1_tmdb_on_top"
const val KEY_TORRENTIO = "torrentsv1_torrentio"
const val KEY_TORRENTSDB = "torrentsv1_torrentsdb"
const val KEY_ANIMETOSHO = "torrentsv1_animetosho"
const val KEY_STREMIO_ADDONS = "torrentsv1_stremio_addons"
const val KEY_DEBRID_PROVIDER = "torrentsv1_debrid_provider"
const val KEY_DEBRID_KEY = "torrentsv1_debrid_key"

fun getSetting(key: String, default: Boolean): Boolean =
    try { CloudStreamApp.getKey(key) ?: default } catch (_: Throwable) { default }

fun setSetting(key: String, value: Boolean) {
    try { CloudStreamApp.setKey(key, value) } catch (_: Throwable) {}
}

fun getStringSetting(key: String): String =
    try { CloudStreamApp.getKey<String>(key) ?: "" } catch (_: Throwable) { "" }

fun setStringSetting(key: String, value: String) {
    try { CloudStreamApp.setKey(key, value) } catch (_: Throwable) {}
}

fun getStremioAddons(): List<StremioAddon> {
    val raw = try { CloudStreamApp.getKey<String>(KEY_STREMIO_ADDONS) } catch (_: Throwable) { null } ?: return emptyList()
    return raw.lines().filter { it.isNotBlank() }.mapNotNull { line ->
        val parts = line.split("|", limit = 3)
        if (parts.size >= 2) StremioAddon(parts[0], parts[1], if (parts.size > 2) parts[2] else "HTTPS")
        else null
    }
}

fun saveStremioAddons(addons: List<StremioAddon>) {
    val raw = if (addons.isEmpty()) "" else addons.joinToString("\n") { "${it.name}|${it.url}|${it.type}" }
    try { CloudStreamApp.setKey(KEY_STREMIO_ADDONS, raw) } catch (_: Throwable) {}
}

data class StremioAddon(val name: String, val url: String, val type: String)

fun buildMagnet(
    infoHash: String?, fileIdx: Int?, sourceTrackers: List<String>?, displayName: String? = null
): String? {
    if (infoHash.isNullOrBlank()) return null
    val trackers = LinkedHashSet<String>()
    sourceTrackers?.forEach { src ->
        val t = if (src.startsWith("tracker:", true)) src.substringAfter("tracker:").trim() else src
        if (t.isNotBlank()) trackers.add(t)
    }
    HARDCODED_TRACKERS.forEach { trackers.add(it) }
    val sb = StringBuilder("magnet:?xt=urn:btih:").append(infoHash)
    sb.append("&dn=").append(URLEncoder.encode(displayName ?: infoHash, "UTF-8"))
    if (fileIdx != null) sb.append("&index=").append(fileIdx)
    trackers.forEach { sb.append("&tr=").append(URLEncoder.encode(it, "UTF-8")) }
    return sb.toString()
}

fun getQualityFromString(title: String?): Int {
    if (title.isNullOrBlank()) return Qualities.Unknown.value
    val lower = title.lowercase()
    return when {
        lower.contains("4k") || lower.contains("2160") -> 2160
        lower.contains("1080") -> 1080
        lower.contains("720") -> 720
        lower.contains("480") -> 480
        else -> Qualities.Unknown.value
    }
}

fun getSeedersFromTitle(title: String?): Int? {
    if (title.isNullOrBlank()) return null
    return Regex("[\uD83D\uDC64\uD83D\uDC65]\\s*(\\d+)").find(title)?.groupValues?.get(1)?.toIntOrNull()
}

fun simplifyTitle(title: String?): String {
    if (title.isNullOrBlank()) return ""
    return title.replace(Regex("[\uD83D\uDC64\uD83D\uDC65\u2699\uFE0F\uD83D\uDCBE]"), " ")
        .replace(Regex("\\s+"), " ").trim()
}

// anilist rate limits hard, so identical queries share one in flight request
// and every answer is reused for a short while instead of hammering the api
val anilistCache = mutableMapOf<String, Pair<String, Long>>()
const val ANILIST_CACHE_TTL = 10 * 60 * 1000L
val anilistLocks = mutableMapOf<String, Mutex>()

suspend fun anilistQuery(query: String, variables: Map<String, Any?>): String {
    val cacheKey = "$query|${variables.toJson()}"
    val now = System.currentTimeMillis()
    anilistCache[cacheKey]?.let { (cached, time) ->
        if (now - time < ANILIST_CACHE_TTL) return cached
    }

    val lock = synchronized(anilistLocks) { anilistLocks.getOrPut(cacheKey) { Mutex() } }
    if (lock.isLocked) {
        repeat(50) {
            delay(100)
            anilistCache[cacheKey]?.let { (cached, time) ->
                if (now - time < ANILIST_CACHE_TTL) return cached
            }
        }
    }
    anilistCache[cacheKey]?.let { (cached, time) ->
        if (now - time < ANILIST_CACHE_TTL) return cached
    }

    val requestBody = mapOf("query" to query, "variables" to variables)
        .toJson().toRequestBody("application/json".toMediaTypeOrNull())
    try {
        val text = app.post(
            ANILIST_URL, headers = ANILIST_HEADERS, requestBody = requestBody, timeout = 15L
        ).text
        if (text.isNotBlank() && !text.contains("\"errors\"")) {
            if (anilistCache.size > 200) anilistCache.clear()
            anilistCache[cacheKey] = text to now
            return text
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
    }

    // a stale answer beats no answer when the api hiccups
    anilistCache[cacheKey]?.let { (cached, _) -> return cached }
    throw Exception("AniList query failed")
}

suspend fun tmdbGet(path: String): String {
    val sep = if (path.contains("?")) "&" else "?"
    return app.get("$TMDB_API$path${sep}api_key=$TMDB_KEY").text
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class StremioStreamResponse(val streams: List<StremioStream>? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class StremioSubtitleResponse(val subtitles: List<StremioSubtitle>? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class StremioSubtitle(val url: String? = null, val lang: String? = null, val id: String? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class StremioStream(
    val name: String? = null, val title: String? = null, val description: String? = null,
    val url: String? = null, val infoHash: String? = null, val fileIdx: Int? = null,
    val sources: List<String>? = null, val behaviorHints: StremioBehaviorHints? = null
)
@JsonIgnoreProperties(ignoreUnknown = true)
data class StremioBehaviorHints(
    val proxyHeaders: StremioProxyHeaders? = null, val headers: Map<String, String>? = null
)
@JsonIgnoreProperties(ignoreUnknown = true)
data class StremioProxyHeaders(val request: StremioRequest? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class StremioRequest(
    val Referer: String? = null, val Origin: String? = null,
    @JsonProperty("User-Agent") val userAgent: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true) data class AniListResponse(val data: AniListData? = null)
@JsonIgnoreProperties(ignoreUnknown = true) data class AniListData(val Page: AniListPage? = null, val Media: AniListMedia? = null)
@JsonIgnoreProperties(ignoreUnknown = true) data class AniListPage(val media: List<AniListMedia>? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class AniListMedia(
    val id: Int? = null, val title: AniListTitle? = null,
    val coverImage: AniListCover? = null, val bannerImage: String? = null,
    val description: String? = null, val episodes: Int? = null,
    val seasonYear: Int? = null, val averageScore: Int? = null,
    val genres: List<String>? = null, val format: String? = null, val status: String? = null,
    val nextAiringEpisode: AniListNextAiring? = null
)
@JsonIgnoreProperties(ignoreUnknown = true)
data class AniListNextAiring(val episode: Int? = null)
@JsonIgnoreProperties(ignoreUnknown = true) data class AniListTitle(val english: String? = null, val romaji: String? = null)
@JsonIgnoreProperties(ignoreUnknown = true) data class AniListCover(val extraLarge: String? = null, val large: String? = null)

@JsonIgnoreProperties(ignoreUnknown = true) data class TmdbResponse(val results: List<TmdbItem>? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class TmdbItem(
    val id: Int? = null, val title: String? = null, val name: String? = null,
    val poster_path: String? = null, val backdrop_path: String? = null,
    val overview: String? = null, val release_date: String? = null,
    val first_air_date: String? = null, val vote_average: Double? = null,
    val media_type: String? = null
)
@JsonIgnoreProperties(ignoreUnknown = true)
data class TmdbDetail(
    val id: Int? = null, val title: String? = null, val name: String? = null,
    val poster_path: String? = null, val backdrop_path: String? = null,
    val overview: String? = null, val release_date: String? = null,
    val first_air_date: String? = null, val vote_average: Double? = null,
    val genres: List<TmdbGenre>? = null, val seasons: List<TmdbSeason>? = null
)
@JsonIgnoreProperties(ignoreUnknown = true) data class TmdbGenre(val name: String? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class TmdbSeason(val season_number: Int? = null, val name: String? = null, val episode_count: Int? = null)
@JsonIgnoreProperties(ignoreUnknown = true) data class TmdbExternalIds(val imdb_id: String? = null)

@JsonIgnoreProperties(ignoreUnknown = true) data class AniZipResponse(val mappings: AniZipMappings? = null, val episodes: Map<String, AniZipEpisode>? = null)
@JsonIgnoreProperties(ignoreUnknown = true) data class AniZipMappings(val mal_id: Int? = null, val kitsu_id: Int? = null, val imdb_id: String? = null)
@JsonIgnoreProperties(ignoreUnknown = true) data class AniZipEpisode(val anidbEid: Int? = null, val title: Map<String, String>? = null, val image: String? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AnimetoshoEpisodeResponse(val data: AnimetoshoEpisodeData? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class AnimetoshoEpisodeData(val releases: List<AnimetoshoRelease>? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class AnimetoshoListResponse(val data: List<AnimetoshoRelease>? = null)
@JsonIgnoreProperties(ignoreUnknown = true)
data class AnimetoshoRelease(
    val title: String? = null, val magnet: String? = null,
    val seeders: Int? = null, val size_bytes: Long? = null, val is_batch: Boolean? = null
)

data class LinkData(
    val source: String, val anilistId: Int? = null, val malId: Int? = null,
    val kitsuId: Int? = null, val imdbId: String? = null, val tmdbId: Int? = null,
    val title: String, val jpTitle: String? = null, val episode: Int,
    val season: Int? = null, val year: Int? = null, val format: String? = null
)

val ANILIST_HOMEPAGE = """
    query (${'$'}page: Int, ${'$'}perPage: Int, ${'$'}sort: [MediaSort], ${'$'}genreIn: [String], ${'$'}format: MediaFormat) {
        Page(page: ${'$'}page, perPage: ${'$'}perPage) {
            media(type: ANIME, sort: ${'$'}sort, genre_in: ${'$'}genreIn, format: ${'$'}format) {
                id title { romaji english } coverImage { large extraLarge }
                episodes seasonYear averageScore genres format status
            }
        }
    }
""".trimIndent()

val ANILIST_SEARCH = """
    query (${'$'}search: String, ${'$'}page: Int, ${'$'}perPage: Int) {
        Page(page: ${'$'}page, perPage: ${'$'}perPage) {
            media(type: ANIME, search: ${'$'}search, sort: POPULARITY_DESC) {
                id title { romaji english } coverImage { large extraLarge }
                episodes seasonYear averageScore genres format status
            }
        }
    }
""".trimIndent()

val ANILIST_INFO = """
    query (${'$'}id: Int) {
        Media(id: ${'$'}id, type: ANIME) {
            id title { romaji english native }
            coverImage { large extraLarge } bannerImage description
            episodes seasonYear averageScore genres format status
            nextAiringEpisode { episode }
        }
    }
""".trimIndent()

// animetosho search results carry everything in the release name,
// so these patterns pull the episode number out and drop packs and batches
val batchWords = Regex(
    """batch|complete|collection|\bbox\s?set|\bvol(ume)?s?\.?\s*\d"""
)
val tildeRange = Regex("""\d\s*~\s*\d""")

// a digit pair around a dash only reads as a range when it climbs and the left
// number stands alone, "part 3 - 01" and "s2 - 12" are tags that must survive
val dashRange = Regex(
    """(?<!season )(?<!part )(?<!cour )(?<!stage )(?<!phase )(?<!series )(?<![a-z0-9])(\d{1,4})\s*-\s*(\d{1,4})"""
)

fun isBatchTitle(title: String): Boolean {
    val lower = title.lowercase()
    if (batchWords.containsMatchIn(lower)) return true
    if (tildeRange.containsMatchIn(lower)) return true
    for (m in dashRange.findAll(lower)) {
        val from = m.groupValues[1].toIntOrNull() ?: continue
        val to = m.groupValues[2].toIntOrNull() ?: continue
        if (to > from) return true
    }
    return false
}

val episodeMarkers = listOf(
    Regex("""\s-\s0*(\d{1,4})(?:v\d+)?\b"""),
    Regex("""\bep(?:isode)?\.?\s*0*(\d{1,4})\b"""),
    Regex("""\be0*(\d{1,4})\b"""),
    Regex("""\s0*(\d{1,4})\s*\[""")
)

fun episodeMatch(title: String): Pair<Int, MatchResult>? {
    if (isBatchTitle(title)) return null
    val lower = title.lowercase()
    for (marker in episodeMarkers) {
        val found = marker.findAll(lower).mapNotNull { m ->
            m.groupValues[1].toIntOrNull()?.let { it to m }
        }.toList()
        if (found.isNotEmpty() && found.map { it.first }.distinct().size == 1) return found.first()
    }
    return null
}

fun cleanForMatch(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]"), "")

// anilist writes sequels as "2nd Season" while release names say "S2", the
// compact twin of a title catches those uploads
fun compactSeasonTitle(s: String): String = s
    .replace(Regex("""(\d+)(?:st|nd|rd|th)\s+[Ss]eason"""), "S$1")
    .replace(Regex("""[Ss]eason\s+(\d+)"""), "S$1")
    .replace(":", "")

fun releaseMatchesTitle(releaseTitle: String, animeTitle: String): Boolean {
    val needle = cleanForMatch(animeTitle)
    if (needle.isBlank()) return false
    return cleanForMatch(releaseTitle).contains(needle)
}

fun titlePattern(title: String): Regex? {
    val words = title.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return null
    return words.joinToString("[^a-z0-9]*") { Regex.escape(it) }.toRegex()
}

// "One Piece - Gyojin Tou-hen - 01" is episode 1 of a re-edit, not of the show
// picked, so the episode number has to sit right behind the show name to count
fun episodeAfterShowName(releaseTitle: String, marker: MatchResult, animeTitle: String): Boolean {
    val pattern = titlePattern(animeTitle) ?: return false
    val prefix = releaseTitle.lowercase().substring(0, marker.range.first)
        .trimEnd { !it.isLetterOrDigit() }
    val match = pattern.find(prefix) ?: return false
    return match.range.last == prefix.length - 1
}





class TorrentsV1Playback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun resolve(
        data: String, isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val linkData = try { parseJson<LinkData>(data) } catch (_: Throwable) { return false }
        val isMovie = linkData.format == "MOVIE"
        val stremioId: String? = when {
            isMovie -> linkData.imdbId
            linkData.source == "anilist" && linkData.kitsuId != null -> "kitsu:${linkData.kitsuId}"
            linkData.imdbId != null -> linkData.imdbId
            else -> null
        }

        val torrentioOn = getSetting(KEY_TORRENTIO, true)
        val torrentsDbOn = getSetting(KEY_TORRENTSDB, true)
        val animetoshoOn = getSetting(KEY_ANIMETOSHO, true)
        val addons = getStremioAddons()
        val debridProvider = getStringSetting(KEY_DEBRID_PROVIDER)
        val debridKey = getStringSetting(KEY_DEBRID_KEY)
        val hasDebrid = debridProvider.isNotBlank() && debridKey.isNotBlank() && debridProvider != "None"

        runAllAsync(
            { if (torrentioOn) try { invokeTorrentio(stremioId, linkData, isMovie, hasDebrid, debridProvider, debridKey, callback) } catch (_: Throwable) {} },
            { if (torrentsDbOn) try { invokeTorrentsDB(stremioId, linkData, isMovie, callback) } catch (_: Throwable) {} },
            { if (animetoshoOn && linkData.source == "anilist") try { invokeAnimetosho(linkData, callback) } catch (_: Throwable) {} },
            { try { invokeCustomStremioAddons(addons, stremioId, linkData, isMovie, subtitleCallback, callback) } catch (_: Throwable) {}}
        )
        return true
    }

    suspend fun invokeTorrentio(
        stremioId: String?, linkData: LinkData, isMovie: Boolean,
        hasDebrid: Boolean, debridProvider: String, debridKey: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val id = stremioId ?: return
        val debridParam = if (hasDebrid) "/${debridProvider.lowercase()}=$debridKey" else "/limit=4"
        val url = if (isMovie) {
            "$TORRENTIO_BASE$debridParam/stream/movie/$id.json"
        } else if (linkData.source == "anilist") {
            "$TORRENTIO_BASE$debridParam/stream/series/$id:${linkData.episode}.json"
        } else {
            "$TORRENTIO_BASE$debridParam/stream/series/$id:${linkData.season ?: 1}:${linkData.episode}.json"
        }
        if (hasDebrid) fetchStremioStreamsWithDebrid("Torrentio+", url, callback)
        else fetchStremioStreams("Torrentio", url, callback)
    }

    suspend fun invokeTorrentsDB(stremioId: String?, linkData: LinkData, isMovie: Boolean, callback: (ExtractorLink) -> Unit) {
        val id = stremioId ?: return
        val url = if (isMovie) {
            "$TORRENTSDB_BASE/$TORRENTSDB_CFG/stream/movie/$id.json"
        } else if (linkData.source == "anilist") {
            "$TORRENTSDB_BASE/$TORRENTSDB_CFG/stream/series/$id:${linkData.episode}.json"
        } else {
            "$TORRENTSDB_BASE/$TORRENTSDB_CFG/stream/series/$id:${linkData.season ?: 1}:${linkData.episode}.json"
        }
        fetchStremioStreams("TorrentsDB", url, callback)
    }

    // animetosho matches by name alone so the feed still carries batches and
    // specials, every release is checked against the show and episode picked
    fun matchesRequestedEpisode(release: AnimetoshoRelease, linkData: LinkData): Boolean {
        val title = release.title ?: return false
        val names = (listOfNotNull(linkData.jpTitle, linkData.title) +
            listOfNotNull(linkData.jpTitle, linkData.title).map { compactSeasonTitle(it) })
            .filter { it.isNotBlank() }.distinct()
        val match = episodeMatch(title)
        for (name in names) {
            if (!releaseMatchesTitle(title, name)) continue
            if (linkData.format == "MOVIE") return !isBatchTitle(title)
            if (match != null && match.first == linkData.episode &&
                episodeAfterShowName(title, match.second, name)
            ) return true
        }
        return false
    }

    suspend fun invokeAnimetosho(linkData: LinkData, callback: (ExtractorLink) -> Unit) {
        val aniZip = try {
            val resp = app.get("$ANIZIP_API/mappings?anilist_id=${linkData.anilistId}")
            if (resp.isSuccessful) parseJson<AniZipResponse>(resp.text) else null
        } catch (_: Exception) { null }

        val anidbEid = aniZip?.episodes?.get(linkData.episode.toString())?.anidbEid
        if (anidbEid != null) {
            val res = try {
                app.get("$ANIMETOSHO_API/json/v1/episodes/$anidbEid", timeout = 30L)
                    .parsedSafe<AnimetoshoEpisodeResponse>()
            } catch (_: Throwable) { null }
            // the episode feed also picks up batches and specials of the same
            // franchise, only releases that fit the picked episode get through
            val items = res?.data?.releases.orEmpty()
                .filter { !it.magnet.isNullOrBlank() && it.is_batch != true && (it.seeders ?: 0) > 0 }
                .filter { matchesRequestedEpisode(it, linkData) }
                .sortedByDescending { it.seeders ?: 0 }
            for (it in items) {
                val magnet = it.magnet ?: continue
                val title = it.title ?: continue
                val seeders = it.seeders ?: 0
                callback.invoke(
                    newExtractorLink("Animetosho", "Animetosho | $seeders | $title", magnet, ExtractorLinkType.MAGNET) {
                        this.quality = getQualityFromString(title)
                    }
                )
            }
            if (items.isNotEmpty()) return
        }

        // anidb mapping is missing for plenty of shows, a title search still
        // finds the releases as long as the episode can be read from the name
        searchAnimetoshoReleases(linkData, callback)
    }

    suspend fun searchAnimetoshoReleases(linkData: LinkData, callback: (ExtractorLink) -> Unit) {
        val searchTitles = (listOfNotNull(linkData.jpTitle, linkData.title) +
            listOfNotNull(linkData.jpTitle, linkData.title).map { compactSeasonTitle(it) })
            .filter { it.isNotBlank() }.distinct()
        for (query in searchTitles) {
            val res = try {
                app.get(
                    "$ANIMETOSHO_API/json/v1/releases?q=${URLEncoder.encode(query, "UTF-8")}",
                    headers = mapOf("User-Agent" to BROWSER_UA), timeout = 30L
                ).parsedSafe<AnimetoshoListResponse>()
            } catch (_: Throwable) { null } ?: continue

            val matches = res.data.orEmpty()
                .filter { !it.magnet.isNullOrBlank() && it.is_batch != true && (it.seeders ?: 0) > 0 }
                .filter { matchesRequestedEpisode(it, linkData) }
                .sortedByDescending { it.seeders ?: 0 }

            if (matches.isNotEmpty()) {
                for (item in matches.take(20)) {
                    val magnet = item.magnet ?: continue
                    val title = item.title ?: continue
                    val seeders = item.seeders ?: 0
                    callback.invoke(
                        newExtractorLink("Animetosho", "Animetosho | $seeders | $title", magnet, ExtractorLinkType.MAGNET) {
                            this.quality = getQualityFromString(title)
                        }
                    )
                }
                return
            }
        }
    }

    suspend fun invokeCustomStremioAddons(
        addons: List<StremioAddon>, stremioId: String?, linkData: LinkData, isMovie: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit
    ) {
        // most addons accept the IMDB ID; fall back to the kitsu: ID
        val id = linkData.imdbId ?: stremioId ?: return
        addons.amap { addon ->
            try {
                val base = addon.url.trimEnd('/').replace("/manifest.json", "")
                val resourcePath = if (isMovie) {
                    "movie/$id"
                } else {
                    "series/$id:${linkData.season ?: 1}:${linkData.episode}"
                }
                fetchStremioStreamsUniversal(addon.name, "$base/stream/$resourcePath.json", callback)
                if (addon.type.contains("SUBTITLE", ignoreCase = true)) {
                    fetchStremioSubtitles("$base/subtitles/$resourcePath.json", subtitleCallback)
                }
            } catch (_: Throwable) {}
        }
    }

    suspend fun fetchStremioSubtitles(url: String, subtitleCallback: (SubtitleFile) -> Unit) {
        val res = try { app.get(url, timeout = 30L).parsedSafe<StremioSubtitleResponse>() } catch (_: Throwable) { null } ?: return
        res.subtitles?.forEach { sub ->
            val subUrl = sub.url ?: return@forEach
            if (subUrl.isNotBlank()) {
                subtitleCallback.invoke(SubtitleFile(sub.lang ?: sub.id ?: "Subtitle", subUrl))
            }
        }
    }

    suspend fun fetchStremioStreams(sourceName: String, url: String, callback: (ExtractorLink) -> Unit) {
        val res = try { app.get(url, timeout = 200L).parsedSafe<StremioStreamResponse>() } catch (_: Throwable) { null } ?: return
        val streams = res.streams ?: return
        for (stream in streams) {
            val infoHash = stream.infoHash ?: continue
            val rawTitle = stream.title ?: stream.name ?: ""
            val seeders = getSeedersFromTitle(rawTitle)
            if (seeders == 0) continue
            val magnet = buildMagnet(infoHash, stream.fileIdx, stream.sources) ?: continue
            callback.invoke(
                newExtractorLink(sourceName, "$sourceName | ${seeders ?: "?"} | ${simplifyTitle(rawTitle)}".trim(),
                    magnet, ExtractorLinkType.MAGNET) { this.quality = getQualityFromString(rawTitle) }
            )
        }
    }

    suspend fun fetchStremioStreamsWithDebrid(sourceName: String, url: String, callback: (ExtractorLink) -> Unit) {
        val res = try { app.get(url, timeout = 200L).parsedSafe<StremioStreamResponse>() } catch (_: Throwable) { null } ?: return
        val streams = res.streams ?: return
        for (stream in streams) {
            val streamUrl = stream.url ?: continue
            val rawTitle = stream.title ?: stream.name ?: stream.description ?: ""
            callback.invoke(
                newExtractorLink(sourceName, "$sourceName | ${simplifyTitle(rawTitle)}".trim(), streamUrl, INFER_TYPE) {
                    this.quality = getQualityFromString(rawTitle)
                }
            )
        }
    }

    suspend fun fetchStremioStreamsUniversal(
        sourceName: String, url: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val res = try { app.get(url, timeout = 200L).parsedSafe<StremioStreamResponse>() } catch (_: Throwable) { null } ?: return
        val streams = res.streams ?: return
        for (stream in streams) {
            val rawTitle = stream.title ?: stream.description ?: stream.name ?: ""

            if (stream.infoHash != null && stream.infoHash.isNotBlank()) {
                val magnet = buildMagnet(stream.infoHash, stream.fileIdx, stream.sources) ?: continue
                callback.invoke(
                    newExtractorLink(sourceName, "$sourceName | ${simplifyTitle(rawTitle)}", magnet, ExtractorLinkType.MAGNET) {
                        this.quality = getQualityFromString(rawTitle)
                    }
                )
            }

            if (stream.url != null && stream.url.isNotBlank()) {
                var streamUrl = stream.url

                // some addons (e.g. notorrent) wrap the real URL in a /redirect endpoint
                if (streamUrl.contains("/redirect")) {
                    try {
                        val resp = app.get(streamUrl, allowRedirects = false)
                        val location = resp.headers?.get("location") ?: ""
                        if (location.isNotBlank()) {
                            // the redirect target may carry the m3u8 URL in a query param,
                            // e.g. https://host/vid1.php?url=/vid/movies/720p/tt123.m3u8
                            val urlParam = Regex("""[?&]url=([^&]+\.m3u8)""").find(location)?.groupValues?.get(1)
                            if (urlParam != null) {
                                val base = Regex("""(https?://[^/]+)""").find(location)?.groupValues?.get(1) ?: ""
                                streamUrl = "$base$urlParam"
                            } else {
                                streamUrl = location
                            }
                        }
                    } catch (_: Throwable) {}
                }
                val bh = stream.behaviorHints
                val headers = mutableMapOf<String, String>()
                bh?.proxyHeaders?.request?.let { req ->
                    req.Referer?.let { headers["Referer"] = it }
                    req.Origin?.let { headers["Origin"] = it }
                    req.userAgent?.let { headers["User-Agent"] = it }
                }
                bh?.headers?.forEach { (k, v) -> if (v.isNotBlank()) headers.putIfAbsent(k, v) }

                val type = if (streamUrl.contains(".m3u8") || streamUrl.contains("hls")) ExtractorLinkType.M3U8 else INFER_TYPE
                callback.invoke(
                    newExtractorLink(sourceName, "[$sourceName] ${simplifyTitle(rawTitle)}", streamUrl, type) {
                        this.quality = getQualityFromString(rawTitle)
                        if (headers.isNotEmpty()) this.headers = headers
                    }
                )
            }
        }
    }

    companion object {
        val homePageCache = mutableMapOf<String, List<AniListMedia>>()
        @Volatile var anilistDownPopupShown = false
        val downCheckLock = Mutex()
        @Volatile var lastDownCheckTime = 0L
        const val DOWN_CHECK_INTERVAL = 60_000L
    }

}
