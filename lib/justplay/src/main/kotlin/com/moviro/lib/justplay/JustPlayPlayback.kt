package com.moviro.lib.justplay

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@JsonIgnoreProperties(ignoreUnknown = true)
data class PlayLinkData(
    val id: Int? = null,
    val imdbId: String? = null,
    val type: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val title: String? = null,
    val orgTitle: String? = null,
    val year: Int? = null,
    val showYear: Int? = null,
    val isMovie: Boolean = false
) {

    val matchYear: Int?
        get() = if (season != null) (showYear ?: year) else year
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class PlayTmdbData(
    val id: Int? = null,
    val type: String? = null
)

data class HomeRow(
    val id: String,
    val label: String,
    val sub: String,
    val data: String
)





class JustPlayPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    companion object {
        const val KEY_DL_ONLY = "JUSTPLAY_DL_ONLY"
        const val KEY_STREAM_ONLY = "JUSTPLAY_STREAM_ONLY"
        const val KEY_CONCURRENCY = "JUSTPLAY_CONCURRENCY"
        const val KEY_LIVE_SPORTS = "JUSTPLAY_LIVE_SPORTS"
        const val KEY_LIVE_SPORTS_TOP = "JUSTPLAY_LIVE_SPORTS_TOP"
        const val KEY_ROW_ORDER = "JUSTPLAY_ROW_ORDER"
        const val KEY_ROW_HIDDEN = "JUSTPLAY_ROW_HIDDEN"
        const val LIVE_ROW = "live_sports"
        const val LINKS_PER_SOURCE = 40

        const val SITE_BUDGET_MS = 90_000L

        const val FIRST_RELEASE_MS = 2_500L
        const val RELEASE_BEAT_MS = 1_000L

        fun widenClient() {
            try {
                val dispatcher = app.baseClient.dispatcher
                if (dispatcher.maxRequestsPerHost < 40) dispatcher.maxRequestsPerHost = 40
                if (dispatcher.maxRequests < 200) dispatcher.maxRequests = 200
            } catch (_: Exception) {}
        }

        fun siteEnabled(id: String): Boolean = try {
            CloudStreamApp.getKey<Boolean>("JUSTPLAY_SITE_$id") ?: true
        } catch (_: Exception) {
            true
        }

        data class SiteRow(val id: String, val label: String, val sub: String)

        val sites = listOf(
            SiteRow("netnaija", "NetNaija", "Direct mp4 streams"),
            SiteRow("vegamovies", "VegaMovies", "Dual audio movies and series"),
            SiteRow("hdhub4u", "HDHub4u", "Movies and series"),
            SiteRow("4khdhub", "4KHDHub", "UHD movies and packs"),
            SiteRow("themoviesflix", "TheMoviesFlix", "Movies and web series"),
            SiteRow("multimovies", "Multimovies", "Streaming servers"),
            SiteRow("movies4u", "Movies4u", "Movies and series"),
            SiteRow("moviesdrive", "MoviesDrive", "Movies and series up to 4K"),
            SiteRow("hindmoviez", "HindMoviez", "Hindi movies and series"),
            SiteRow("netmirror", "NetMirror", "Netflix, Hotstar and Prime Video mirrors"),
            SiteRow("hicine", "HiCine", "Dual audio movies and series"),
            SiteRow("movy", "Movy", "Multi language streams"),
            SiteRow("movielinkbd", "MovieLinkBD", "Movies and series download servers"),
            SiteRow("play4u", "Play4u", "Multi language movies and series")
        )

        val tmdbRows = listOf(
            "/trending/all/day" to "Trending Now",
            "/movie/popular" to "Popular Movies",
            "/tv/popular" to "Popular TV Shows",
            "/movie/top_rated" to "Top Rated Movies",
            "/tv/top_rated" to "Top Rated TV Shows",
            "/discover/tv&with_networks=213" to "Netflix",
            "/discover/tv&with_networks=1024" to "Amazon Prime",
            "/discover/movie&with_origin_country=IN&sort_by=popularity.desc" to "Indian Movies",
            "/discover/tv&with_original_language=ko&sort_by=popularity.desc" to "Korean Shows"
        )

        val homeRows = buildList {
            tmdbRows.forEach { (path, label) -> add(HomeRow("tmdb:$path", label, "TMDB", path)) }
            PlayDiscovery.genreRows.forEach { (id, label) ->
                add(HomeRow("genre:$id", label, "Genre mix", PlayDiscovery.genreData(id)))
            }
            PlayDiscovery.languageRows.forEach { row ->
                add(HomeRow("lang:${row.code}", row.label, "Language", PlayDiscovery.languageData(row)))
            }
        }

        fun downloadOnlyEnabled(): Boolean = try {
            CloudStreamApp.getKey<Boolean>(KEY_DL_ONLY) ?: false
        } catch (_: Exception) {
            false
        }

        fun streamOnlyEnabled(): Boolean = try {
            CloudStreamApp.getKey<Boolean>(KEY_STREAM_ONLY) ?: true
        } catch (_: Exception) {
            true
        }

        fun siteConcurrency(): Int = try {
            (CloudStreamApp.getKey<Int>(KEY_CONCURRENCY) ?: 15).coerceIn(6, 40)
        } catch (_: Exception) {
            15
        }

        fun setConcurrency(value: Int) {
            try {
                CloudStreamApp.setKey(KEY_CONCURRENCY, value.coerceIn(6, 40))
            } catch (_: Exception) {}
        }

        fun liveSportsEnabled(): Boolean = try {
            CloudStreamApp.getKey<Boolean>(KEY_LIVE_SPORTS) ?: false
        } catch (_: Exception) {
            false
        }

        fun liveSportsOnTop(): Boolean = try {
            CloudStreamApp.getKey<Boolean>(KEY_LIVE_SPORTS_TOP) ?: false
        } catch (_: Exception) {
            false
        }

        fun setLiveSports(on: Boolean) {
            try {
                CloudStreamApp.setKey(KEY_LIVE_SPORTS, on)
            } catch (_: Exception) {}
        }

        fun setLiveSportsTop(onTop: Boolean) {
            try {
                CloudStreamApp.setKey(KEY_LIVE_SPORTS_TOP, onTop)
            } catch (_: Exception) {}
        }

        fun homeRowOrder(): List<String> = try {
            CloudStreamApp.getKey<String>(KEY_ROW_ORDER)
                ?.split(",")
                ?.filter { it.isNotBlank() }
                .orEmpty()
        } catch (_: Exception) {
            emptyList()
        }

        fun hiddenHomeRows(): Set<String> = try {
            CloudStreamApp.getKey<String>(KEY_ROW_HIDDEN)
                ?.split(",")
                ?.filter { it.isNotBlank() }
                ?.toSet()
                .orEmpty()
        } catch (_: Exception) {
            emptySet()
        }

        fun setHomeRows(order: List<String>, hidden: Set<String>) {
            try {
                CloudStreamApp.setKey(KEY_ROW_ORDER, order.joinToString(","))
                CloudStreamApp.setKey(KEY_ROW_HIDDEN, hidden.joinToString(","))
            } catch (_: Exception) {}
        }

        // rows the user never reordered keep their shipped position, rows added
        // in a later update land after everything the order already knows
        fun orderedHomeRows(): List<HomeRow> {
            val saved = homeRowOrder()
            val hidden = hiddenHomeRows()
            return homeRows
                .filter { it.id !in hidden }
                .sortedBy { row -> saved.indexOf(row.id).takeIf { it >= 0 } ?: saved.size }
        }

        fun setDownloadOnly(on: Boolean) {
            try {
                CloudStreamApp.setKey(KEY_DL_ONLY, on)
            } catch (_: Exception) {}
        }

        fun setStreamOnly(on: Boolean) {
            try {
                CloudStreamApp.setKey(KEY_STREAM_ONLY, on)
            } catch (_: Exception) {}
        }
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val live = try {
            parseJson<LiveLoadData>(data)
        } catch (_: Exception) {
            null
        }
        if (live?.slug != null) {
            return LiveSports.resolveLinks(live, callback)
        }

        val res = try {
            parseJson<PlayLinkData>(data)
        } catch (_: Exception) {
            return false
        }

        data class SiteEntry(
            val id: String,
            val invoke: suspend (PlayLinkData, (SubtitleFile) -> Unit, (ExtractorLink) -> Unit) -> Unit
        )

        val allSites = listOf(
            SiteEntry("netnaija") { r, s, c -> NetNaijaSite.invoke(r, s, c) },
            SiteEntry("vegamovies") { r, s, c -> VegaMoviesSite.invoke(r, s, c) },
            SiteEntry("hdhub4u") { r, s, c -> HdHub4uSite.invoke(r, s, c) },
            SiteEntry("4khdhub") { r, s, c -> FourKhdHubSite.invoke(r, s, c) },
            SiteEntry("themoviesflix") { r, s, c -> TmfSite.invoke(r, s, c) },
            SiteEntry("multimovies") { r, s, c -> MultimoviesSite.invoke(r, s, c) },
            SiteEntry("movies4u") { r, s, c -> Movies4uSite.invoke(r, s, c) },
            SiteEntry("moviesdrive") { r, s, c -> MoviesDriveSite.invoke(r, s, c) },
            SiteEntry("hindmoviez") { r, s, c -> HindMoviezSite.invoke(r, s, c) },
            SiteEntry("netmirror") { r, s, c -> NetMirrorSite.invoke(r, s, c) },
            SiteEntry("hicine") { r, s, c -> HiCineSite.invoke(r, s, c) },
            SiteEntry("movy") { r, s, c -> MovySite.invoke(r, s, c) },
            SiteEntry("movielinkbd") { r, s, c -> MoviesLinkBdSite.invoke(r, s, c) },
            SiteEntry("play4u") { r, s, c -> Play4uSite.invoke(r, s, c) }
        )

        val active = allSites.filter { siteEnabled(it.id) }
        if (active.isEmpty()) return false

        val dlOnly = downloadOnlyEnabled()
        val streamOnly = streamOnlyEnabled() || !dlOnly

        val seenUrls = ConcurrentHashMap.newKeySet<String>()
        val sourceCounts = ConcurrentHashMap<String, AtomicInteger>()

        val held = mutableListOf<ExtractorLink>()
        val heldLock = Any()

        fun release() {
            val batch = synchronized(heldLock) {
                if (held.isEmpty()) return
                val out = ArrayList(held)
                held.clear()
                out
            }
            batch.sortedWith(compareBy({ it.type == ExtractorLinkType.VIDEO }, { -it.quality }))
                .forEach(callback)
        }

        val guardedCallback: (ExtractorLink) -> Unit = label@{ link ->
            val treatAsDownload = PlaySourceFilter.isDownloadOnlyName(link.name)
            val allowed = if (treatAsDownload) dlOnly else streamOnly
            if (!allowed) return@label
            if (!seenUrls.add(link.url)) return@label
            val emitted = sourceCounts.computeIfAbsent(link.source) { AtomicInteger() }
            if (emitted.incrementAndGet() > LINKS_PER_SOURCE) return@label
            val out = if (treatAsDownload) PlaySourceFilter.taggedDownloadOnly(link) else link
            synchronized(heldLock) { held.add(out) }
        }

        coroutineScope {
            val gate = Semaphore(siteConcurrency())
            val jobs = active.map { site ->
                async(Dispatchers.IO) {
                    try {
                        withTimeoutOrNull(SITE_BUDGET_MS) {
                            gate.withPermit {
                                site.invoke(res, subtitleCallback, guardedCallback)
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
            val flusher = launch {
                delay(FIRST_RELEASE_MS)
                while (true) {
                    release()
                    delay(RELEASE_BEAT_MS)
                }
            }
            jobs.forEach { runCatching { it.await() } }
            flusher.cancel()
        }
        release()
        return true
    }

}
