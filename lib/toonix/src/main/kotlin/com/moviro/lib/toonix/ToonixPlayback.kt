package com.moviro.lib.toonix

import android.util.Log
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SeasonData
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URLEncoder
import java.text.Normalizer




    class HomeData(
        val sections: Map<String, List<ToonixCard>>,
        val cards: List<ToonixCard>
    )


    class CatalogCache(val path: String, val ttlMillis: Long) {
        private val fetchLock = Mutex()
        @Volatile
        var entry: Pair<Long, List<ToonixCard>>? = null

        fun fresh(): List<ToonixCard>? =
            entry?.takeIf { System.currentTimeMillis() - it.first < ttlMillis }?.second

        suspend fun load(): List<ToonixCard> {
            fresh()?.let { return it }
            return fetchLock.withLock {
                fresh()?.let { return@withLock it }
                try {
                    val (_, flight) = ToonixApi.fetchPage(ToonixApi.BASE + path, checkTitle = false)
                    val cards = ToonixApi.parseCards(flight)
                    if (cards.isNotEmpty()) {
                        entry = System.currentTimeMillis() to cards
                    }
                    cards
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d("Toonix", "catalog $path unavailable: ${e.message}")
                    emptyList()
                }
            }
        }
    }


    class NameMatch(val text: String, val words: List<String>, val compact: String, val grams: Set<String>)


class ToonixPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    companion object {
        val fetchLock = Mutex()

