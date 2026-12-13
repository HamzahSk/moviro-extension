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
        val itemList = asList(data["item_list"]) ?: asList(data["video_list"]) ?: asList(data["episode_list"])
        if (itemList != null) {
            for (item in itemList) {
                when (item) {
                    is String, is Number -> {
                        val id = asString(item)
                        if (!id.isNullOrBlank()) itemIds.add(id)
                    }
                    is Map<*, *> -> {
                        val m = asMap(item) ?: continue
                        val id = asString(m["item_id"])
                            ?: asString(m["video_id"])
                            ?: asString(m["vid"])
                            ?: asString(m["episode_id"])
                            ?: asString(m["id"])
                        if (!id.isNullOrBlank()) itemIds.add(id)
                    }
                }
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
            newEpisode("$mainUrl/video/$videoId?bookId=$bookId") {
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

        val candidates = listOf(
            runCatching { Base64.decode(raw, Base64.DEFAULT) }.getOrNull(),
            runCatching { Base64.decode(raw, Base64.URL_SAFE) }.getOrNull(),
            runCatching { Base64.decode(raw, Base64.NO_WRAP) }.getOrNull(),
            runCatching { Base64.decode(raw, Base64.NO_WRAP or Base64.URL_SAFE) }.getOrNull(),
            runCatching { java.util.Base64.getDecoder().decode(raw) }.getOrNull(),
            runCatching { java.util.Base64.getUrlDecoder().decode(raw) }.getOrNull(),
            runCatching {
                // Some payloads are URL-safe base64 without padding.
                var s = raw.trim().replace('-', '+').replace('_', '/')
                val mod = s.length % 4
                if (mod != 0) s += "=".repeat(4 - mod)
                java.util.Base64.getDecoder().decode(s)
            }.getOrNull(),
        )

        for (bytes in candidates) {
            if (bytes == null) continue
            val decoded = runCatching { String(bytes, Charsets.UTF_8).trim() }.getOrNull() ?: continue
            val cleaned = decoded.trim().trim('"', '\'')
            if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) return cleaned

            // Sometimes the decoded payload is a tiny JSON wrapper containing the URL.
            if (cleaned.startsWith("{")) {
                val nested = tryParseJson<Map<String, Any?>>(cleaned)
                val nestedUrl = asString(nested?.get("main_url"))
                    ?: asString(nested?.get("backup_url"))
                    ?: asString(nested?.get("backup_url_1"))
                    ?: asString(nested?.get("url"))
                    ?: asString(nested?.get("play_url"))
                if (nestedUrl != null && (nestedUrl.startsWith("http://") || nestedUrl.startsWith("https://"))) {
                    return nestedUrl
                }
            }
        }

        return null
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
        return extractVariantsFromModel(root)
    }

    private fun extractUrlFromVariant(vm: Map<String, Any?>): String? {
        for (key in listOf("main_url", "backup_url_1", "backup_url", "url", "play_url", "download_url", "video_url", "play_addr", "download_addr", "mp4_url", "hls_url", "hls", "mp4", "src")) {
            val raw = vm[key] ?: continue

            // Direct string / encoded string
            val direct = decodeBase64Url(raw)
            if (direct != null) return direct

            // Nested object like {"url_list": ["https://..."], "uri": "..."}
            val nested = asMap(raw)
            if (nested != null) {
                val fromList = asList(nested["url_list"])
                    ?: asList(nested["urlList"])
                    ?: asList(nested["urls"])
                    ?: asList(nested["download_urls"])
                if (fromList != null) {
                    for (u in fromList) {
                        val decoded = decodeBase64Url(u)
                        if (decoded != null) return decoded
                        // sometimes url_list entries are objects
                        val uMap = asMap(u)
                        if (uMap != null) {
                            val u2 = decodeBase64Url(uMap["url"])
                                ?: decodeBase64Url(uMap["main_url"])
                                ?: decodeBase64Url(uMap["backup_url"])
                            if (u2 != null) return u2
                        }
                    }
                }
                val fromStr = decodeBase64Url(nested["main_url"])
                    ?: decodeBase64Url(nested["backup_url"])
                    ?: decodeBase64Url(nested["backup_url_1"])
                    ?: decodeBase64Url(nested["url"])
                    ?: decodeBase64Url(nested["src"])
                if (fromStr != null) return fromStr
            }

            // Sometimes it's a JSON-encoded string containing an object with url_list
            val rawStr = asString(raw)
            if (rawStr != null && rawStr.startsWith("{")) {
                val inner = tryParseJson<Map<String, Any?>>(rawStr)
                if (inner != null) {
                    val innerList = asList(inner["url_list"]) ?: asList(inner["urlList"])
                    if (innerList != null) {
                        for (u in innerList) {
                            val decoded = decodeBase64Url(u)
                            if (decoded != null) return decoded
                        }
                    }
                    val innerUrl = decodeBase64Url(inner["main_url"])
                        ?: decodeBase64Url(inner["url"])
                    if (innerUrl != null) return innerUrl
                }
            }
        }
        return null
    }

    private fun extractVariantsFromModel(model: Map<String, Any?>): List<VideoVariant> {
        // Primary: video_list is a dict (video_1, video_2, ...)
        val videoList = asMap(model["video_list"])
        val out = mutableListOf<VideoVariant>()

        if (videoList != null) {
            for ((_, v) in videoList) {
                val vm = asMap(v) ?: continue
                val url = extractUrlFromVariant(vm) ?: continue
                val def = asString(vm["definition"])
                val height = asInt(vm["vheight"]) ?: asInt(vm["quality"]) ?: asInt(vm["height"])
                    ?: def?.replace("p", "", ignoreCase = true)?.trim()?.toIntOrNull()
                out.add(VideoVariant(url = url, definition = def, height = height))
            }
        }

        // Fallback: video_list is a list
        if (out.isEmpty()) {
            val videoListArr = asList(model["video_list"])
            if (videoListArr != null) {
                for (v in videoListArr) {
                    val vm = asMap(v) ?: continue
                    val url = extractUrlFromVariant(vm) ?: continue
                    val def = asString(vm["definition"])
                    val height = asInt(vm["vheight"]) ?: asInt(vm["quality"]) ?: asInt(vm["height"])
                    out.add(VideoVariant(url = url, definition = def, height = height))
                }
            }
        }

        // Fallback: dynamic_video.dynamic_video_list (some ByteDance models)
        if (out.isEmpty()) {
            val dynamicVideo = asMap(model["dynamic_video"])
            val dynList = asList(dynamicVideo?.get("dynamic_video_list"))
            if (dynList != null) {
                for (v in dynList) {
                    val vm = asMap(v) ?: continue
                    val url = extractUrlFromVariant(vm) ?: continue
                    val def = asString(vm["definition"])
                    val height = asInt(vm["vheight"]) ?: asInt(vm["quality"]) ?: asInt(vm["height"])
                        ?: def?.replace("p", "", ignoreCase = true)?.trim()?.toIntOrNull()
                    out.add(VideoVariant(url = url, definition = def, height = height))
                }
            }
        }

        // Fallback: direct url fields on the model itself
        if (out.isEmpty()) {
            val direct = extractUrlFromVariant(model)
            if (direct != null) {
                val def = asString(model["definition"])
                val height = asInt(model["vheight"]) ?: asInt(model["quality"]) ?: asInt(model["height"])
                    ?: def?.replace("p", "", ignoreCase = true)?.trim()?.toIntOrNull()
                out.add(VideoVariant(url = direct, definition = def, height = height))
            }
        }

        return out.distinctBy { it.url }
            .sortedByDescending { it.height ?: 0 }
    }

    private fun extractVariantsFromResponse(resp: Map<String, Any?>): List<VideoVariant> {
        val dataRaw = resp["data"]
        if (dataRaw is String) {
            val v = parseVideoModelString(dataRaw)
            if (v.isNotEmpty()) return v
        }
        val dataMap = asMap(dataRaw) ?: asMap(resp) ?: return emptyList()

        // Case 1: data.video_model is a JSON string (verified format)
        val videoModelRaw = dataMap["video_model"]
            ?: dataMap["videoModel"]
            ?: dataMap["model"]

        when (videoModelRaw) {
            is String -> {
                val variants = parseVideoModelString(videoModelRaw)
                if (variants.isNotEmpty()) return variants
            }
            is Map<*, *> -> {
                val modelMap = asMap(videoModelRaw)
                if (modelMap != null) {
                    val variants = extractVariantsFromModel(modelMap)
                    if (variants.isNotEmpty()) return variants
                }
            }
        }

        // Case 2: data itself contains video_list
        val directFromData = extractVariantsFromModel(dataMap)
        if (directFromData.isNotEmpty()) return directFromData

        // Case 3: data.video_info or nested object
        for (key in listOf("video_info", "videoInfo", "play_info", "playInfo", "video")) {
            val nested = asMap(dataMap[key])
            if (nested != null) {
                val v = extractVariantsFromModel(nested)
                if (v.isNotEmpty()) return v

                // nested might itself have a video_model string
                val nestedModel = nested["video_model"]
                if (nestedModel is String) {
                    val v2 = parseVideoModelString(nestedModel)
                    if (v2.isNotEmpty()) return v2
                }
            }
        }

        // Case 4: top-level video_list (no data wrapper)
        if (resp !== dataMap) {
            val topLevel = extractVariantsFromModel(resp)
            if (topLevel.isNotEmpty()) return topLevel
        }

        return emptyList()
    }

    private suspend fun requestVideoModel(videoId: String): Map<String, Any?>? {
        // Primary: verified live format (DramaboxD/teardown) with biz_param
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
        val resp = runCatching { apiPost("/novel/player/video_model/v1/", body) }.getOrNull()
        if (resp != null) {
            val code = asInt(resp["code"])
            if (code == null || code == 0) return resp
        }
        return resp
    }

    private suspend fun requestVideoModelSimple(videoId: String): Map<String, Any?>? {
        // Fallback: simpler body with same common params
        val body = mapOf(
            "video_id" to videoId,
            "content_type" to 0,
        )
        return runCatching { apiPost("/novel/player/video_model/v1/", body) }.getOrNull()
    }

    private suspend fun requestVideoModelMeloloWrapperStyle(videoId: String): Map<String, Any?>? {
        // Fallback: melolowrapper (v5.5.4) style params + simple body
        val params = linkedMapOf(
            "aid" to appId,
            "device_platform" to "android",
            "version_code" to "55418",
            "app_language" to "en",
            "app_region" to "ID",
            "region" to "ID",
            "current_region" to "ID",
            "sys_region" to "ID",
            "language" to "en",
            "sys_language" to "en",
        )
        val query = params.entries.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
        val url = "$apiBase/novel/player/video_model/v1/?$query"
        val bodyJson = JSONObject(
            mapOf(
                "video_id" to videoId,
                "content_type" to 0,
            )
        ).toString()
        val text = runCatching {
            app.post(
                url,
                headers = apiHeaders + mapOf("Content-Type" to "application/json"),
                json = JsonAsString(bodyJson),
            ).text
        }.getOrNull() ?: return null
        return tryParseJson<Map<String, Any?>>(text)
    }

    private suspend fun requestVideoModelMeloloWrapperBizParam(videoId: String): Map<String, Any?>? {
        // Fallback: melolowrapper-style params + biz_param body
        val params = linkedMapOf(
            "aid" to appId,
            "device_platform" to "android",
            "version_code" to "55418",
            "app_language" to "en",
            "app_region" to "ID",
            "region" to "ID",
            "current_region" to "ID",
            "sys_region" to "ID",
            "language" to "en",
            "sys_language" to "en",
        )
        val query = params.entries.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
        val url = "$apiBase/novel/player/video_model/v1/?$query"
        val bodyJson = JSONObject(
            mapOf(
                "video_id" to videoId,
                "biz_param" to mapOf(
                    "video_platform" to 1024,
                    "need_all_video_definition" to true,
                    "use_os_player" to false,
                    "video_id_type" to 0,
                    "caller_scene" to "series",
                ),
            )
        ).toString()
        val text = runCatching {
            app.post(
                url,
                headers = apiHeaders + mapOf("Content-Type" to "application/json"),
                json = JsonAsString(bodyJson),
            ).text
        }.getOrNull() ?: return null
        return tryParseJson<Map<String, Any?>>(text)
    }

    private suspend fun requestVideoDetailBySeries(bookId: String, videoId: String): Map<String, Any?>? {
        // Fallback: video_detail endpoint (series-level), then look for matching item.
        val params = linkedMapOf(
            "aid" to appId,
            "device_platform" to "android",
            "version_code" to "55418",
            "app_language" to "en",
            "app_region" to "ID",
            "region" to "ID",
            "current_region" to "ID",
            "sys_region" to "ID",
            "language" to "en",
            "sys_language" to "en",
        )
        val query = params.entries.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
        val url = "$apiBase/novel/player/video_detail/v1/?$query"
        val bodyJson = JSONObject(
            mapOf(
                "series_id" to bookId,
                "content_type" to 0,
            )
        ).toString()
        val text = runCatching {
            app.post(
                url,
                headers = apiHeaders + mapOf("Content-Type" to "application/json"),
                json = JsonAsString(bodyJson),
            ).text
        }.getOrNull() ?: return null
        val resp = tryParseJson<Map<String, Any?>>(text) ?: return null

        // Try to extract variants from the whole response first
        val direct = extractVariantsFromResponse(resp)
        if (direct.isNotEmpty()) return resp

        // Some responses include per-episode data; search for the matching videoId
        val dataMap = asMap(resp["data"]) ?: return resp
        val items = asList(dataMap["video_list"])
            ?: asList(dataMap["item_list"])
            ?: asList(dataMap["episode_list"])
        if (items != null) {
            for (item in items) {
                val m = asMap(item) ?: continue
                val id = asString(m["video_id"]) ?: asString(m["vid"]) ?: asString(m["item_id"])
                if (id == videoId) {
                    // Try to parse this item as a model
                    val v = extractVariantsFromModel(m)
                    if (v.isNotEmpty()) {
                        return mapOf("data" to m)
                    }
                    val vm = m["video_model"]
                    if (vm is String) {
                        return mapOf("data" to mapOf("video_model" to vm))
                    }
                }
            }
        }
        return resp
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val videoId = extractVideoId(data)
            ?: throw ErrorLoadingException("Video ID tidak ditemukan: $data")
        val bookId = Regex("""[?&]bookId=(\d+)""").find(data)?.groupValues?.getOrNull(1)

        // Attempt 1: full biz_param body (verified by teardown/DramaboxD)
        var resp = requestVideoModel(videoId)
        var variants = resp?.let { extractVariantsFromResponse(it) }.orEmpty()

        // Attempt 2: simpler body (same params)
        if (variants.isEmpty()) {
            val resp2 = requestVideoModelSimple(videoId)
            if (resp2 != null) {
                val v2 = extractVariantsFromResponse(resp2)
                if (v2.isNotEmpty()) {
                    resp = resp2
                    variants = v2
                } else if (resp == null) {
                    resp = resp2
                }
            }
        }

        // Attempt 3: melolowrapper-style params/body
        if (variants.isEmpty()) {
            val resp3 = requestVideoModelMeloloWrapperStyle(videoId)
            if (resp3 != null) {
                val v3 = extractVariantsFromResponse(resp3)
                if (v3.isNotEmpty()) {
                    resp = resp3
                    variants = v3
                } else if (resp == null) {
                    resp = resp3
                }
            }
        }

        // Attempt 4: melolowrapper-style params + biz_param body
        if (variants.isEmpty()) {
            val resp4 = requestVideoModelMeloloWrapperBizParam(videoId)
            if (resp4 != null) {
                val v4 = extractVariantsFromResponse(resp4)
                if (v4.isNotEmpty()) {
                    resp = resp4
                    variants = v4
                } else if (resp == null) {
                    resp = resp4
                }
            }
        }

        // Attempt 5: series video_detail endpoint (best-effort fallback)
        if (variants.isEmpty() && !bookId.isNullOrBlank()) {
            val resp5 = requestVideoDetailBySeries(bookId, videoId)
            if (resp5 != null) {
                val v5 = extractVariantsFromResponse(resp5)
                if (v5.isNotEmpty()) {
                    resp = resp5
                    variants = v5
                } else if (resp == null) {
                    resp = resp5
                }
            }
        }

        if (resp == null) throw ErrorLoadingException("Gagal memuat stream")

        val code = asInt(resp["code"])
        if (code != null && code != 0) {
            val msg = asString(resp["message"]) ?: "code $code"
            // If the primary request returned an error, surface it clearly
            if (variants.isEmpty()) throw ErrorLoadingException("Melolo stream error: $msg")
        }

        // Fallback: direct URL fields in response data
        if (variants.isEmpty()) {
            val dataMap = asMap(resp["data"]) ?: asMap(resp) ?: emptyMap()
            val directUrl = extractUrlFromVariant(dataMap)
                ?: decodeBase64Url(dataMap["main_url"])
                ?: decodeBase64Url(dataMap["play_url"])
                ?: decodeBase64Url(dataMap["url"])
                ?: decodeBase64Url(dataMap["download_url"])
                ?: decodeBase64Url(dataMap["video_url"])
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

            val msg = asString(dataMap["message"])
                ?: asString(resp["message"])
            val hint = if (!msg.isNullOrBlank()) " ($msg)" else ""
            throw ErrorLoadingException("Stream tidak ditemukan$hint")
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
