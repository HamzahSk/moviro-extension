package com.moviro

import com.moviro.lib.vegamovies.*

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

class VegaMovies : MainAPI() {
    private val playback = VegaMoviesPlayback()
    override var mainUrl = "https://vegamovies.lease"
    override var name = "VegaMovies"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)
    override var lang = "en"

    override var sequentialMainPage = false

    private val pageRows by lazy { VegaSites.rows() }

    override val mainPage: List<MainPageData>
        get() = pageRows.map { MainPageData(it.title, "${it.site.id}:${it.path}") }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        VegaSites.refreshDomains()
        val (siteId, path) = request.data.split(":", limit = 2).let {
            it[0] to it.getOrElse(1) { "" }
        }
        val site = VegaSites.ALL.firstOrNull { it.id == siteId } ?: return emptyPage(request.name)
        val cards = VegaSites.catalogPage(this, site, path, page)
            ?: return emptyPage(request.name)
        return newHomePageResponse(request.name, cards, hasNext = cards.isNotEmpty())
    }

    private fun emptyPage(name: String): HomePageResponse =
        newHomePageResponse(name, emptyList<SearchResponse>(), hasNext = false)

    override suspend fun search(query: String): List<SearchResponse>? {
        if (query.isBlank()) return null
        VegaSites.refreshDomains()
        val api = this
        val merged = coroutineScope {
            VegaSites.ALL.map { site ->
                async(Dispatchers.IO) { VegaSites.tsSearch(api, site, query, 1) }
            }.flatMap { it.await() }
        }
        return merged.distinctBy { it.url }.ifEmpty { null }
    }

    override suspend fun load(url: String): LoadResponse? {
        val site = VegaSites.siteOf(url) ?: return null
        // old-host urls replay on the live domain
        val liveUrl = site.knownHosts.filter { it != site.host }
            .fold(url) { u, old -> u.replace(old, site.host, ignoreCase = true) }
        val res = VegaNet.retry(attempts = 2) {
            try {
                val r = com.lagradost.cloudstream3.app.get(
                    liveUrl,
                    headers = VegaNet.browserHeaders("${site.base}/"),
                    timeout = 25L
                )
                if (r.code == 200) r.text else null
            } catch (_: Exception) {
                null
            }
        } ?: return null
        val detail = VegaSites.parseDetail(res, liveUrl) ?: return null

        val score = detail.imdbScore?.let { Score.from10(it) }

        if (detail.isSeries && (detail.seasons.isNotEmpty() || looksSeries(liveUrl, detail.title))) {
            val episodes = buildEpisodes(detail, urlSeason(liveUrl))
            if (episodes.isNotEmpty()) {
                return newTvSeriesLoadResponse(detail.title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = detail.poster
                    this.year = detail.year
                    this.plot = detail.plot
                    this.score = score
                    this.tags = detail.infoTags
                }
            }
            if (detail.movieGroups.isEmpty()) return null
        }

        val groups = detail.movieGroups.map { g ->
            VegaLinkData.VegaGroup(g.label, g.links.map { it.second })
        }
        if (groups.isEmpty()) return null
        return newMovieLoadResponse(detail.title, url, TvType.Movie, VegaLinkData(groups).toJson()) {
            this.posterUrl = detail.poster
            this.year = detail.year
            this.plot = detail.plot
            this.score = score
            this.tags = detail.infoTags
        }
    }

    private fun looksSeries(url: String, title: String): Boolean {
        return url.contains("season", true) || VegaSites.looksLikeSeries(title)
    }

    // single season pages fall back to one block
    private fun urlSeason(url: String): Int? {
        return Regex("""(?i)season\s*-?\s*0*(\d{1,2})""").find(url)?.groupValues?.get(1)?.toIntOrNull()
    }

    // episode lists live behind the nexdrive hop
    private suspend fun buildEpisodes(
        detail: VegaSites.Detail,
        fallbackSeason: Int? = null
    ): List<com.lagradost.cloudstream3.Episode> {
        val seasons = detail.seasons.ifEmpty {
            listOf(
                VegaSites.SeasonBlock(detail.title, fallbackSeason ?: 1, detail.movieGroups.map {
                    VegaSites.QualityGroup(it.label, it.links.toMutableList())
                }.toMutableList())
            )
        }
        return coroutineScope {
            val gate = Semaphore(3)
            seasons.map { season ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val groups = season.groups.map { g ->
                            VegaLinkData.VegaGroup(g.label, g.links.map { it.second })
                        }
                        if (groups.isEmpty()) return@withPermit emptyList()

                        val probeUrl = groups.asSequence()
                            .flatMap { it.urls.asSequence() }
                            .firstOrNull()
                        val probe = probeUrl?.let {
                            kotlinx.coroutines.withTimeoutOrNull(12_000L) { VegaSources.fetchDrivePage(it) }
                        }
                        val numbers = probe?.episodes?.keys?.sorted()

                        if (numbers.isNullOrEmpty()) {
                            val data = VegaLinkData(groups, season.number, null)
                            listOf(
                                newEpisode(data.toJson()) {
                                    this.season = season.number
                                    this.episode = 1
                                    this.name = "Season ${season.number} Pack"
                                }
                            )
                        } else {
                            numbers.map { n ->
                                val data = VegaLinkData(groups, season.number, n)
                                newEpisode(data.toJson()) {
                                    this.season = season.number
                                    this.episode = n
                                    this.name = "Episode $n"
                                }
                            }
                        }
                    }
                }
            }.flatMap { it.await() }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@VegaMovies.mainUrl
            name = this@VegaMovies.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
