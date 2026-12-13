package com.moviro

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.JsonAsString
import org.json.JSONObject

class Melolo : MainAPI() {
    override var mainUrl = "https://www.melolo.com"
    override var name = "Melolo"
    override val hasMainPage = true
    override var lang = "id"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.TvSeries)

    private val apiBase = "https://api.tmtreader.com"
    private val appId = "645713"
    private val versionName = "5.1.8"
    private val deviceId = "7268586056781432322"

    private val apiHeaders = mapOf(
        "User-Agent" to "okhttp/4.12.0",
        "Accept" to "application/json",
    )

    private val streamHeaders = mapOf(
        "User-Agent" to USER_AGENT,
        "Referer" to "$mainUrl/",
    )

    override val mainPage = mainPageOf(
        "love" to "Populer",
        "cinta" to "Cinta",
        "CEO" to "CEO",
        "pewaris" to "Pewaris",
        "balas dendam" to "Balas Dendam",
        "pernikahan" to "Pernikahan",
    )

    private fun commonParams(): Map<String, String> = mapOf(
        "app_id" to appId,
        "version_name" to versionName,
        "device_id" to deviceId,
    )

    private fun buildApiUrl(path: String, extra: Map<String, String> = emptyMap()): String {
        val params = commonParams() + extra
        val query = params.entries.joinToString("&") { (k, v) ->
            "${urlEncode(k)}=${urlEncode(v)}"
        }
        return "$apiBase$path?$query"
    }

    private fun urlEncode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    private suspend fun apiGet(path: String, extra: Map<String, String> = emptyMap()): Map<String, Any?>? {
        val url = buildApiUrl(path, extra)
        val text = app.get(url, headers = apiHeaders).text
        return tryParseJson<Map<String, Any?>>(text)
    }

    private suspend fun apiPost(
        path: String,
        body: Map<String, Any?>,
        extra: Map<String, String> = emptyMap(),
    ): Map<String, Any?>? {
        val url = buildApiUrl(path, extra)
        val bodyJson = JSONObject(body).toString()
        val text = app.post(
            url,
            headers = apiHeaders + mapOf("Content-Type" to "application/json"),
            json = JsonAsString(bodyJson),
        ).text
        return tryParseJson<Map<String, Any?>>(text)
    }

    private fun asMap(value: Any?): Map<String, Any?>? = value as? Map<String, Any?>

    private fun asList(value: Any?): List<Any?>? = value as? List<Any?>

    private fun asString(value: Any?): String? = when (value) {
        is String -> value.trim().ifBlank { null }
        is Number -> {
            val l = value.toLong()
            if (l.toDouble() == value.toDouble()) l.toString() else value.toString()
        }
        else -> null
    }

    private fun asInt(value: Any?): Int? = when (value) {
        is Int -> value
        is Long -> value.toInt()
        is Double -> value.toInt()
        is Float -> value.toInt()
        is Number -> value.toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }

    private fun asLong(value: Any?): Long? = when (value) {
        is Long -> value
        is Int -> value.toLong()
        is Double -> value.toLong()
        is Float -> value.toLong()
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull()
        else -> null
    }

    private fun bookIdOf(book: Map<String, Any?>): String? =
        asString(book["book_id"]) ?: asString(book["series_id"]) ?: asString(book["id"])

    private fun bookTitleOf(book: Map<String, Any?>): String? =
        asString(book["book_name"]) ?: asString(book["series_name"]) ?: asString(book["title"])

    private fun bookCoverOf(book: Map<String, Any?>): String? {
        val direct = asString(book["thumb_url"])
            ?: asString(book["cover"])
            ?: asString(book["cover_url"])
            ?: asString(book["series_cover"])
        if (direct != null) return fixUrlNull(direct)

        val coverMap = asMap(book["cover"])
        val fromMap = asString(coverMap?.get("url"))
            ?: asString(coverMap?.get("thumb_url"))
        return fixUrlNull(fromMap)
    }

    private fun bookToSearchResponse(book: Map<String, Any?>): SearchResponse? {
        val id = bookIdOf(book) ?: return null
        val title = bookTitleOf(book) ?: return null
        val poster = bookCoverOf(book)
        val url = "$mainUrl/book/$id"

        return newTvSeriesSearchResponse(title, url, TvType.TvSeries) {
            this.posterUrl = poster
        }
    }

    private fun extractBooksFromSearchData(data: Map<String, Any?>?): List<Map<String, Any?>> {
        if (data == null) return emptyList()
        val searchData = asList(data["search_data"]) ?: asList(data["books"]) ?: return emptyList()
        val out = mutableListOf<Map<String, Any?>>()

        for (item in searchData) {
            val itemMap = asMap(item) ?: continue

            // Normal shape: { books: [ ... ] }
            val books = asList(itemMap["books"])
            if (books != null) {
                for (b in books) {
                    val book = asMap(b) ?: continue
                    out.add(book)
                }
                continue
            }

            // Sometimes the item itself is a book
            if (bookIdOf(itemMap) != null && bookTitleOf(itemMap) != null) {
                out.add(itemMap)
            }
        }

        // Fallback: data.books directly
        if (out.isEmpty()) {
            val directBooks = asList(data["books"])
            if (directBooks != null) {
                for (b in directBooks) {
                    val book = asMap(b) ?: continue
                    if (bookIdOf(book) != null && bookTitleOf(book) != null) out.add(book)
                }
            }
        }

        return out
    }

    private suspend fun searchMelolo(query: String, offset: Int, count: Int): Pair<List<SearchResponse>, Boolean> {
        val resp = apiGet(
            "/i18n_novel/search/page/v1/",
            mapOf(
                "query" to query,
                "offset" to offset.toString(),
                "count" to count.toString(),
            ),
        ) ?: return emptyList<SearchResponse>() to false

        val code = asInt(resp["code"])
        if (code != null && code != 0) return emptyList<SearchResponse>() to false

        val data = asMap(resp["data"]) ?: return emptyList<SearchResponse>() to false
        val books = extractBooksFromSearchData(data)
        val items = books.mapNotNull { bookToSearchResponse(it) }
            .distinctBy { it.url }

        val hasMore = when (val hm = data["has_more"] ?: data["hasMore"]) {
            is Boolean -> hm
            is Number -> hm.toInt() != 0
            is String -> hm.equals("true", true) || hm == "1"
            else -> items.size >= count
        }

        return items to hasMore
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val count = 20
        val offset = (page - 1).coerceAtLeast(0) * count
        val (items, hasMore) = searchMelolo(request.data, offset, count)
        return newHomePageResponse(
            request.name,
            items,
            hasNext = hasMore && items.isNotEmpty(),
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        if (query.isBlank()) return emptyList()
        return search(query, 1).items
    }

    override suspend fun search(query: String, page: Int): SearchResponseList {
        if (query.isBlank()) return newSearchResponseList(emptyList(), false)
        val count = 20
        val offset = (page - 1).coerceAtLeast(0) * count
        val (items, hasMore) = searchMelolo(query, offset, count)
        return newSearchResponseList(items, hasMore && items.isNotEmpty())
    }

    private fun extractBookId(url: String): String? {
        val clean = url.substringBefore("?").trimEnd('/')
        // Supported forms:
        // https://www.melolo.com/book/<id>
        // https://www.melolo.com/dramas/<slug>?book_id=<id>  (future-proof)
        Regex("""/book/(\d+)""").find(clean)?.groupValues?.getOrNull(1)?.let { return it }
        Regex("""[?&]book_id=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let { return it }
        // Fallback: last numeric segment
        Regex("""/(\d{6,})(?:$|/)""").find(clean)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun extractVideoId(url: String): String? {
        val clean = url.substringBefore("?").trimEnd('/')
        Regex("""/video/(\d+)""").find(clean)?.groupValues?.getOrNull(1)?.let { return it }
        Regex("""[?&]video_id=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.let { return it }
        // If it's just a raw numeric ID
        if (clean.matches(Regex("""\d{6,}"""))) return clean
        // Last numeric segment
        Regex("""/(\d{6,})(?:$|/)""").find(clean)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    override suspend fun load(url: String): LoadResponse {
        val bookId = extractBookId(url)
            ?: throw ErrorLoadingException("ID drama tidak ditemukan: $url")

        val resp = apiGet(
            "/i18n_novel/book/directory/info/v1/",
            mapOf("book_id" to bookId),
        ) ?: throw ErrorLoadingException("Gagal memuat detail drama")

        val code = asInt(resp["code"])
        if (code != null && code != 0) {
            val msg = asString(resp["message"]) ?: "code $code"
            throw ErrorLoadingException("Melolo error: $msg")
        }

        val data = asMap(resp["data"]) ?: throw ErrorLoadingException("Data drama kosong")
        val bookInfo = asMap(data["book_info"]) ?: throw ErrorLoadingException("book_info tidak ditemukan")

        val title = bookTitleOf(bookInfo) ?: "Melolo $bookId"
        val poster = bookCoverOf(bookInfo)
        val plot = asString(bookInfo["abstract"]) ?: asString(bookInfo["sub_abstract"])

        val tags = mutableListOf<String>()
        asString(bookInfo["genre"])?.let { g ->
            // genre can be a numeric id; only keep it if it looks human-readable
            if (!g.matches(Regex("""\d+"""))) tags.add(g)
        }
        val genreList = asList(bookInfo["genre"])
        if (genreList != null) {
            for (g in genreList) {
                val gs = asString(g)
                if (gs != null && !gs.matches(Regex("""\d+"""))) tags.add(gs)
            }
        }
        asString(bookInfo["language"])?.let { tags.add(it.uppercase()) }

        val itemIds = mutableListOf<String>()
        val itemList = asList(data["item_list"])
        if (itemList != null) {
            for (item in itemList) {
                val id = asString(item)
                if (!id.isNullOrBlank()) itemIds.add(id)
            }
        }

        val paidIds = mutableSetOf<String>()
        val paidSet = asList(data["paid_item_id_set"])
        if (paidSet != null) {
            for (p in paidSet) asString(p)?.let { paidIds.add(it) }
        }
        val paidInfoList = asList(data["item_paid_info_list"])
        if (paidInfoList != null) {
            for (p in paidInfoList) {
                val pm = asMap(p) ?: continue
                val isPaid = when (val v = pm["is_paid"]) {
                    is Boolean -> v
                    is Number -> v.toInt() != 0
                    is String -> v.equals("true", true) || v == "1"
                    else -> false
                }
                if (isPaid) asString(pm["item_id"])?.let { paidIds.add(it) }
            }
        }

        val episodes = itemIds.mapIndexed { index, videoId ->
            val epNum = index + 1
            val isLocked = videoId in paidIds
            newEpisode("$mainUrl/video/$videoId") {
                this.name = "Episode $epNum"
                this.episode = epNum
                this.season = 1
                this.posterUrl = poster
                // Mark locked episodes in name for visibility (stream may still be unavailable)
                if (isLocked) {
                    this.name = "Episode $epNum (Terkunci)"
                }
            }
        }

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
            this.posterUrl = poster
            this.plot = plot
            this.tags = tags.distinct()
        }
    }

    private fun decodeBase64Url(value: Any?): String? {
        val raw = asString(value) ?: return null
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        // Some values may be URL-escaped base64-ish; try plain base64 decode
        val decoded = runCatching {
            val bytes = Base64.decode(raw, Base64.DEFAULT)
            String(bytes, Charsets.UTF_8).trim()
        }.getOrNull() ?: runCatching {
            val bytes = java.util.Base64.getDecoder().decode(raw)
            String(bytes, Charsets.UTF_8).trim()
        }.getOrNull() ?: return null

        return decoded.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private data class VideoVariant(
        val url: String,
        val definition: String?,
        val height: Int?,
    )

    private fun qualityFromHeight(height: Int?): Int {
        return when {
            height == null -> Qualities.Unknown.value
            height >= 2160 -> Qualities.P2160.value
            height >= 1440 -> Qualities.P1440.value
            height >= 1080 -> Qualities.P1080.value
            height >= 720 -> Qualities.P720.value
            height >= 480 -> Qualities.P480.value
            height >= 360 -> Qualities.P360.value
            height >= 240 -> Qualities.P240.value
            height >= 144 -> Qualities.P144.value
            else -> Qualities.Unknown.value
        }
    }

    private fun parseVideoModelString(videoModelStr: String): List<VideoVariant> {
        val root = tryParseJson<Map<String, Any?>>(videoModelStr) ?: return emptyList()
        val videoList = asMap(root["video_list"]) ?: return emptyList()

        val out = mutableListOf<VideoVariant>()
        for ((_, v) in videoList) {
            val vm = asMap(v) ?: continue
            val url = decodeBase64Url(vm["main_url"])
                ?: decodeBase64Url(vm["backup_url_1"])
                ?: decodeBase64Url(vm["backup_url"])
                ?: continue
            val def = asString(vm["definition"])
            val height = asInt(vm["vheight"]) ?: asInt(vm["quality"])
            out.add(VideoVariant(url = url, definition = def, height = height))
        }

        // Deduplicate by url, prefer higher quality first
        return out.distinctBy { it.url }
            .sortedByDescending { it.height ?: 0 }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val videoId = extractVideoId(data)
            ?: throw ErrorLoadingException("Video ID tidak ditemukan: $data")

        val body = mapOf(
            "video_id" to videoId,
            "biz_param" to mapOf(
                "video_platform" to 1024,
                "need_all_video_definition" to true,
                "use_os_player" to false,
                "video_id_type" to 0,
                "caller_scene" to "series",
            ),
        )

        val resp = apiPost("/novel/player/video_model/v1/", body)
            ?: throw ErrorLoadingException("Gagal memuat stream")

        val code = asInt(resp["code"])
        if (code != null && code != 0) {
            val msg = asString(resp["message"]) ?: "code $code"
            throw ErrorLoadingException("Melolo stream error: $msg")
        }

        val dataMap = asMap(resp["data"]) ?: throw ErrorLoadingException("Data stream kosong")

        // video_model can be a JSON string or an object
        val videoModelRaw = dataMap["video_model"]
        val variants: List<VideoVariant> = when (videoModelRaw) {
            is String -> parseVideoModelString(videoModelRaw)
            is Map<*, *> -> {
                val modelMap = asMap(videoModelRaw) ?: emptyMap()
                val json = JSONObject(modelMap).toString()
                parseVideoModelString(json)
            }
            else -> emptyList()
        }

        if (variants.isEmpty()) {
            // Fallback: sometimes the URL might be directly in data
            val directUrl = decodeBase64Url(dataMap["main_url"])
                ?: decodeBase64Url(dataMap["play_url"])
                ?: decodeBase64Url(dataMap["url"])
            if (directUrl != null) {
                callback(
                    newExtractorLink(
                        name,
                        name,
                        directUrl,
                        INFER_TYPE,
                    ) {
                        this.referer = "$mainUrl/"
                        this.headers = streamHeaders
                        this.quality = Qualities.Unknown.value
                    }
                )
                return true
            }
            throw ErrorLoadingException("Stream tidak ditemukan (mungkin terkunci)")
        }

        var emitted = 0
        for (variant in variants) {
            val quality = qualityFromHeight(variant.height)

            val label = variant.definition ?: variant.height?.let { "${it}p" } ?: "Auto"
            callback(
                newExtractorLink(
                    name,
                    "$name $label",
                    variant.url,
                    INFER_TYPE,
                ) {
                    this.referer = "$mainUrl/"
                    this.headers = streamHeaders
                    this.quality = quality
                }
            )
            emitted++
        }

        return emitted > 0
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