        // the site search drops these words before matching, scoring mirrors that
        val STOP_WORDS = setOf(
            "the", "a", "an", "of", "and", "in", "hindi", "dubbed", "dub", "movie",
            "movies", "season", "episode", "episodes", "watch", "full", "series",
            "show", "cartoon", "anime"
        )
    }

    fun qualityFromHeight(height: Int?): Int {
        val h = height ?: return Qualities.Unknown.value
        return when {
            h >= 2160 -> Qualities.P2160.value
            h >= 1440 -> Qualities.P1440.value
            h >= 1080 -> Qualities.P1080.value
            h >= 720 -> Qualities.P720.value
            h >= 480 -> Qualities.P480.value
            h >= 360 -> Qualities.P360.value
            else -> Qualities.Unknown.value
        }
    }

    // a playlist can load fine while its segments are gone, the player would
    // stall on those so every source gets a one kilobyte segment read first
    suspend fun streamAlive(playlistUrl: String, referer: String): Boolean {
        val seg = ToonixApi.firstSegmentOf(playlistUrl, referer) ?: return false
        return ToonixApi.probeRange(seg, referer) in 200..399
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val url = if (data.startsWith("http")) data else ToonixApi.BASE + data
        val (_, flight) = try {
            ToonixApi.fetchPage(url)
        } catch (e: Exception) {
            throw ErrorLoadingException("Could not open the episode page: ${e.message}")
        }
        val player = ToonixApi.parsePlayer(flight)

        val seen = mutableSetOf<String>()
        var emitted = false

        suspend fun emit(label: String, linkUrl: String, type: ExtractorLinkType, height: Int? = null, referer: String? = null) {
            if (!seen.add(linkUrl)) return
            callback(
                newExtractorLink("Toonix", label, linkUrl, type) {
                    quality = qualityFromHeight(height)
                    if (referer != null) this.headers = mapOf("Referer" to referer)
                }
            )
            emitted = true
        }

        // the player labels its servers, unknown keys still need a position
        player.servers.forEachIndexed { idx, server ->
            val name = when (server.key) {
                "ra" -> "Ani"
                "ad-hx" -> "Sora"
                else -> "Server ${idx + 1}"
            }
            if (server.embed || server.direct) {
                val src = server.versions.firstOrNull()?.src?.takeIf { it.isNotBlank() } ?: server.src
                if (src.isBlank()) return@forEachIndexed
                val isHydrax = server.direct || src.contains("/api/hydrax/")
                if (isHydrax) {
                    val quals = ToonixApi.resolveHydrax(src)
                    val probes = coroutineScope {
                        quals.map { q -> async { ToonixApi.probeRange(q.src, "$ToonixApi.BASE/") } }.awaitAll()
                    }
                    quals.forEachIndexed { i, q ->
                        if (q.src.isBlank() || probes[i] !in 200..399) return@forEachIndexed
                        val height = q.label?.removeSuffix("p")?.takeIf { it.all(Char::isDigit) }?.toIntOrNull()
                        emit(
                            if (q.label.isNullOrBlank()) name else "$name ${q.label}",
                            q.src,
                            ExtractorLinkType.VIDEO,
                            height,
                            "$ToonixApi.BASE/"
                        )
                    }
                    return@forEachIndexed
                }
                val sources = ToonixApi.resolveEmbedSources(src)
                val probes = coroutineScope {
                    sources.map { s -> async { ToonixApi.probeRange(s.url, "https://player.abyssplayer.com/") } }.awaitAll()
                }
                sources.forEachIndexed { i, s ->
                    if (s.url.isBlank() || s.status == false) return@forEachIndexed
                    if (probes[i] !in 200..399) return@forEachIndexed
                    val height = s.type?.removeSuffix("p")?.takeIf { it.all(Char::isDigit) }?.toIntOrNull()
                    emit(
                        if (s.type.isNullOrBlank()) name else "$name ${s.type}",
                        s.url,
                        ExtractorLinkType.VIDEO,
                        height,
                        "https://player.abyssplayer.com/"
                    )
                }
            } else {
                val versions = server.versions.ifEmpty { listOf(ToonixStreamVersion(src = server.src)) }
                for (version in versions) {
                    if (version.src.isBlank()) continue
                    val srcUrl = ToonixApi.absolutize(version.src, url) ?: continue
                    val tag = if (server.versions.size > 1 && !version.label.isNullOrBlank()) " ${version.label}" else ""
                    val master = ToonixApi.fetchMaster(srcUrl)
                    when {
                        master.isMaster -> {
                            val probeUrl = master.variants.firstOrNull()?.url ?: continue
                            if (!streamAlive(probeUrl, "${ToonixApi.BASE}/")) continue
                            master.variants.forEach { v ->
                                val q = if (v.height != null) "${v.height}p" else "(auto)"
                                emit("$name$tag $q", v.url, ExtractorLinkType.M3U8, v.height, "${ToonixApi.BASE}/")
                            }
                        }
                        master.isMedia -> {
                            if (!streamAlive(srcUrl, "${ToonixApi.BASE}/")) continue
                            emit("$name$tag (auto)", srcUrl, ExtractorLinkType.M3U8, null, "${ToonixApi.BASE}/")
                        }
                        else -> {}
                    }
                }
            }
        }

        player.legacySrc?.let { legacyRaw ->
            if (legacyRaw.contains("archive.org") || legacyRaw.endsWith(".mp4")) {
                emit("Legacy", legacyRaw, ExtractorLinkType.VIDEO, null, "${ToonixApi.BASE}/")
            } else {
                val master = ToonixApi.fetchMaster(legacyRaw)
                when {
                    master.isMaster -> {
                        val probeUrl = master.variants.firstOrNull()?.url ?: return@let
                        if (!streamAlive(probeUrl, legacyRaw)) return@let
                        master.variants.forEach { v ->
                            val q = if (v.height != null) "${v.height}p" else "(auto)"
                            emit("Legacy $q", v.url, ExtractorLinkType.M3U8, v.height, "${ToonixApi.BASE}/")
                        }
                    }
                    master.isMedia -> {
                        if (!streamAlive(legacyRaw, "${ToonixApi.BASE}/")) return@let
                        emit("Legacy", legacyRaw, ExtractorLinkType.M3U8, null, "${ToonixApi.BASE}/")
                    }
                    else -> {}
                }
            }
        }

        return emitted
    }

}
