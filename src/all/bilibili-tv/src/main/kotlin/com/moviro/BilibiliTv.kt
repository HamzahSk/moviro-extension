package com.moviro

import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newAudioFile
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Provider Bilibili.tv (bstation) berbasis API web resmi:
 * `https://api.bilibili.tv/intl/gateway/web/`.
 *
 * Semua endpoint butuh `s_locale=id_ID&platform=web`, header Referer/Origin
 * situs, dan cookie `buvid3`/`buvid4` dari SPI bilibili.com. Cookie di-set
 * manual lewat header karena domain `api.bilibili.tv` berbeda dengan
 * `api.bilibili.com`.
 */
class BilibiliTv : MainAPI() {
    override var mainUrl = "https://www.bilibili.tv"
    override var name = "Bilibili.tv"
    override val hasMainPage = true
    override var lang = "id"
    override val hasDownloadSupport = true
    override val supportedTypes =
        setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA, TvType.Movie, TvType.TvSeries)

    override val mainPage = mainPageOf(
        "series" to "Film & Series",
        "videos" to "Rekomendasi Video",
        "anime" to "Anime",
    )

    private val apiBase = "https://api.bilibili.tv/intl/gateway/web"
    private val spiUrl = "https://api.bilibili.com/x/frontend/finger/spi"
    private val locale = "id_ID"
    private val userAgent =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private var buvid3: String? = null
    private var buvid4: String? = null

    // ---------------------------------------------------------------- session

    private suspend fun ensureSession(force: Boolean = false) {
        if (!force && buvid3 != null) return
        val body = app.get(
            spiUrl,
            headers = mapOf("User-Agent" to userAgent, "Accept" to "application/json"),
        ).text
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return
        if (json.optInt("code", -1) != 0) return
        val data = json.optJSONObject("data") ?: return
        data.str("b_3")?.let { buvid3 = it }
        data.str("b_4")?.let { buvid4 = it }
    }

    private fun requestHeaders(): Map<String, String> {
        val cookie = listOfNotNull(
            buvid3?.let { "buvid3=$it" },
            buvid4?.let { "buvid4=$it" },
        ).joinToString("; ")
        return buildMap {
            put("User-Agent", userAgent)
            put("Accept", "application/json, text/plain, */*")
            put("Accept-Language", "id-ID")
            put("Referer", "$mainUrl/id")
            // `Origin` sengaja tidak dikirim: browser Bilibili.tv tidak
            // mengirimnya pada request API dan kehadirannya bisa memicu
            // risk-control (HTTP 412 / code -352).
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }
    }

    private fun apiUrl(endpoint: String, params: Map<String, Any?>): String {
        val query = buildList {
            add("s_locale" to locale)
            add("platform" to "web")
            params.forEach { (key, value) -> if (value != null) add(key to value.toString()) }
        }.joinToString("&") { (key, value) ->
            "$key=${URLEncoder.encode(value, "UTF-8")}"
        }
        return "$apiBase/$endpoint?$query"
    }

    /**
     * GET satu endpoint API dan kembalikan objek `data`.
     *
     * `code != 0` diperlakukan sebagai error. Bila respons berupa HTML atau
     * code risk-control (403/412/429/-352), cookie buvid di-refresh sekali lalu
     * request diulang satu kali sebelum menyerah.
     */
    private suspend fun apiGet(
        endpoint: String,
        params: Map<String, Any?> = emptyMap(),
    ): JSONObject {
        ensureSession()
        var refreshed = false
        while (true) {
            val text = app.get(
                apiUrl(endpoint, params),
                headers = requestHeaders(),
                referer = "$mainUrl/id",
            ).text
            val json = runCatching { JSONObject(text) }.getOrNull()
            val code = json?.optInt("code", -1) ?: -1
            if (code == 0) return json?.optJSONObject("data") ?: JSONObject()

            val riskControl = json == null || code == -352 || code == -412 || code == -401 ||
                code == 403 || code == 412 || code == 429
            if (riskControl && !refreshed) {
                refreshed = true
                ensureSession(force = true)
                continue
            }

            val message = json?.str("message")?.takeIf { it != "0" }
            throw ErrorLoadingException(
                message ?: "Bilibili.tv mengembalikan kode $code (${endpoint})"
            )
        }
    }

    // ------------------------------------------------------------------ parse

    private fun JSONObject.str(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key)
        return value.takeIf { it.isNotBlank() && it != "null" }
    }

    private fun JSONObject.int(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return optInt(key, -1).takeIf { it >= 0 }
            ?: optString(key).toIntOrNull()
    }

    private fun JSONArray?.objects(): List<JSONObject> {
        val array = this ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private data class Card(
        val title: String,
        val cover: String?,
        val seasonId: String?,
        val aid: String?,
        val cardType: String?,
        val seasonType: String?,
        val indexShow: String?,
        val duration: String?,
    ) {
        val isOgv: Boolean get() = seasonId != null
        val url: String?
            get() = when {
                seasonId != null -> "https://www.bilibili.tv/id/play/$seasonId"
                aid != null -> "https://www.bilibili.tv/id/video/$aid"
                else -> null
            }
    }

    private fun parseCard(card: JSONObject): Card? {
        val title = card.str("title") ?: return null
        val seasonId = card.str("season_id")
        val aid = card.str("aid")
        // Item search tipe `ogv_subject` membungkus daftar musim di `seasons[]`
        // (bukan `season_id` di level atas) — tangani di `expandCard`.
        if (seasonId == null && aid == null && !card.has("seasons")) return null
        return Card(
            title = title,
            cover = card.str("cover")?.let { if (it.startsWith("//")) "https:$it" else it },
            seasonId = seasonId,
            aid = aid,
            cardType = card.str("card_type") ?: card.str("type"),
            seasonType = card.str("season_type"),
            indexShow = card.str("index_show"),
            duration = card.str("duration"),
        )
    }

    /**
     * Ubah satu item API menjadi nol/lebih [Card]. Item search jenis
     * `ogv_subject` punya bentuk `{ title, seasons: [{ season_id, cover,
     * season_type, index_show, ... }] }` sehingga setiap musim dijadikan
     * satu Card sendiri (di-dedup nanti oleh pemanggil).
     */
    private fun expandCard(card: JSONObject): List<Card> {
        val seasons = card.optJSONArray("seasons").objects()
        if (seasons.isEmpty()) return listOfNotNull(parseCard(card))

        val fallbackTitle = card.str("title")
        return seasons.mapNotNull { season ->
            val title = season.str("title") ?: fallbackTitle ?: return@mapNotNull null
            val seasonId = season.str("season_id") ?: return@mapNotNull null
            Card(
                title = title,
                cover = season.str("cover")?.let { if (it.startsWith("//")) "https:$it" else it }
                    ?: card.str("cover")?.let { if (it.startsWith("//")) "https:$it" else it },
                seasonId = seasonId,
                aid = null,
                cardType = season.str("card_type") ?: card.str("card_type") ?: card.str("type"),
                seasonType = season.str("season_type") ?: card.str("season_type"),
                indexShow = season.str("index_show") ?: card.str("index_show"),
                duration = season.str("duration") ?: card.str("duration"),
            )
        }
    }

    private fun ogvTvType(cardType: String?, seasonType: String?, indexShow: String?, default: TvType): TvType {
        val hint = "${cardType.orEmpty()} ${seasonType.orEmpty()} ${indexShow.orEmpty()}".lowercase()
        return when {
            hint.contains("anime") -> TvType.Anime
            hint.contains("movie") || hint.contains("film") -> TvType.Movie
            hint.contains("series") || hint.contains("tv") || hint.contains("drama") -> TvType.TvSeries
            else -> default
        }
    }

    private fun Card.toSearchResponse(): SearchResponse? {
        val href = url ?: return null
        if (!isOgv) {
            return newMovieSearchResponse(title, href, TvType.Movie) {
                posterUrl = cover
            }
        }
        val tvType = ogvTvType(cardType, seasonType, indexShow, TvType.Anime)
        return when (tvType) {
            TvType.Movie -> newMovieSearchResponse(title, href, TvType.Movie) {
                posterUrl = cover
            }
            TvType.TvSeries -> newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                posterUrl = cover
            }
            else -> newAnimeSearchResponse(title, href, TvType.Anime) {
                posterUrl = cover
            }
        }
    }

    private fun requestId(): String {
        val part = { (System.currentTimeMillis().toString(36) + (100..999).random()) }
        return "${part()}-${part()}"
    }

    // ------------------------------------------------------------------- home

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val items = when (request.data) {
            "anime" -> {
                val data = apiGet(
                    "v2/anime/page",
                    mapOf(
                        "page_type" to 4,
                        "pn" to page,
                        "ps" to 30,
                        "request_id" to requestId(),
                    ),
                )
                data.optJSONArray("modules").objects()
                    .flatMap { it.optJSONArray("cards").objects() }
                    .flatMap { expandCard(it) }
                    .mapNotNull { it.toSearchResponse() }
            }
            else -> {
                val data = apiGet("v2/home/recommend", mapOf("pn" to page, "ps" to 50))
                data.optJSONArray("cards").objects()
                    .mapNotNull { parseCard(it) }
                    .filter { if (request.data == "series") it.isOgv else !it.isOgv }
                    .mapNotNull { it.toSearchResponse() }
            }
        }.distinctBy { it.url }

        return newHomePageResponse(request.name, items)
    }

    // ----------------------------------------------------------------- search

    override suspend fun search(query: String): List<SearchResponse> {
        val data = apiGet(
            "v2/search_v2",
            mapOf(
                "keyword" to query,
                "highlight" to 1,
                "pn" to 1,
                "ps" to 20,
                "sort" to 0,
                "duration_type" to 0,
            ),
        )
        return data.optJSONArray("modules").objects()
            .flatMap { it.optJSONArray("items").objects() }
            .flatMap { expandCard(it) }
            .mapNotNull { it.toSearchResponse() }
            .distinctBy { it.url }
    }

    // ------------------------------------------------------------------- load

    private fun seasonIdFromUrl(url: String): String? =
        Regex("""/(?:play|media)/(\d+)""").find(url)?.groupValues?.getOrNull(1)

    private fun epIdFromUrl(url: String): String? =
        Regex("""[?&]ep_id=(\d+)""").find(url)?.groupValues?.getOrNull(1)

    private fun aidFromUrl(url: String): String? =
        Regex("""/video/(\d+)""").find(url)?.groupValues?.getOrNull(1)

    override suspend fun load(url: String): LoadResponse {
        aidFromUrl(url)?.let { return loadVideo(it, url) }
        val seasonId = seasonIdFromUrl(url)
            ?: throw ErrorLoadingException("Season ID tidak ditemukan pada $url")

        val info = apiGet("v2/ogv/play/season_info", mapOf("season_id" to seasonId))
            .optJSONObject("season")
            ?: throw ErrorLoadingException("Detail series Bilibili.tv tidak tersedia")

        val title = info.str("title") ?: "Bilibili.tv $seasonId"
        val poster = info.str("vertical_cover") ?: info.str("horizontal_cover")
        val plot = info.str("description")
        val styles = info.optJSONArray("styles").objects().mapNotNull { it.str("title") }
        val seasonType = info.str("season_type")
        val tvType = ogvTvType(seasonType, seasonType, info.str("index_show"), TvType.Anime)
        val year = Regex("""(19|20)\d{2}""").find(info.str("player_date") ?: info.str("player_time") ?: "")
            ?.value?.toIntOrNull()
        val showStatus = when {
            info.optBoolean("is_finished", false) -> ShowStatus.Completed
            else -> ShowStatus.Ongoing
        }

        val episodeData = runCatching {
            apiGet("v2/ogv/play/episodes", mapOf("season_id" to seasonId))
        }.getOrNull()

        val episodeItems = episodeData?.optJSONArray("sections").objects()
            .flatMap { it.optJSONArray("episodes").objects() }
            .mapNotNull { episode ->
                val epId = episode.str("episode_id") ?: return@mapNotNull null
                val epTitle = episode.str("title_display")
                    ?: episode.str("long_title_display")
                    ?: "Episode $epId"
                val epNumber = Regex("""^E(\d+)""", RegexOption.IGNORE_CASE)
                    .find(epTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val epUrl = "$mainUrl/id/play/$seasonId?ep_id=$epId"
                EpItem(
                    id = epId,
                    url = epUrl,
                    episode = newEpisode(epUrl) {
                        this.name = epTitle
                        this.episode = epNumber
                        this.posterUrl = episode.str("cover")
                        this.description = episode.str("long_title_display")
                    },
                )
            }
            .distinctBy { it.id }

        if (episodeItems.isEmpty()) {
            val firstEp = info.optJSONObject("first_episode")?.str("episode_id")
            if (firstEp != null) {
                return newMovieLoadResponse(
                    title,
                    "$mainUrl/id/play/$seasonId",
                    if (tvType == TvType.Anime) TvType.AnimeMovie else TvType.Movie,
                    "$mainUrl/id/play/$seasonId?ep_id=$firstEp",
                ) {
                    this.posterUrl = poster
                    this.plot = plot
                    this.tags = styles
                    this.year = year
                }
            }
        }

        if (episodeItems.size == 1 && (tvType == TvType.Movie || tvType == TvType.AnimeMovie)) {
            val single = episodeItems.first()
            return newMovieLoadResponse(
                title,
                "$mainUrl/id/play/$seasonId",
                if (tvType == TvType.Anime) TvType.AnimeMovie else TvType.Movie,
                single.url,
            ) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = styles
                this.year = year
            }
        }

        val episodes = episodeItems.map { it.episode }
        if (tvType == TvType.Anime) {
            return newAnimeLoadResponse(title, url, TvType.Anime) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = styles
                this.year = year
                this.showStatus = showStatus
                addEpisodes(DubStatus.Subbed, episodes)
            }
        }
        return newTvSeriesLoadResponse(title, url, tvType, episodes) {
            this.posterUrl = poster
            this.plot = plot
            this.tags = styles
            this.year = year
            this.showStatus = showStatus
        }
    }

    private data class EpItem(val id: String, val url: String, val episode: com.lagradost.cloudstream3.Episode)

    private suspend fun loadVideo(aid: String, url: String): LoadResponse {
        val archive = apiGet("v2/ugc/play/info", mapOf("aid" to aid)).optJSONObject("archive")
            ?: throw ErrorLoadingException("Video Bilibili.tv tidak tersedia")
        val title = archive.str("title") ?: "Bilibili.tv $aid"
        val description = archive.str("desc")
        val uploader = archive.optJSONObject("uploader")?.str("name")
        val duration = archive.int("duration")
        return newMovieLoadResponse(title, url, TvType.Movie, "$mainUrl/id/video/$aid") {
            this.posterUrl = archive.str("cover")
            this.plot = description
            this.duration = duration?.div(60_000)?.takeIf { it > 0 }
            this.tags = listOfNotNull(uploader)
        }
    }

    // -------------------------------------------------------------- loadLinks

    private data class StreamResource(
        val url: String,
        val quality: Int,
        val bandwidth: Int,
        val height: Int?,
        val label: String?,
        val audioQuality: Int? = null,
        val codecId: Int? = null,
    ) {
        /** codec_id Bilibili: 7 = AVC/H.264, 12 = HEVC/H.265, 13 = AV1. */
        val isAvc: Boolean get() = codecId == 7 || codecId == null
    }

    private fun qualityLabel(quality: Int): String = when (quality) {
        5 -> "144P"
        6 -> "240P"
        16 -> "360P"
        32 -> "480P"
        64 -> "720P"
        74 -> "720P60"
        80 -> "1080P"
        112 -> "1080P+"
        116 -> "1080P60"
        120 -> "4K"
        125 -> "HDR"
        126 -> "Dolby Vision"
        127 -> "8K"
        else -> "${quality}P"
    }

    private fun qualityConstant(quality: Int): Int = when (quality) {
        5 -> Qualities.P144.value
        6 -> Qualities.P240.value
        16 -> Qualities.P360.value
        32 -> Qualities.P480.value
        64, 74 -> Qualities.P720.value
        80, 112, 116 -> Qualities.P1080.value
        120, 125, 126, 127 -> Qualities.P2160.value
        else -> Qualities.Unknown.value
    }

    private fun parseResource(
        resource: JSONObject,
        label: String? = null,
        height: Int? = null,
    ): StreamResource? {
        val url = resource.str("url")
            ?: resource.optString("baseUrl").takeIf { it.isNotBlank() }
            ?: return null
        val normalized = if (url.startsWith("//")) "https:$url" else url
        return StreamResource(
            url = normalized,
            quality = resource.int("quality") ?: 0,
            bandwidth = resource.int("bandwidth") ?: 0,
            height = resource.int("height") ?: height,
            label = label ?: resource.str("desc_words"),
            codecId = resource.int("codec_id")
                ?: resource.optJSONObject("video_resource")?.int("codec_id"),
        )
    }

    /**
     * Decode respons `playurl` (yang dibungkus `data.playurl`) dan kirim
     * satu link per kualitas video.
     *
     * Bilibili mengirim DASH: `video[]` tanpa audio dan `audio_resource[]`
     * terpisah. Audio terbaik untuk tiap video dipasang lewat
     * `ExtractorLink.audioTracks` supaya pemutar CloudStream bisa memux
     * keduanya (tanpa itu hasilnya video bisu). URL kosong berarti kualitas
     * terkunci premium/region, jadi dilewati. `durl[]` (progresif) dipakai
     * sebagai fallback bila tidak ada video DASH.
     */
    private suspend fun emitStreams(data: JSONObject, callback: (ExtractorLink) -> Unit) {
        val playurl = data.optJSONObject("playurl") ?: data
        val mediaHeaders = mapOf(
            "User-Agent" to userAgent,
            "Referer" to "$mainUrl/",
        )

        val audios = playurl.optJSONArray("audio_resource").objects()
            .mapNotNull { parseResource(it) }
            .filter { it.url.isNotBlank() }
            .sortedByDescending { it.bandwidth }

        val videos = playurl.optJSONArray("video").objects().mapNotNull { entry ->
            val resource = entry.optJSONObject("video_resource") ?: entry
            val streamInfo = entry.optJSONObject("stream_info")
            parseResource(
                resource,
                label = streamInfo?.str("desc_words"),
                height = resource.int("height"),
            )?.copy(
                bandwidth = resource.int("bandwidth") ?: 0,
                audioQuality = entry.int("audio_quality"),
            )
        }.filter { it.url.isNotBlank() }

        // Satu link per kualitas. Prioritaskan AVC (H.264) untuk kompatibilitas
        // dekoder Android, lalu bandwidth tertinggi sebagai tie-break.
        val bestPerQuality = videos
            .groupBy { it.quality }
            .mapNotNull { (_, list) ->
                list.sortedWith(
                    compareByDescending<StreamResource> { it.isAvc }
                        .thenByDescending { it.bandwidth }
                ).firstOrNull()
            }
            .sortedWith(
                compareByDescending<StreamResource> { it.height ?: 0 }
                    .thenByDescending { it.bandwidth }
            )

        bestPerQuality.forEach { video ->
            // Audio DASH: pakai audio dengan bandwidth tertinggi yang tersedia.
            // Perhatikan `audio_quality` di tiap video mengarah ke audio yang
            // PALING RENDAH untuk kualitas video rendah (mis. 480P -> 64K),
            // jadi mengikutinya bikin audionya cempreng — ambil yang terbaik.
            val audio = audios.firstOrNull()
            val label = video.label ?: qualityLabel(video.quality)
            callback(
                newExtractorLink(
                    source = "Bilibili.tv",
                    name = "Bilibili.tv $label",
                    url = video.url,
                    type = ExtractorLinkType.VIDEO,
                ) {
                    this.referer = "$mainUrl/"
                    this.headers = mediaHeaders
                    this.quality = qualityConstant(video.quality)
                    audio?.url?.takeIf { it.isNotBlank() }?.let { audioUrl ->
                        this.audioTracks = listOf(
                            newAudioFile(audioUrl) { this.headers = mediaHeaders }
                        )
                    }
                }
            )
        }

        if (bestPerQuality.isNotEmpty()) return

        playurl.optJSONArray("durl").objects().forEach { segment ->
            val url = segment.str("url") ?: return@forEach
            callback(
                newExtractorLink(
                    source = "Bilibili.tv",
                    name = "Bilibili.tv",
                    url = if (url.startsWith("//")) "https:$url" else url,
                    type = ExtractorLinkType.VIDEO,
                ) {
                    this.referer = "$mainUrl/"
                    this.headers = mediaHeaders
                    this.quality = Qualities.Unknown.value
                }
            )
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val params = when {
            epIdFromUrl(data) != null -> mapOf("ep_id" to epIdFromUrl(data), "qn" to 120)
            aidFromUrl(data) != null -> mapOf(
                "aid" to aidFromUrl(data),
                "qn" to 80,
                "type" to 0,
                "device" to "wap",
                "tf" to 0,
            )
            else -> return false
        }

        val payload = runCatching { apiGet("playurl", params) }.getOrNull() ?: return false
        var emitted = 0
        emitStreams(payload) {
            emitted++
            callback(it)
        }
        return emitted > 0
    }
}
