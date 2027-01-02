package com.moviro

import android.os.Looper
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.JsonAsString
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * MovieBox (moviebox01.com; themoviebox.org now redirects to
 * officialmoviebox.com, same catalogue). Data comes from the site's own
 * h5 API at h5-api.aoneroom.com, audited live in Chromium CI
 * (scripts/moviebox-network-probe.mjs).
 *
 * Auth contract, as the web client does it: bootstrap a guest token from
 * any endpoint with an empty Authorization + X-Client-Token, read it from
 * the `x-user` response header, then send `Authorization: Bearer <token>`
 * WITHOUT X-Client-Token (sending both makes search reject the token).
 */
class MovieBox : MainAPI() {
    override var mainUrl = "https://moviebox01.com"
    private val apiBase = "https://h5-api.aoneroom.com"
    private val bff = "$apiBase/wefeed-h5api-bff"

    override var name = "MovieBox"
    override val hasMainPage = true
    override var lang = "all"
    override val hasDownloadSupport = true
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)

    // ------------------------------------------------------------------ auth

    @Volatile
    private var bearerToken: String? = null
    private val tokenMutex = Mutex()

    private fun clientTimeToken(): String {
        val ts = System.currentTimeMillis() / 1000
        val md5 = MessageDigest.getInstance("MD5")
            .digest(ts.toString().reversed().toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "$ts,$md5"
    }

    private fun captureToken(response: NiceResponse) {
        val xUser = response.headers["x-user"] ?: return
        val token = tryParseJson<Map<String, Any?>>(xUser)?.get("token")?.toString()
        if (!token.isNullOrBlank()) bearerToken = token
    }

    private suspend fun ensureToken(): String {
        bearerToken?.let { return it }
        return tokenMutex.withLock {
            bearerToken?.let { return@withLock it }
            try {
                val response = app.get(
                    "$bff/country-code",
                    headers = mapOf(
                        "Accept" to "application/json",
                        "User-Agent" to USER_AGENT,
                        "Authorization" to "",
                        "X-Client-Token" to clientTimeToken(),
                        "X-Client-Info" to "{\"timezone\":\"Asia/Jakarta\"}",
                        "X-Request-Lang" to "en",
                        "Referer" to "$mainUrl/"
                    )
                )
                captureToken(response)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            bearerToken ?: ""
        }
    }

    private suspend fun apiHeaders(referer: String = "$mainUrl/"): Map<String, String> {
        val token = ensureToken()
        val headers = mutableMapOf(
            "Accept" to "application/json",
            "User-Agent" to USER_AGENT,
            "X-Vip-Restrict" to "1",
            "X-U-Aid" to "",
            "X-Client-Info" to "{\"timezone\":\"Asia/Jakarta\"}",
            "X-No-High-Risk-Restrict" to "0",
            "X-Request-Lang" to "en",
            "Referer" to referer
        )
        if (token.isNotBlank()) {
            headers["Authorization"] = "Bearer $token"
        } else {
            headers["Authorization"] = ""
            headers["X-Client-Token"] = clientTimeToken()
        }
        return headers
    }

    private suspend fun apiGet(path: String, referer: String = "$mainUrl/"): String {
        val response = app.get("$bff$path", headers = apiHeaders(referer))
        captureToken(response)
        return response.text
    }

    private suspend fun apiPost(path: String, body: String, referer: String = "$mainUrl/"): String {
        val headers = apiHeaders(referer) + ("Content-Type" to "application/json")
        val response = app.post("$bff$path", json = JsonAsString(body), headers = headers)
        captureToken(response)
        return response.text ?: ""
    }

    // -------------------------------------------------------------- subjects

    private fun toInt(v: Any?): Int? = when (v) {
        is Int -> v
        is Long -> v.toInt()
        is Double -> v.toInt()
        is Float -> v.toInt()
        is String -> v.toIntOrNull()
        else -> null
    }

    private fun mapList(v: Any?): List<Map<String, Any?>> =
        (v as? List<*>)?.mapNotNull { it as? Map<String, Any?> }.orEmpty()

    private fun dataOf(raw: String): Map<String, Any?>? =
        tryParseJson<Map<String, Any?>>(raw)?.get("data") as? Map<String, Any?>

    /**
     * subjectType: 1 movie, 2 TV series, 6 anime/music, 7 short drama.
     * Anime is also recognised from the genre so series rows keep their type.
     */
    private fun tvTypeOf(subject: Map<String, Any?>): TvType {
        val genre = subject["genre"]?.toString().orEmpty()
        return when (toInt(subject["subjectType"])) {
            1 -> if (genre.contains("Animation", true) && genre.contains("Anime", true)) {
                TvType.Anime
            } else {
                TvType.Movie
            }
            6 -> TvType.Anime
            2, 7 -> if (genre.contains("Animation", true)) TvType.Anime else TvType.TvSeries
            else -> TvType.Movie
        }
    }

    private fun subjectToSearchResponse(s: Map<String, Any?>): SearchResponse? {
        val path = s["detailPath"]?.toString()?.ifBlank { null } ?: return null
        if (s["isPornographic"] == true) return null
        val title = s["title"]?.toString()?.ifBlank { null } ?: return null
        val cover = (s["cover"] as? Map<*, *>)?.get("url")?.toString()
        val rating = s["imdbRatingValue"]?.toString()?.toDoubleOrNull()
        val year = s["releaseDate"]?.toString()?.take(4)?.toIntOrNull()
        val url = "$mainUrl/detail/$path"
        return when (val type = tvTypeOf(s)) {
            TvType.TvSeries -> newTvSeriesSearchResponse(title, url, type) {
                posterUrl = cover
                score = Score.from10(rating)
                this.year = year
            }
            TvType.Anime -> newAnimeSearchResponse(title, url, type) {
                posterUrl = cover
                score = Score.from10(rating)
                this.year = year
            }
            else -> newMovieSearchResponse(title, url, type) {
                posterUrl = cover
                score = Score.from10(rating)
                this.year = year
            }
        }
    }

    private fun subjectsOf(data: Map<String, Any?>?): List<Map<String, Any?>> =
        mapList(data?.get("subjectList")).ifEmpty { mapList(data?.get("items")) }

    private fun hasMoreOf(data: Map<String, Any?>?): Boolean =
        ((data?.get("pager") as? Map<*, *>)?.get("hasMore") as? Boolean) == true

    // -------------------------------------------------------------- homepage

    // /home sections are region-targeted, so rows are built from whatever the
    // API returns for this user instead of a hard-coded catalogue.
    private val homeMutex = Mutex()
    private val homeCacheTtl = 10 * 60_000L

    @Volatile
    private var homeSectionsCache: Map<String, List<Map<String, Any?>>> = emptyMap()

    @Volatile
    private var homeCacheTime = 0L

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
            } catch (_: Exception) {
            } finally {
                homeRowsFuture = null
                future.complete(Unit)
            }
        }
        return future
    }

    private fun awaitHomeRows() {
        if (homeRowsFresh()) return
        try {
            refreshHomeRowsAsync().get(4000, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
        }
    }

    private suspend fun homeSections(): Map<String, List<Map<String, Any?>>> {
        if (homeRowsFresh()) return homeSectionsCache
        return homeMutex.withLock {
            if (homeRowsFresh()) return@withLock homeSectionsCache
            val operating = try {
                mapList(dataOf(apiGet("/home?host=moviebox01.com"))?.get("operatingList"))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val byTitle = LinkedHashMap<String, List<Map<String, Any?>>>()
            operating.forEach { section ->
                val title = section["title"]?.toString()?.ifBlank { null } ?: return@forEach
                val subjects = mapList(section["subjects"])
                    .filter { !it["detailPath"]?.toString().isNullOrBlank() }
                if (subjects.isNotEmpty()) byTitle[title] = subjects
            }
            if (byTitle.isNotEmpty()) {
                homeSectionsCache = byTitle
                homeCacheTime = System.currentTimeMillis()
                val used = HashSet<String>()
                val rows = byTitle.keys.mapNotNull { rawTitle ->
                    val display = cleanSectionTitle(rawTitle).ifBlank { rawTitle }
                    if (used.add(display.lowercase())) MainPageData(display, "home:$rawTitle") else null
                }
                if (rows.map { it.data } != dynamicRows.map { it.data }) dynamicRows = rows
            }
            byTitle
        }
    }

    private fun cleanSectionTitle(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N} &+\\[\\]().'-]"), "").trim()

    private val staticMainPage = mainPageOf(
        "trending" to "Most Trending",
        "filter:1:Latest" to "Latest Movies",
        "filter:2:Latest" to "Latest Series",
        "filter:1006:Hottest" to "Anime",
        "filter:7:Latest" to "Short Drama",
        "rank:872031290915189720" to "Trending",
        "rank:6528093688173053896" to "Trending Indonesia"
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

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val key = request.data
        return try {
            when {
                key == "trending" -> {
                    // subject/trending pages are 0-based on the web client
                    val data = dataOf(apiGet("/subject/trending?page=${(page - 1).coerceAtLeast(0)}&perPage=30"))
                    val items = subjectsOf(data).mapNotNull { subjectToSearchResponse(it) }
                        .distinctBy { it.url }
                    newHomePageResponse(request.name, items, hasNext = hasMoreOf(data) && items.isNotEmpty())
                }
                key.startsWith("filter:") -> {
                    val parts = key.split(":")
                    val channelId = parts.getOrNull(1)?.toIntOrNull()
                        ?: return newHomePageResponse(request.name, emptyList(), hasNext = false)
                    val sort = parts.getOrNull(2) ?: "Latest"
                    val data = dataOf(
                        apiPost(
                            "/subject/filter",
                            """{"page":$page,"perPage":24,"channelId":$channelId,"sort":"$sort"}"""
                        )
                    )
                    val items = subjectsOf(data).mapNotNull { subjectToSearchResponse(it) }
                        .distinctBy { it.url }
                    newHomePageResponse(request.name, items, hasNext = hasMoreOf(data) && items.isNotEmpty())
                }
                key.startsWith("rank:") -> {
                    val id = key.removePrefix("rank:")
                    val data = dataOf(apiGet("/ranking-list/content?id=$id&page=$page&perPage=30"))
                    val items = subjectsOf(data).mapNotNull { subjectToSearchResponse(it) }
                        .distinctBy { it.url }
                    newHomePageResponse(request.name, items, hasNext = hasMoreOf(data) && items.isNotEmpty())
                }
                key.startsWith("home:") -> {
                    if (page > 1) return newHomePageResponse(request.name, emptyList(), hasNext = false)
                    val items = homeSections()[key.removePrefix("home:")].orEmpty()
                        .mapNotNull { subjectToSearchResponse(it) }
                        .distinctBy { it.url }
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

    // ---------------------------------------------------------------- search

    override suspend fun search(query: String): List<SearchResponse> {
        if (query.isBlank()) return emptyList()
        val escaped = query.replace("\\", "\\\\").replace("\"", "\\\"")
        val results = mutableListOf<SearchResponse>()
        // Web contract: perPage 0 lets the server pick the page size.
        for (page in 1..3) {
            val data = try {
                dataOf(
                    apiPost(
                        "/subject/search",
                        """{"keyword":"$escaped","page":$page,"perPage":0,"subjectType":0}""",
                        referer = "$mainUrl/web/searchResult?keyword=$escaped"
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: break
            val items = subjectsOf(data).mapNotNull { subjectToSearchResponse(it) }
            if (items.isEmpty()) break
            results.addAll(items)
            if (!hasMoreOf(data)) break
        }
        return results.distinctBy { it.url }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    // ---------------------------------------------------------------- detail

    private fun detailPathFromUrl(url: String): String =
        url.substringBefore("?").trimEnd('/').substringAfterLast("/")

    private suspend fun fetchDetail(detailPath: String): Map<String, Any?>? =
        dataOf(apiGet("/detail?detailPath=$detailPath", referer = "$mainUrl/detail/$detailPath"))

    private suspend fun fetchRecommendations(
        subjectId: String,
        detailPath: String
    ): List<SearchResponse> {
        if (subjectId.isBlank()) return emptyList()
        return try {
            val data = dataOf(
                apiGet(
                    "/subject/detail-rec?subjectId=$subjectId&page=1&perPage=12",
                    referer = "$mainUrl/detail/$detailPath"
                )
            )
            subjectsOf(data)
                .filter { it["detailPath"]?.toString() != detailPath }
                .mapNotNull { subjectToSearchResponse(it) }
                .distinctBy { it.url }
                .take(12)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val detailPath = detailPathFromUrl(url)
        val data = fetchDetail(detailPath)
            ?: throw ErrorLoadingException("Invalid detail response")
        val subject = data["subject"] as? Map<String, Any?>
            ?: throw ErrorLoadingException("Missing subject")
        val title = subject["title"]?.toString()?.ifBlank { null }
            ?: throw ErrorLoadingException("Title not found")
        val subjectId = subject["subjectId"]?.toString().orEmpty()
        val type = tvTypeOf(subject)
        val poster = (subject["cover"] as? Map<*, *>)?.get("url")?.toString()
        val backdrop = (subject["stills"] as? Map<*, *>)?.get("url")?.toString()
        val plot = subject["description"]?.toString()?.ifBlank { null }
        val tags = subject["genre"]?.toString()?.split(",")
            ?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        val year = subject["releaseDate"]?.toString()?.take(4)?.toIntOrNull()
        val rating = subject["imdbRatingValue"]?.toString()?.toDoubleOrNull()
        val durationMin = toInt(subject["duration"])?.takeIf { it > 0 }?.div(60)
        val trailer = ((subject["trailer"] as? Map<*, *>)?.get("videoAddress") as? Map<*, *>)
            ?.get("url")?.toString()?.takeIf { it.startsWith("http") }
        val actors = mapList(data["stars"]).mapNotNull { staff ->
            val staffName = staff["name"]?.toString()?.ifBlank { null } ?: return@mapNotNull null
            ActorData(
                Actor(staffName, staff["avatarUrl"]?.toString()),
                roleString = staff["character"]?.toString()?.ifBlank { null }
            )
        }.take(20)
        val recommendations = fetchRecommendations(subjectId, detailPath)
        val seasons = mapList((data["resource"] as? Map<*, *>)?.get("seasons"))
        val isSeries = seasons.any { (toInt(it["maxEp"]) ?: 0) > 1 } ||
            (type != TvType.Movie && seasons.isNotEmpty())

        if (isSeries) {
            val episodes = mutableListOf<Episode>()
            seasons.forEach { season ->
                val seasonNo = toInt(season["se"]) ?: return@forEach
                val allEp = season["allEp"]?.toString()
                val episodeNumbers = if (!allEp.isNullOrBlank()) {
                    allEp.split(',').mapNotNull { it.trim().toIntOrNull() }
                } else {
                    (1..(toInt(season["maxEp"]) ?: 0)).toList()
                }
                episodeNumbers.forEach { ep ->
                    episodes.add(
                        newEpisode(
                            "$mainUrl/movies/$detailPath?id=$subjectId&se=$seasonNo&ep=$ep"
                        ) {
                            this.season = seasonNo
                            this.episode = ep
                            this.name = "Episode $ep"
                        }
                    )
                }
            }
            return newTvSeriesLoadResponse(title, url, type, episodes) {
                posterUrl = poster
                backgroundPosterUrl = backdrop
                this.plot = plot
                this.tags = tags
                this.year = year
                score = Score.from10(rating)
                duration = durationMin
                this.actors = actors
                this.recommendations = recommendations
                if (trailer != null) addTrailer(trailer)
            }
        }

        return newMovieLoadResponse(
            title,
            url,
            type,
            "$mainUrl/movies/$detailPath?id=$subjectId&se=0&ep=0"
        ) {
            posterUrl = poster
            backgroundPosterUrl = backdrop
            this.plot = plot
            this.tags = tags
            this.year = year
            score = Score.from10(rating)
            duration = durationMin
            this.actors = actors
            this.recommendations = recommendations
            if (trailer != null) addTrailer(trailer)
        }
    }

    // -------------------------------------------------------------- playback

    private fun qualityOf(resolution: String?): Int = when (resolution?.filter { it.isDigit() }) {
        "2160" -> Qualities.P2160.value
        "1440" -> Qualities.P1440.value
        "1080" -> Qualities.P1080.value
        "720" -> Qualities.P720.value
        "480" -> Qualities.P480.value
        "360" -> Qualities.P360.value
        "240" -> Qualities.P240.value
        else -> Qualities.Unknown.value
    }

    private fun dubLabel(dub: Map<String, Any?>): String {
        if (dub["original"] == true) return "Original"
        val lanName = dub["lanName"]?.toString().orEmpty()
        val base = lanName.substringBefore(" dub").substringBefore(" sub").trim()
        val pretty = when (base.lowercase()) {
            "ptbr" -> "PT-BR"
            "esla" -> "ES-LA"
            "" -> "Unknown"
            else -> base.replaceFirstChar { it.uppercase() }
        }
        return if (toInt(dub["type"]) == 1) "$pretty Hardsub" else "$pretty Dub"
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val detailPath = detailPathFromUrl(data)
        val subjectId = Regex("[?&]id=([^&]+)").find(data)?.groupValues?.getOrNull(1).orEmpty()
        val se = Regex("[?&]se=(\\d+)").find(data)?.groupValues?.getOrNull(1) ?: "0"
        val ep = Regex("[?&]ep=(\\d+)").find(data)?.groupValues?.getOrNull(1) ?: "0"

        val detail = try {
            fetchDetail(detailPath)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val subject = detail?.get("subject") as? Map<String, Any?>
        val dubs = mapList(subject?.get("dubs")).ifEmpty {
            listOf(
                mapOf<String, Any?>(
                    "subjectId" to subjectId.ifBlank { subject?.get("subjectId")?.toString().orEmpty() },
                    "detailPath" to detailPath,
                    "lanName" to "Original Audio",
                    "original" to true,
                    "type" to 0
                )
            )
        }

        var found = false
        var captionStream: Triple<String, String, String>? = null

        for (dub in dubs) {
            val dubId = dub["subjectId"]?.toString()?.ifBlank { null } ?: continue
            val dubPath = dub["detailPath"]?.toString()?.ifBlank { null } ?: detailPath
            val label = dubLabel(dub)
            val referer = "$mainUrl/movies/$dubPath?id=$dubId&type=/movie/detail&detailSe=$se&detailEp=$ep&lang=en"
            val playData = try {
                dataOf(
                    apiGet(
                        "/subject/play?subjectId=$dubId&se=$se&ep=$ep&detailPath=$dubPath",
                        referer = referer
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: continue
            if (playData["hasResource"] != true) continue

            // A blank-resolution, seconds-long MP4 is the locked-content
            // preview placeholder, not a playable stream.
            val streams = mapList(playData["streams"]).filter { stream ->
                stream["vipLocked"] != true &&
                    !stream["resolutions"]?.toString().isNullOrBlank()
            }
            streams.forEach { stream ->
                val streamUrl = stream["url"]?.toString()
                    ?.takeIf { it.startsWith("http") } ?: return@forEach
                val resolution = stream["resolutions"]?.toString()
                val sizeMb = stream["size"]?.toString()?.toLongOrNull()
                    ?.takeIf { it > 0 }?.div(1024 * 1024)
                callback(
                    newExtractorLink(
                        name,
                        "$label ${resolution}p" + (sizeMb?.let { " (${it}MB)" } ?: ""),
                        streamUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        quality = qualityOf(resolution)
                        this.referer = "$mainUrl/"
                    }
                )
                found = true
            }
            if (captionStream == null && streams.isNotEmpty()) {
                streams.first()["id"]?.toString()?.ifBlank { null }?.let { streamId ->
                    captionStream = Triple(streamId, dubId, dubPath)
                }
            }

            mapList(playData["dash"]).forEach { dash ->
                if (dash["vipLocked"] == true) return@forEach
                val dashUrl = dash["url"]?.toString()
                    ?.takeIf { it.startsWith("http") } ?: return@forEach
                callback(
                    newExtractorLink(name, "$label DASH", dashUrl, type = ExtractorLinkType.DASH) {
                        this.referer = "$mainUrl/"
                    }
                )
                found = true
            }

            mapList(playData["hls"]).forEach { hls ->
                if (hls["vipLocked"] == true) return@forEach
                val hlsUrl = hls["url"]?.toString()
                    ?.takeIf { it.startsWith("http") } ?: return@forEach
                val resolution = hls["resolutions"]?.toString()
                try {
                    M3u8Helper.generateM3u8(
                        "$name $label HLS ${resolution}p",
                        hlsUrl,
                        "$mainUrl/"
                    ).forEach(callback)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    callback(
                        newExtractorLink(
                            name,
                            "$label HLS ${resolution}p",
                            hlsUrl,
                            type = ExtractorLinkType.M3U8
                        ) {
                            quality = qualityOf(resolution)
                            this.referer = "$mainUrl/"
                        }
                    )
                }
                found = true
            }
        }

        captionStream?.let { (streamId, dubId, dubPath) ->
            try {
                val captionData = dataOf(
                    apiGet(
                        "/subject/caption?format=MP4&id=$streamId&subjectId=$dubId&detailPath=$dubPath",
                        referer = "$mainUrl/movies/$dubPath?id=$dubId&type=/movie/detail&detailSe=$se&detailEp=$ep&lang=en"
                    )
                )
                mapList(captionData?.get("captions")).forEach { caption ->
                    val captionUrl = caption["url"]?.toString()?.ifBlank { null }
                        ?: return@forEach
                    val lang = caption["lanName"]?.toString()
                        ?: caption["lan"]?.toString() ?: "Unknown"
                    subtitleCallback(newSubtitleFile(lang, captionUrl))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        return found
    }
}
