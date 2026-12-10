package com.moviro

import com.moviro.lib.remotedomains.FirebaseDomainHelper
import com.moviro.lib.anidap.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

class AnidapProvider : MainAPI() {
    private val playback = AnidapProviderPlayback()
    override var mainUrl = "https://anidap.lol"
    override var name = "Anidap"
    override var lang = "en"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    // validating every provider against its cdn is slow when most are down
    override val loadLinksTimeoutMs: Long? = 3 * 60_000L

    private val chadHost = "https://chad.anidap.lol"
    private val chadUrl = "$chadHost/rest/api"
    private val graphqlHost = "https://graphql.anidap.lol"

    // cdnx.aniwatchtv.site 403s requests without browser-style cors headers
    private fun baseHeaders(): Map<String, String> = mapOf(
        "Referer" to "$mainUrl/home",
        "Accept" to "application/json",
    )

    private fun unwrapArray(root: com.fasterxml.jackson.databind.JsonNode): com.fasterxml.jackson.databind.JsonNode {
        if (root.isArray) return root
        val d = root.path("data")
        if (d.isArray) return d
        if (d.isObject && d.path("data").isArray) return d.path("data")
        if (root.path("results").isArray) return root
        return root
    }

    override val mainPage = mainPageOf(
        "$mainUrl/api/anime/trending" to "Trending",
        "$graphqlHost/api/recent" to "Recently Added",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        mainUrl = FirebaseDomainHelper.getDomain("anidap") ?: mainUrl
        return try {
            when (request.name) {
                "Recently Added" -> recentsPage(page)
                else -> trendingPage()
            }
        } catch (_: Exception) {
            newHomePageResponse(emptyList<HomePageList>(), hasNext = false)
        }
    }

    private fun buildTrendingItem(node: com.fasterxml.jackson.databind.JsonNode): SearchResponse? {
        val id = node.path("id").asText("")
        if (id.isBlank()) return null
        val title = node.path("title").let { t ->
            t.path("userPreferred").asText("").ifBlank { null }
                ?: t.path("english").asText("").ifBlank { null }
                ?: t.path("romaji").asText("").ifBlank { null }
        } ?: return null
        val poster = node.path("image").asText("").ifBlank { null }
            ?: node.path("cover").asText("").ifBlank { null }
        return newAnimeSearchResponse(title, "$mainUrl|$id", TvType.Anime) {
            this.posterUrl = poster
            addDubStatus(dubExist = true, subExist = true)
        }
    }

    private suspend fun trendingPage(): HomePageResponse {
        val res = app.get("$mainUrl/api/anime/trending", headers = baseHeaders(), timeout = 30_000L)
        val root = parseJson<com.fasterxml.jackson.databind.JsonNode>(res.text)
        var results = root.path("data").path("data").path("results")
        if (!results.isArray || results.size() == 0) results = root.path("data").path("results")
        if (!results.isArray || results.size() == 0) results = root.path("results")
        val list = if (results.isArray) {
            results.mapNotNull { buildTrendingItem(it) }
        } else emptyList()
        return newHomePageResponse(
            listOf(HomePageList("Trending", list, isHorizontalImages = true)),
            hasNext = false
        )
    }

