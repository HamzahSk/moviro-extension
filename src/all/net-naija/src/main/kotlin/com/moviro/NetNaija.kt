package com.moviro

import com.moviro.lib.remotedomains.FirebaseDomainHelper
import com.moviro.lib.netnaija.*

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.newSubtitleFile
import android.os.Looper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class NetNaija : MainAPI() {
    private val playback = NetNaijaPlayback()
    override var mainUrl = "https://netnaija.film"
    override var name = "NetNaija"
    override var lang = "all"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA
    )

    private val apiUrl = "https://h5-api.aoneroom.com"
    private val bff = "$apiUrl/wefeed-h5api-bff"

    private val tmdbApi = "https://api.themoviedb.org/3"
    private val tmdbKey = "1865f43a0549ca50d341dd9ab8b29f49"
    private val tmdbKeyAlt = "98ae14df2b8d8f8f8136499daf79f0e0"

    private val ua = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val baseHeaders = mapOf(
        "User-Agent" to ua,
        "Accept" to "application/json",
        "Origin" to mainUrl,
        "Referer" to "$mainUrl/",
        "X-Request-Lang" to "en",
        "X-Client-Info" to """{"timezone":"Asia/Kolkata"}"""
    )

    private val moviesChannel = 1
    private val seriesChannel = 2
    private val animeChannel = 1006

    // ranking menu ids from the site's ranking-list page
    private val trendingAnimeRanking = "62133389738001440"
    private val top100AnimeRanking = "1513079728666723416"

    private val mapper: ObjectMapper = jacksonObjectMapper()

    private var jwtToken: String? = null
    private val tokenMutex = Mutex()

    private fun generateXClientToken(): String {
        val ts = System.currentTimeMillis() / 1000
        val reversed = ts.toString().reversed()
        val md5 = MessageDigest.getInstance("MD5").digest(reversed.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "$ts,$md5"
    }

    private fun extractTokenFromResponse(response: com.lagradost.nicehttp.NiceResponse): String? {
        try {
            val xUser = response.headers?.get("x-user") ?: return null
            if (xUser.isBlank()) return null
            val token = mapper.readTree(xUser)["token"]?.asText()
            if (!token.isNullOrBlank()) {
                jwtToken = token
                return token
            }
        } catch (_: Exception) {}
        return null
    }

    // rows all want a token at once, single flight on the lightest list endpoint
    private suspend fun ensureToken(): String {
        jwtToken?.let { return it }
        return tokenMutex.withLock {
            jwtToken?.let { return@withLock it }
            try {
                val headers = baseHeaders.toMutableMap()
                headers["X-Client-Token"] = generateXClientToken()
                val response = app.get("$bff/subject/trending?page=1&perPage=1", headers = headers)
                extractTokenFromResponse(response) ?: ""
            } catch (_: Exception) {
                ""
            }
        }
    }

    // play calls need the cookie, list calls need the bearer
    private suspend fun authHeaders(extra: Map<String, String> = emptyMap()): Map<String, String> {
        val token = ensureToken()
        val headers = baseHeaders.toMutableMap()
        if (token.isNotEmpty()) {
            headers["Cookie"] = "token=$token"
            headers["Authorization"] = "Bearer $token"
        } else {
            headers["X-Client-Token"] = generateXClientToken()
        }
        headers.putAll(extra)
        return headers
    }

    // one /home response holds every section and the rows load in parallel,
    // so cache it behind the mutex and share across them
    private val homeMutex = Mutex()
    private val homeCacheTtl = 10 * 60_000L

    @Volatile
    private var homeSectionsCache: Map<String, List<NetNaijaSubject>> = emptyMap()

    @Volatile
    private var homeCacheTime = 0L

    // /home sections are region targeted, build the rows from whatever it returns
    @Volatile
    private var dynamicRows: List<MainPageData> = emptyList()

    @Volatile
    private var homeRowsFuture: CompletableFuture<Unit>? = null

    private val doneFuture = CompletableFuture.completedFuture(Unit)

    private fun homeRowsFresh(): Boolean =
        homeSectionsCache.isNotEmpty() && System.currentTimeMillis() - homeCacheTime < homeCacheTtl

    @Synchronized
    private fun refreshHomeRowsAsync(): CompletableFuture<Unit> {
        if (homeRowsFresh()) return doneFuture
        homeRowsFuture?.let { return it }
        val future = CompletableFuture<Unit>()
        homeRowsFuture = future
        CoroutineScope(Dispatchers.IO).launch {
            try {
                homeSections()
            } catch (_: Exception) {} finally {
                homeRowsFuture = null
                future.complete(Unit)
            }
        }
        return future
    }

    // block briefly for the first /home on worker threads, never on the ui thread
    private fun awaitHomeRows() {
        if (homeRowsFresh()) return
        try {
            refreshHomeRowsAsync().get(4000, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {}
    }

    private fun buildDynamicRows(byTitle: Map<String, List<NetNaijaSubject>>): List<MainPageData> {
        val used = HashSet<String>()
        val rows = ArrayList<MainPageData>(byTitle.size)
        byTitle.forEach { (rawTitle, _) ->
            val display = cleanSectionTitle(rawTitle).ifBlank { rawTitle }
            if (used.add(display.lowercase())) {
                rows.add(MainPageData(name = display, data = "home:$rawTitle"))
            }
        }
        return rows
    }

    private suspend fun homeSections(): Map<String, List<NetNaijaSubject>> {
        if (homeRowsFresh()) return homeSectionsCache
        return homeMutex.withLock {
            if (homeRowsFresh()) return@withLock homeSectionsCache
            val sections = try {
                val response = app.get("$bff/home", headers = authHeaders())
                extractTokenFromResponse(response)
                parseJson<NetNaijaHomeResponse>(response.text).data?.operatingList.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val byTitle = LinkedHashMap<String, List<NetNaijaSubject>>()
            sections.forEach { section ->
                val subjects = section.subjects.orEmpty()
                    .filter { !it.title.isNullOrBlank() && !it.detailPath.isNullOrBlank() }
                if (subjects.isNotEmpty()) {
                    byTitle[section.title ?: return@forEach] = subjects
                }
            }
            if (byTitle.isNotEmpty()) {
                homeSectionsCache = byTitle
                homeCacheTime = System.currentTimeMillis()
                val rows = buildDynamicRows(byTitle)
                // keep the old list when unchanged so row indexes stay stable for pagination
                if (rows.map { it.data } != dynamicRows.map { it.data }) {
                    dynamicRows = rows
                }
            }
            byTitle
        }
    }

    fun warmUp() {
        refreshHomeRowsAsync()
    }

    private val staticMainPage = mainPageOf(
        "trending" to "Trending Now",
        "filter:$moviesChannel:Latest" to "Latest Movies",
        "filter:$seriesChannel:Latest" to "Latest Series",
        "filter:$animeChannel:Hottest" to "Anime",
        "filter:$animeChannel:Latest" to "Latest Anime",
        "rank:$trendingAnimeRanking" to "Trending Anime",
        "rank:$top100AnimeRanking" to "Top 100 Anime",
    )

    override val mainPage: List<MainPageData>
        get() {
            if (Looper.myLooper() === Looper.getMainLooper()) {
                refreshHomeRowsAsync()
            } else {
                awaitHomeRows()
            }
            val used = HashSet<String>()
            staticMainPage.forEach { used.add(it.name.lowercase()) }
            val rows = ArrayList<MainPageData>(staticMainPage.size + dynamicRows.size)
            rows.add(staticMainPage.first())
            dynamicRows.forEach { row ->
                if (used.add(row.name.lowercase())) rows.add(row)
            }
            rows.addAll(staticMainPage.drop(1))
            return rows
        }

    // the site decorates section titles with emoji and symbols
    private fun cleanSectionTitle(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N} &+\\[\\]().'-]"), "").trim()

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        mainUrl = FirebaseDomainHelper.getDomain("netnaija") ?: mainUrl
        val key = request.data
        return try {
            when {
                key == "trending" -> {
                    val response = app.get("$bff/subject/trending?page=$page&perPage=24", headers = authHeaders())
                    extractTokenFromResponse(response)
                    val data = parseJson<NetNaijaTrendingResponse>(response.text).data
                    val items = data?.subjectList.orEmpty().mapNotNull { it.toSearchResponse() }
                    newHomePageResponse(request.name, items, hasNext = data?.pager?.hasMore == true)
                }

                key.startsWith("filter:") -> {
                    val parts = key.split(":")
                    val channelId = parts.getOrNull(1)?.toIntOrNull() ?: return newHomePageResponse(request.name, emptyList(), hasNext = false)
                    val sort = parts.getOrNull(2) ?: "Hottest"
                    val body = """{"page":$page,"perPage":24,"channelId":$channelId,"sort":"$sort"}"""
                    val response = app.post(
                        "$bff/subject/filter",
                        headers = authHeaders(mapOf("Content-Type" to "application/json")),
                        requestBody = body.toRequestBody("application/json".toMediaType())
                    )
                    extractTokenFromResponse(response)
                    val data = parseJson<NetNaijaListResponse>(response.text).data
                    val items = data?.items.orEmpty().mapNotNull { it.toSearchResponse() }
                    newHomePageResponse(request.name, items, hasNext = data?.pager?.hasMore == true)
                }

                key.startsWith("rank:") -> {
                    val listId = key.removePrefix("rank:")
                    val response = app.get("$bff/ranking-list/content?id=$listId&page=$page&perPage=24", headers = authHeaders())
                    extractTokenFromResponse(response)
                    val data = parseJson<NetNaijaRankingResponse>(response.text).data
                    val items = data?.subjectList.orEmpty().mapNotNull { it.toSearchResponse() }
                    newHomePageResponse(request.name, items, hasNext = data?.pager?.hasMore == true)
                }

                key.startsWith("home:") -> {
                    // curated site sections carry a fixed set of items
                    if (page > 1) return newHomePageResponse(request.name, emptyList(), hasNext = false)
                    val rawTitle = key.removePrefix("home:")
                    val items = homeSections()[rawTitle].orEmpty().mapNotNull { it.toSearchResponse() }
                    newHomePageResponse(request.name, items, hasNext = false)
                }

                else -> newHomePageResponse(request.name, emptyList(), hasNext = false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            newHomePageResponse(request.name, emptyList(), hasNext = false)
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        mainUrl = FirebaseDomainHelper.getDomain("netnaija") ?: mainUrl
        if (query.isBlank()) return emptyList()
        // the search api needs the bearer from the token bootstrap, the rendered
        // page only backs it up for when that call gets refused
        apiSearch(query)?.let { return it }
        return try {
            val html = app.get(
                "$mainUrl/search-result?keyword=${URLEncoder.encode(query, "UTF-8")}",
                headers = mapOf("User-Agent" to ua)
            ).text
            parseSearchPage(html)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun apiSearch(query: String): List<SearchResponse>? {
        return try {
            val response = app.post(
                "$bff/subject/search",
                json = mapOf("keyword" to query, "page" to 1, "perPage" to 20),
                headers = authHeaders()
            )
            val parsed = parseJson<NetNaijaListResponse>(response.text)
            parsed.data?.items?.mapNotNull { it.toSearchResponse() }
        } catch (_: Exception) {
            null
        }
    }

    private val nuxtDataRegex = Regex(
        """<script[^>]*id="__NUXT_DATA__"[^>]*>(.*?)</script>""",
        RegexOption.DOT_MATCHES_ALL
    )

    private fun parseSearchPage(html: String): List<SearchResponse> {
        val match = nuxtDataRegex.find(html) ?: return emptyList()
        val root = try {
            mapper.readTree(match.groupValues[1])
        } catch (_: Exception) {
            return emptyList()
        }
        if (root !is ArrayNode) return emptyList()
        for (i in 0 until root.size()) {
            val node = root.get(i)
            if (node is ObjectNode && node.has("items") && node.has("pager") && node.get("items").isNumber) {
                val resolved = resolveNuxtNode(root, node.get("items").asInt(), 0) as? List<*> ?: continue
                return resolved.mapNotNull { entry ->
                    try {
                        mapper.convertValue(entry, NetNaijaSubject::class.java).toSearchResponse()
                    } catch (_: Exception) {
                        null
                    }
                }
            }
        }
        return emptyList()
    }

    // nuxt flattens the page state into one array of indexes, resolve one level at a time
    private fun resolveNuxtNode(arr: ArrayNode, idx: Int, depth: Int): Any? {
        if (idx < 0 || idx >= arr.size() || depth > 8) return null
        return when (val node = arr.get(idx)) {
            is ObjectNode -> {
                val out = LinkedHashMap<String, Any?>()
                val fields = node.fields()
                while (fields.hasNext()) {
                    val field = fields.next()
                    out[field.key] = resolveNuxtValue(arr, field.value, depth)
                }
                out
            }

            is ArrayNode -> {
                val out = ArrayList<Any?>(node.size())
                for (i in 0 until node.size()) {
                    out.add(resolveNuxtValue(arr, node.get(i), depth))
                }
                out
            }

            else -> plainNuxtValue(node)
        }
    }

    private fun resolveNuxtValue(arr: ArrayNode, value: JsonNode, depth: Int): Any? =
        if (value.isNumber) resolveNuxtNode(arr, value.asInt(), depth + 1) else plainNuxtValue(value)

    private fun plainNuxtValue(node: JsonNode): Any? = when {
        node.isTextual -> node.asText()
        node.isBoolean -> node.asBoolean()
        node.isInt || node.isLong -> node.asLong()
        node.isNumber -> node.asDouble()
        else -> null
    }

    override suspend fun load(url: String): LoadResponse? {
        mainUrl = FirebaseDomainHelper.getDomain("netnaija") ?: mainUrl
        val detailPath = url.substringAfterLast("/").substringBefore("?").takeIf { it.isNotBlank() }
            ?: return null

        return try {
            val response = app.get("$bff/detail?detailPath=$detailPath", headers = authHeaders())
            extractTokenFromResponse(response)
            val data = parseJson<NetNaijaDetailResponse>(response.text).data ?: return null
            val subject = data.subject ?: return null
            val title = subject.title ?: return null

            val poster = subject.cover?.url
            val plot = subject.description?.takeIf { it.isNotBlank() }
            val genres = subject.genre?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            val year = subject.releaseDate?.substringBefore("-")?.toIntOrNull()
            val score = subject.imdbRatingValue?.takeIf { it.isNotBlank() }
                ?.let { runCatching { Score.from10(it) }.getOrNull() }
            val runtime = subject.duration?.takeIf { it > 0 }?.let { it / 60 }
            val cast = data.stars.orEmpty().mapNotNull { staff ->
                staff.name?.let { ActorData(Actor(it, staff.avatarUrl)) }
            }.take(15)
            val trailer = subject.trailer?.videoAddress?.url?.takeIf { it.isNotBlank() }
            val recommendations = fetchRecommendations(subject.subjectId, detailPath)
            val logo = tmdbLogoUrl(title, year)

            val tvType = when (subject.subjectType) {
                1 -> TvType.Movie
                2 -> TvType.TvSeries
                else -> TvType.Movie
            }

            val seasons = data.resource?.seasons ?: emptyList()
            val dubs = subject.dubs.orEmpty().ifEmpty {
                listOf(
                    NetNaijaDub(
                        subjectId = subject.subjectId ?: "",
                        detailPath = detailPath,
                        lanName = "Original Audio",
                        lanCode = "en",
                        type = 0,
                        original = true
                    )
                )
            }

            NetNaijaSources.register(dubs.mapNotNull { sourceLabel(it) })

            if (tvType == TvType.Movie || seasons.isEmpty()) {
                // store all dub subjectIds so loadLinks can fetch each audio
                val movieData = NetNaijaEpisodeData(dubs = dubs, season = 0, episode = 0).toJson()
                return newMovieLoadResponse(title, url, tvType, movieData) {
                    this.posterUrl = poster
                    this.logoUrl = logo
                    this.plot = plot
                    this.tags = genres
                    this.year = year
                    this.score = score
                    this.duration = runtime
                    this.actors = cast
                    this.recommendations = recommendations
                    if (trailer != null) addTrailer(trailer)
                }
            } else {
                val episodes = mutableListOf<Episode>()
                seasons.forEach { season ->
                    val seasonNum = season.se ?: return@forEach
                    val maxEp = season.maxEp ?: 0
                    for (ep in 1..maxEp) {
                        val epData = NetNaijaEpisodeData(dubs = dubs, season = seasonNum, episode = ep).toJson()
                        episodes.add(newEpisode(epData) {
                            this.season = seasonNum
                            this.episode = ep
                            this.name = "Episode $ep"
                        })
                    }
                }
                return newTvSeriesLoadResponse(title, url, tvType, episodes) {
                    this.posterUrl = poster
                    this.logoUrl = logo
                    this.plot = plot
                    this.tags = genres
                    this.year = year
                    this.score = score
                    this.duration = runtime
                    this.actors = cast
                    this.recommendations = recommendations
                    if (trailer != null) addTrailer(trailer)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    // the site has no title artwork of its own, pull the official clear logo
    // from tmdb so the info page shows the real poster typography
    private suspend fun tmdbGet(path: String, params: String): JsonNode? {
        return try {
            mapper.readTree(app.get("$tmdbApi$path?api_key=$tmdbKey$params").text)
        } catch (e: Exception) {
            try {
                mapper.readTree(app.get("$tmdbApi$path?api_key=$tmdbKeyAlt$params").text)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun pickClearLogo(logos: JsonNode?): String? {
        if (logos == null || !logos.isArray || logos.size() == 0) return null
        fun urlOf(node: JsonNode): String =
            "https://image.tmdb.org/t/p/w500" + node.path("file_path").asText()

        var svgFallback: JsonNode? = null
        for (node in logos) {
            val filePath = node.path("file_path").asText("")
            if (filePath.isBlank()) continue
            if (node.path("iso_639_1").asText("").equals("en", ignoreCase = true)) {
                if (!filePath.endsWith(".svg", true)) return urlOf(node)
                if (svgFallback == null) svgFallback = node
            }
        }

        // no english artwork, take the best voted one from any language
        var best: JsonNode? = null
        var bestVotes = -1.0
        for (node in logos) {
            val filePath = node.path("file_path").asText("")
            if (filePath.isBlank() || filePath.endsWith(".svg", true)) continue
            val votes = node.path("vote_average").asDouble(0.0)
            if (votes > bestVotes) {
                bestVotes = votes
                best = node
            }
        }
        best?.let { return urlOf(it) }
        svgFallback?.let { return urlOf(it) }
        return null
    }

    private suspend fun tmdbLogoUrl(title: String, year: Int?): String? {
        return try {
            val query = URLEncoder.encode(title, "UTF-8")
            val yearParam = year?.let { "&year=$it" } ?: ""
            val search = tmdbGet("/search/multi", "&query=$query&include_adult=false$yearParam") ?: return null
            val results = search.path("results")
            if (!results.isArray) return null

            var matchType: String? = null
            var matchId = 0
            for (node in results) {
                val type = node.path("media_type").asText("")
                if (type == "movie" || type == "tv") {
                    matchType = type
                    matchId = node.path("id").asInt()
                    break
                }
            }
            if (matchType == null || matchId == 0) return null

            val detail = tmdbGet("/$matchType/$matchId", "&append_to_response=images") ?: return null
            pickClearLogo(detail.path("images").path("logos"))
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchRecommendations(subjectId: String?, detailPath: String): List<SearchResponse> {
        if (subjectId.isNullOrBlank()) return emptyList()
        return try {
            val response = app.get(
                "$bff/subject/detail-rec?subjectId=$subjectId&detailPath=$detailPath",
                headers = authHeaders()
            )
            val items = parseJson<NetNaijaListResponse>(response.text).data?.items.orEmpty()
            items.filter { it.detailPath != detailPath }.mapNotNull { it.toSearchResponse() }.take(12)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@NetNaija.mainUrl
            name = this@NetNaija.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

    private fun sourceLabel(dub: NetNaijaDub): String? {
        val lanName = dub.lanName ?: return null
        if (dub.original == true) return "Original"
        val base = lanName.substringBefore(" dub").substringBefore(" sub").trim()
        if (base.isEmpty()) return null
        val pretty = when (base.lowercase()) {
            "ptbr" -> "PT-BR"
            "esla" -> "ES-LA"
            else -> base.replaceFirstChar { it.uppercase() }
        }
        return if (dub.type == 1) "$pretty Hardsub" else "$pretty Dub"
    }

    private fun NetNaijaSubject.toSearchResponse(): SearchResponse? {
        val title = this.title ?: return null
        val path = detailPath ?: return null
        val poster = cover?.url
        val isMovie = subjectType == 1
        return if (isMovie) {
            newMovieSearchResponse(title, "$mainUrl/movieDetail/$path", TvType.Movie) {
                this.posterUrl = poster
                this.year = releaseDate?.substringBefore("-")?.toIntOrNull()
            }
        } else {
            newTvSeriesSearchResponse(title, "$mainUrl/movieDetail/$path", TvType.TvSeries) {
                this.posterUrl = poster
                this.year = releaseDate?.substringBefore("-")?.toIntOrNull()
            }
        }
    }
}