    private suspend fun recentsPage(page: Int): HomePageResponse {
        val res = app.get(
            "$graphqlHost/api/recent?page=$page",
            headers = mapOf("Accept" to "application/json"),
            timeout = 30_000L
        )
        val root = parseJson<com.fasterxml.jackson.databind.JsonNode>(res.text)
        val results = root.path("results")
        val list = ArrayList<SearchResponse>()
        if (results.isArray) {
            for (node in results) {
                if (node.path("isAdult").asBoolean(false)) continue
                val anilistId = node.path("anilistId").asText("")
                if (anilistId.isBlank() || anilistId == "null") continue
                val title = node.path("titleEnglish").asText("").ifBlank { null }
                    ?: node.path("titleRomaji").asText("").ifBlank { null }
                    ?: continue
                val poster = node.path("coverImage").let { c ->
                    c.path("extraLarge").asText("").ifBlank { null }
                        ?: c.path("large").asText("").ifBlank { null }
                }
                list.add(
                    newAnimeSearchResponse(title, "$mainUrl|$anilistId", TvType.Anime) {
                        this.posterUrl = poster
                        val isDub = node.path("isDub").asBoolean(false)
                        val isSub = node.path("isSub").asBoolean(false)
                        addDubStatus(dubExist = isDub, subExist = isSub)
                    }
                )
            }
        }
        val hasNext = root.path("hasNextPage").asBoolean(false)
        return newHomePageResponse(
            listOf(HomePageList("Recently Added", list, isHorizontalImages = true)),
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        mainUrl = FirebaseDomainHelper.getDomain("anidap") ?: mainUrl
        if (query.length < 2) return emptyList()
        return try {
            val encoded = java.net.URLEncoder.encode(query, "UTF-8")
            val res = app.get(
                "$mainUrl/api/anime/search?q=$encoded",
                headers = baseHeaders(),
                timeout = 30_000L
            )
            val root = parseJson<com.fasterxml.jackson.databind.JsonNode>(res.text)
            val results = root.path("results")
            if (!results.isArray) emptyList()
            else results.mapNotNull { buildTrendingItem(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        mainUrl = FirebaseDomainHelper.getDomain("anidap") ?: mainUrl
        val animeId = url.substringAfterLast("|").substringAfterLast("/").trim()
        if (animeId.isBlank()) return null

        return try {
            val detailRes = app.get(
                "$mainUrl/api/anime/$animeId",
                headers = baseHeaders(),
                timeout = 30_000L
            )
            val root = parseJson<com.fasterxml.jackson.databind.JsonNode>(detailRes.text)
            val data = root.path("data").let { if (it.isObject && it.size() > 0) it else root }

            // the detail id is the slug chad expects (e.g. one-piece-p8k27)
            val slug = data.path("id").asText("").ifBlank { animeId }
            val titles = data.path("titles")
            val titleEnglish = data.path("titleEnglish").asText("").ifBlank { null }
            val titleRomaji = data.path("titleRomaji").asText("").ifBlank { null }
            val titleJa = titles.path("ja").asText("").ifBlank { null }
            val title = titles.path("en").asText("").ifBlank { null }
                ?: titleEnglish
                ?: titleRomaji
                ?: titleJa
                ?: "Unknown"

            val cover = data.path("coverImage")
            val poster = cover.path("extraLarge").asText("").ifBlank { null }
                ?: cover.path("large").asText("").ifBlank { null }
            val banner = data.path("bannerImage").asText("").ifBlank { null }
            val plot = data.path("description").asText("").takeIf { it.isNotBlank() }
            val year = data.path("seasonYear").asInt(0).takeIf { it > 0 }
            val duration = data.path("duration").asInt(0).takeIf { it > 0 }
            val genres = data.path("genres")
                .mapNotNull { g -> g.path("name").asText("").takeIf { it.isNotBlank() } }
            val format = data.path("format").asText(data.path("type").asText("")).uppercase()

            data class Ep(
                val number: Int,
                val name: String?,
                val thumb: String?,
                val description: String?,
                val isFiller: Boolean,
                val hasSub: Boolean?,
                val hasDub: Boolean?,
            )

            val episodes: List<Ep>? = try {
                val epsRes = cfAppGet(
                    "$chadUrl/episodes?id=$slug",
                    headers = mapOf("Referer" to "$mainUrl/", "Accept" to "application/json")
                )
                if (epsRes.code == 200) {
                    val epsRoot = parseJson<com.fasterxml.jackson.databind.JsonNode>(epsRes.text)
                    val arr = unwrapArray(epsRoot)
                    if (arr.isArray) arr.mapNotNull { e ->
                        val num = e.path("number").asInt(-1)
                        if (num < 1) null else Ep(
                            number = num,
                            name = e.path("titles").let { t ->
                                t.path("en").asText("").ifBlank { null }
                                    ?: t.path("x-jat").asText("").ifBlank { null }
                                    ?: t.path("ja").asText("").ifBlank { null }
                            },
                            thumb = e.path("img").asText("").ifBlank { null },
                            description = e.path("description").asText("").takeIf { it.isNotBlank() },
                            isFiller = e.path("isFiller").asBoolean(false),
                            hasSub = if (e.has("hasSub")) e.path("hasSub").asBoolean() else null,
                            hasDub = if (e.has("hasDub")) e.path("hasDub").asBoolean() else null,
                        )
                    } else null
                } else null
            } catch (_: Exception) {
                null
            }

            // sub/dub flags can be missing per episode, ep1 servers covers those
            var ep1HasSub: Boolean? = null
            var ep1HasDub: Boolean? = null
            if (episodes == null || episodes.any { it.hasSub == null || it.hasDub == null }) {
                try {
                    val serversRes = cfAppGet(
                        "$chadUrl/servers?id=$slug&epNum=1",
                        headers = mapOf("Referer" to "$mainUrl/", "Accept" to "application/json")
                    )
                    if (serversRes.code == 200) {
                        val sRoot = parseJson<com.fasterxml.jackson.databind.JsonNode>(serversRes.text)
                        ep1HasSub = sRoot.path("subProviders").size() > 0
                        ep1HasDub = sRoot.path("dubProviders").size() > 0
                    }
                } catch (_: Exception) {}
            }

            val totalEps = episodes?.maxOfOrNull { it.number }
                ?: data.path("episodeCount").asInt(0).takeIf { it > 0 }
                ?: data.path("episodes").asInt(0).takeIf { it > 0 }
                ?: 0

            val epByNumber = episodes?.associateBy { it.number } ?: emptyMap()

            fun episodeList(dub: Boolean): List<Episode> {
                val numbers: List<Int> = if (episodes != null) {
                    episodes.map { it.number }.filter { n ->
                        val e = epByNumber[n]
                        if (e == null) true
                        else if (dub) e.hasDub ?: (ep1HasDub ?: false)
                        else e.hasSub ?: (ep1HasSub ?: true)
                    }
                } else if (totalEps > 0) {
                    val anyEps = if (dub) ep1HasDub ?: false else ep1HasSub ?: true
                    if (anyEps) (1..totalEps).toList() else emptyList()
                } else emptyList()

                return numbers.map { n ->
                    val info = epByNumber[n]
                    val filler = if (info?.isFiller == true) " (Filler)" else ""
                    newEpisode("$mainUrl|$slug|$n|${if (dub) "dub" else "sub"}") {
                        this.name = info?.name?.let { "$it$filler" } ?: "Episode $n$filler"
                        this.episode = n
                        this.posterUrl = info?.thumb
                        this.description = info?.description
                    }
                }
            }

            val subEpisodes = episodeList(dub = false)
            val dubEpisodes = episodeList(dub = true)

            if (subEpisodes.isEmpty() && dubEpisodes.isEmpty()) {
                return newAnimeLoadResponse(title, url, TvType.Anime) {
                    this.posterUrl = poster
                    this.backgroundPosterUrl = banner
                    this.plot = plot
                    this.tags = genres
                    this.year = year
                    this.duration = duration
                }
            }

            // the app hides the sub/dub switcher on movie types, so dual audio
            // movies are typed as regular anime to keep both reachable
            val tvType = when {
                format == "MOVIE" && dubEpisodes.isNotEmpty() -> TvType.Anime
                format == "MOVIE" -> TvType.AnimeMovie
                format == "OVA" || format == "ONA" || format == "SPECIAL" -> TvType.OVA
                else -> TvType.Anime
            }

            return newAnimeLoadResponse(title, url, tvType) {
                this.posterUrl = poster
                this.backgroundPosterUrl = banner
                this.plot = plot
                this.tags = genres
                this.year = year
                this.duration = duration
                if (subEpisodes.isNotEmpty()) addEpisodes(DubStatus.Subbed, subEpisodes)
                if (dubEpisodes.isNotEmpty()) addEpisodes(DubStatus.Dubbed, dubEpisodes)
            }
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@AnidapProvider.mainUrl
            name = this@AnidapProvider.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
