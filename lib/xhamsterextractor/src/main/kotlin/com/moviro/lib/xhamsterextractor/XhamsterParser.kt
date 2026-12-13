package com.moviro.lib.xhamsterextractor

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

/**
 * Offline parser for xhamster.com pages.
 *
 * The site renders listings as server HTML and embeds the machine-readable data
 * in `window.initials`. Listing cards come from HTML (titles are inside `alt`,
 * uploader names are masked for logged-out visitors), pagination and video
 * details come from `window.initials` because the HTML only carries a truncated
 * view of them.
 */
object XhamsterParser {
    private val mapper = ObjectMapper()

    private val BLOCK_MARKER = Regex("""data-role="thumb-list-block"""")
    private val CARD_ID = Regex("""data-video-id="(\d+)"""")
    private val HREF = Regex("""href="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val DURATION = Regex("""data-role="video-duration">([\s\S]{0,300}?)</div>""", RegexOption.IGNORE_CASE)
    private val DURATION_TEXT = Regex("""(\d+(?::\d+)+)""")
    private val VIEWS = Regex("""class="[^"]*video-thumb-views[^"]*"[^>]*>([\s\S]{0,120}?)</div>""", RegexOption.IGNORE_CASE)
    private val UPLOADER = Regex(
        """class="[^"]*video-uploader__name[^"]*"[^>]*>([\s\S]{0,300}?)</a>""",
        RegexOption.IGNORE_CASE,
    )
    private val IMG_ALT = Regex("""<img\b[^>]*\balt="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val IMG_SRC = Regex("""<img\b[^>]*\bsrc="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val PREVIEW = Regex("""data-previewvideo="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val TITLE_ANCHOR = Regex(
        """<a\b[^>]*class="[^"]*video-thumb-info__name[^"]*"[^>]*>([\s\S]*?)</a>""",
        RegexOption.IGNORE_CASE,
    )
    private val TITLE_ATTR = Regex("""\btitle="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val LINK_TAG = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)

    // ------------------------------------------------------------------ JSON

    /**
     * Reads `window.initials` by counting braces, so strings that contain `{`,
     * `}` or escaped quotes cannot truncate the object.
     */
    fun parseInitials(html: String?): JsonNode? {
        val text = html.orEmpty()
        val marker = Regex("""window\.initials\s*=\s*\{""").find(text) ?: return null
        val start = text.indexOf('{', marker.range.first)
        if (start < 0) return null
        val end = findObjectEnd(text, start) ?: return null
        return runCatching { mapper.readTree(text.substring(start, end + 1)) }.getOrNull()
    }

    /** Index of the `}` closing the object that starts at [start], or null. */
    internal fun findObjectEnd(text: String, start: Int): Int? {
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) return index
                }
            }
        }
        return null
    }

    internal fun parseJson(raw: String?): JsonNode? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching { mapper.readTree(text) }.getOrNull()
    }

    // --------------------------------------------------------------- listing

    fun parseListing(html: String?, baseUrl: String = XhamsterUrls.SITE): XhamsterListing {
        val text = html.orEmpty()
        val initials = parseInitials(text)
        val items = LinkedHashMap<String, XhamsterListingItem>()
        // Listings above the fold are rendered as lazy-load skeletons with masked
        // text; the same cards are complete in `window.initials`. HTML cards are the
        // fallback for pages that do not embed initials.
        for (item in parseInitialsThumbs(initials)) items.putIfAbsent(item.eid, item)
        val blocks = BLOCK_MARKER.findAll(text).map { it.range.first }.toList()
        val chunks = if (blocks.isEmpty()) listOf(text) else blocks.mapIndexed { index, start ->
            val end = blocks.getOrNull(index + 1) ?: text.length
            text.substring(start, end)
        }
        for (chunk in chunks) {
            for (item in parseCards(chunk, baseUrl)) {
                val existing = items[item.eid]
                if (existing == null) items[item.eid] = item
                else if (existing.videoPreview == null && item.videoPreview != null) {
                    items[item.eid] = existing.copy(videoPreview = item.videoPreview)
                }
            }
        }

        val document = Jsoup.parse(text, baseUrl)
        val page = initials?.let(::declaredPage)
            ?: document.selectFirst("a.xh-paginator-button.active[data-page]")?.attr("data-page")?.toIntOrNull()
            ?: baseUrl.toHttpUrlOrNull()?.queryParameter("page")?.toIntOrNull() ?: 1
        val declaredPagination = initials?.path("pagination")?.isObject == true ||
            initials?.path("layoutPage")?.path("paginationProps")?.isObject == true
        val rawNext = if (declaredPagination) initials?.let(::declaredNextPage)
            else document.selectFirst("a[data-page=next][href], a[rel=next][href]")
                ?.takeUnless { it.hasClass("disabled") || it.attr("aria-disabled") == "true" ||
                    it.parents().any { parent -> parent.hasClass("xh-paginator-hidden") } }
                ?.attr("href")
        val next = rawNext?.takeIf { it.isNotBlank() }
            ?.let { baseUrl.toHttpUrlOrNull()?.resolve(decodeEntities(it))?.toString() }
            ?.takeIf { XhamsterUrls.isSiteUrl(it) && it != baseUrl }
        return XhamsterListing(
            items = items.values.toList(),
            page = page,
            hasNext = next != null,
            nextPageUrl = next,
        )
    }

    private fun parseCards(chunk: String, baseUrl: String): List<XhamsterListingItem> {
        val positions = CARD_ID.findAll(chunk).map { it.range.first to it.groupValues[1] }.toList()
        if (positions.isEmpty()) return emptyList()
        val result = ArrayList<XhamsterListingItem>(positions.size)
        positions.forEachIndexed { index, (start, id) ->
            val end = positions.getOrNull(index + 1)?.first ?: chunk.length
            val block = chunk.substring(start, end)
            val url = extractAttribute(block, HREF)?.let { absoluteUrl(decodeEntities(it), baseUrl) }
            val title = (
                TITLE_ATTR.find(TITLE_ANCHOR.find(block)?.value.orEmpty())?.groupValues?.get(1)
                    ?: IMG_ALT.find(block)?.groupValues?.get(1)
                    ?: TITLE_ANCHOR.find(block)?.groupValues?.get(1)?.let(::stripTags)
                )?.let(::decodeEntities)?.trim()
            if (url.isNullOrBlank() || title.isNullOrBlank()) return@forEachIndexed
            // Cards may link off-site (mirrors/adverts); only real site pages are playable.
            if (!XhamsterUrls.isSiteUrl(url) || XhamsterUrls.videoPathFrom(url) == null) return@forEachIndexed
            val thumbnail = IMG_SRC.find(block)?.groupValues?.get(1)
                ?: Regex("""data-background-image="([^"]+)"""").find(block)?.groupValues?.get(1)
            val durationText = DURATION.find(block)?.groupValues?.get(1)
                ?.let { stripTags(it) }
                ?.let { DURATION_TEXT.find(it)?.value }
            val viewsText = VIEWS.find(block)?.groupValues?.get(1)?.let(::stripTags)
            val uploader = UPLOADER.find(block)?.groupValues?.get(1)
                ?.let(::stripTags)
                ?.takeIf { it.isNotBlank() && !it.all { char -> char == '*' } }
            result += XhamsterListingItem(
                eid = id,
                url = url,
                title = title,
                thumbnail = thumbnail?.let(::decodeEntities)?.takeIf { it.isNotBlank() },
                videoPreview = previewVideoUrl(extractAttribute(block, PREVIEW), baseUrl),
                durationSeconds = parseDuration(durationText),
                views = parseCount(viewsText),
                uploader = uploader,
            )
        }
        return result
    }

    /** Only explicit preview fields call this; never derive a preview from playback URLs. */
    internal fun previewVideoUrl(value: String?, baseUrl: String = XhamsterUrls.SITE): String? {
        val raw = value?.let(::decodeEntities)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (raw.any { it.isWhitespace() || it == '\\' }) return null
        val url = baseUrl.toHttpUrlOrNull()?.resolve(raw) ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (!Regex("""(?i)\.(webm|mp4)$""").containsMatchIn(url.encodedPath)) return null
        return url.toString()
    }

    private fun declaredPage(initials: JsonNode): Int? {
        initials.path("layoutPage").path("pageNum").takeIf { it.isNumber }?.asInt()?.let { return it }
        initials.path("page").takeIf { it.isNumber }?.asInt()?.let { return it }
        return initials.path("pagination").path("active").takeIf { it.isNumber }?.asInt()
            ?: initials.path("layoutPage").path("paginationProps").path("currentPageNumber")
                .takeIf { it.isNumber }?.asInt()
    }

    private fun declaredNextPage(initials: JsonNode): String? {
        val pagination = initials.path("pagination")
        if (pagination.isObject) {
            val next = pagination.path("next").takeIf { it.isNumber }?.asInt()
            val template = pagination.path("pageLinkTemplate").asText("")
            if (next != null && next > (declaredPage(initials) ?: 1) && template.contains("{#}")) return template.replace("{#}", next.toString())
        }
        // Category/home pages: paginationProps carries the template and the last page.
        val props = initials.path("layoutPage").path("paginationProps")
        if (!props.isObject) return null
        val template = props.path("pageLinkTemplate").asText("")
        val current = props.path("currentPageNumber").takeIf { it.isNumber }?.asInt() ?: return null
        val last = props.path("lastPageNumber").takeIf { it.isNumber }?.asInt() ?: return null
        if (current < last && template.contains("{#}")) return template.replace("{#}", (current + 1).toString())
        return null
    }

    // ---------------------------------------------------------------- detail

    fun parseVideo(
        initials: JsonNode?,
        pageUrl: String,
        mode: XhamsterMode,
        key: XhamsterCipher.Key? = XhamsterSession.embeddedPlayerKey(),
        preloadHls: String? = null,
    ): XhamsterVideoDetail? {
        val model = initials?.path("videoModel")
        if (model == null || !model.isObject || model.isMissingNode) return null
        val entity = initials.path("videoEntity").takeIf { it.isObject }
        val tagsNode = initials.path("videoTagsComponent").path("tags")

        val numericId = model.path("id").takeIf { it.isNumber }?.asText()
            ?: entity?.path("id")?.takeIf { it.isNumber }?.asText()
        val idHash = model.path("idHashSlug").asText("").takeIf { it.isNotBlank() }
            ?: initials.path("xplayerSettings").path("videoInfo").path("idHash").asText("")
                .takeIf { it.isNotBlank() }
        val title = firstNonBlank(
            model.path("title").asText(""),
            model.path("titleLocalized").asText(""),
            entity?.path("title")?.asText(""),
        ) ?: return null

        val author = model.path("author")
        val landing = model.path("landing")
        val uploader = firstNonBlank(author.path("name").asText(""), landing.path("name").asText(""))
        val uploaderUrl = firstNonBlank(
            author.path("pageURL").asText(""),
            landing.path("link").asText(""),
        )?.let { absoluteUrl(it, XhamsterUrls.SITE) }

        val groups = collectTags(tagsNode)
        val related = parseRelated(initials)
        val streams = collectStreams(initials, key, mode, preloadHls)

        return XhamsterVideoDetail(
            url = firstNonBlank(pageUrl, absoluteUrl(model.path("pageURL").asText(""), XhamsterUrls.SITE))
                ?: pageUrl,
            idHash = idHash,
            numericId = numericId,
            title = title,
            description = firstNonBlank(
                model.path("description").asText(""),
                entity?.path("description")?.asText(""),
            ),
            durationSeconds = model.path("duration").takeIf { it.isNumber }?.asInt()
                ?: entity?.path("duration")?.takeIf { it.isNumber }?.asInt(),
            thumbnail = firstNonBlank(
                model.path("thumbURL").asText(""),
                entity?.path("thumbBig")?.asText(""),
            )?.let { absoluteUrl(it, XhamsterUrls.SITE) },
            previewThumbnail = null,
            views = model.path("views").takeIf { it.isNumber }?.asLong(),
            uploadedAgo = entity?.path("dateAgo")?.asText("")?.takeIf { it.isNotBlank() },
            // `videoModel.orientation` is numeric; the entity carries the readable value.
            orientation = firstNonBlank(
                entity?.path("orientation")?.asText(""),
                model.path("orientation").asText("").takeUnless { it.toIntOrNull() != null },
            ),
            tags = groups.tags,
            categories = groups.categories,
            pornstars = groups.pornstars,
            uploader = uploader,
            uploaderUrl = uploaderUrl,
            streams = streams,
            related = related,
            downloadUrl = model.path("downloadFile").asText("").takeIf { it.isNotBlank() },
        )
    }

    data class TagGroups(
        val tags: List<String> = emptyList(),
        val categories: List<String> = emptyList(),
        val pornstars: List<String> = emptyList(),
    )

    /** Groups `videoTagsComponent.tags`; only names are kept, no invented metadata. */
    fun collectTags(tags: JsonNode?): TagGroups {
        if (tags == null || !tags.isArray) return TagGroups()
        val tagsOut = LinkedHashSet<String>()
        val categories = LinkedHashSet<String>()
        val pornstars = LinkedHashSet<String>()
        for (tag in tags) {
            val name = tag.path("name").asText("").trim()
            if (name.isEmpty()) continue
            when {
                tag.path("isPornstar").asBoolean(false) || tag.path("isCreator").asBoolean(false) ->
                    pornstars += name
                tag.path("isCategory").asBoolean(false) -> categories += name
                tag.path("isTag").asBoolean(false) -> tagsOut += name
                else -> Unit
            }
        }
        return TagGroups(tagsOut.toList(), categories.toList(), pornstars.toList())
    }

    /**
     * The detail page preloads the signed HLS master it is about to play:
     * `<link rel="preload" href="https://video-nss.xhcdn.com/...,<expiry>/...m3u8" as="fetch">`.
     * Unlike `xplayerSettings.sources` this value is not ciphered, it is the exact
     * URL the browser player requests right after load, and it carries a fresh
     * expiry for every page view. It is used as a first-class HLS source and as
     * a fallback when the ciphered sources cannot be decoded.
     */
    fun preloadHlsUrl(html: String?): String? {
        val text = html.orEmpty()
        for (tag in LINK_TAG.findAll(text)) {
            val value = tag.value
            if (!value.contains("rel=\"preload\"", ignoreCase = true)) continue
            if (!value.contains("as=\"fetch\"", ignoreCase = true)) continue
            val href = HREF.find(value)?.groupValues?.get(1)?.let(::decodeEntities) ?: continue
            if (href.contains(".m3u8", ignoreCase = true)) return absoluteUrl(href, XhamsterUrls.SITE)
        }
        return null
    }

    /** `layoutPage` / `searchResult` thumbnail lists used by category, home and search pages. */
    fun parseInitialsThumbs(initials: JsonNode?): List<XhamsterListingItem> {
        if (initials == null) return emptyList()
        val props = initials.path("layoutPage").path("videoListProps").path("videoThumbProps")
            .takeIf { it.isArray }
            ?: initials.path("searchResult").path("videoThumbProps")
                .takeIf { it.isArray }
            ?: return emptyList()
        return parseThumbList(props)
    }

    /** Recommendations from `relatedVideosComponent.videoTabInitialData.videoListProps.videoThumbProps`. */
    fun parseRelated(initials: JsonNode?): List<XhamsterListingItem> {
        val props = initials?.path("relatedVideosComponent")
            ?.path("videoTabInitialData")
            ?.path("videoListProps")
            ?.path("videoThumbProps")
        return parseThumbList(props)
    }

    fun parseThumbList(props: JsonNode?): List<XhamsterListingItem> {
        if (props == null || !props.isArray) return emptyList()
        val seen = HashSet<String>()
        return props.mapNotNull { item ->
            val type = item.path("videoType").asText("video")
            if (type.isNotBlank() && type != "video") return@mapNotNull null
            val id = item.path("id").takeIf { it.isNumber }?.asText() ?: return@mapNotNull null
            val url = absoluteUrl(item.path("pageURL").asText(""), XhamsterUrls.SITE) ?: return@mapNotNull null
            val title = firstNonBlank(item.path("title").asText(""), item.path("titleLocalized").asText(""))
                ?: return@mapNotNull null
            if (!seen.add(id)) return@mapNotNull null
            val duration = item.path("duration").takeIf { it.isNumber }?.asInt()
            val uploader = item.path("landing").path("name").asText("").takeIf { it.isNotBlank() }
            XhamsterListingItem(
                eid = id,
                url = url,
                title = title,
                thumbnail = firstNonBlank(
                    item.path("imageURL").asText(""),
                    item.path("thumbURL").asText(""),
                )?.let { absoluteUrl(it, XhamsterUrls.SITE) },
                // previewThumbURL is commonly a WebP image, not a video.
                videoPreview = previewVideoUrl(item.path("trailerURL").asText(""))
                    ?: previewVideoUrl(item.path("previewThumbURL").asText("")),
                durationSeconds = duration,
                views = item.path("views").takeIf { it.isNumber }?.asLong(),
                uploader = uploader,
            )
        }.distinctBy { it.eid }
    }

    // --------------------------------------------------------------- streams

    /**
     * Collects playable sources from `xplayerSettings.sources` (HLS + standard)
     * and `videoModel.sources`. Trailer, download templates and `videoModel.download`
     * are deliberately ignored: they are not the full video.
     */
    fun collectStreams(
        initials: JsonNode?,
        key: XhamsterCipher.Key?,
        mode: XhamsterMode,
        preloadHls: String? = null,
    ): List<XhamsterStream> {
        val sources = initials?.path("xplayerSettings")?.path("sources")
        val out = ArrayList<XhamsterStream>()
        val seen = HashSet<String>()

        fun emit(url: String?, type: XhamsterStreamType, quality: String, label: String, source: String) {
            if (url.isNullOrBlank()) return
            if (type == XhamsterStreamType.HLS && !url.contains(".m3u8", ignoreCase = true)) return
            if (type == XhamsterStreamType.MP4 && url.contains(".m3u8", ignoreCase = true)) return
            if (!seen.add(url)) return
            val height = Regex("""(\d{3,4})""").find(quality)?.groupValues?.get(1)?.toIntOrNull()
            out += XhamsterStream(url, type, quality, label, height, source)
        }

        // Signature-free preload first: it is the master the browser player uses.
        emit(preloadHls, XhamsterStreamType.HLS, "auto", "HLS preload", "page:preload")

        val hlsNode = sources?.path("hls")
        if (hlsNode != null && hlsNode.isObject) {
            for (codec in hlsNode.fieldNames().asSequence().toList()) {
                val entry = hlsNode.path(codec)
                if (!entry.isObject) continue
                emit(resolve(entry.path("url").asText(""), key), XhamsterStreamType.HLS, "auto", "HLS $codec", "xplayer:hls")
            }
        }

        val standard = sources?.path("standard")
        if (standard != null && standard.isObject) {
            for (codec in standard.fieldNames().asSequence().toList()) {
                val formats = standard.path(codec)
                if (!formats.isArray) continue
                for (format in formats) {
                    if (!format.isObject) continue
                    val quality = firstNonBlank(
                        format.path("quality").asText(""),
                        format.path("label").asText(""),
                    ) ?: "auto"
                    if (quality.equals("trailer", true)) continue
                    val url = resolve(format.path("url").asText(""), key) ?: continue
                    val type = if (url.contains(".m3u8", ignoreCase = true)) {
                        XhamsterStreamType.HLS
                    } else {
                        XhamsterStreamType.MP4
                    }
                    val normalized = normalizeQuality(quality)
                    emit(url, type, normalized ?: "auto", "standard $codec ${normalized.orEmpty()}".trim(), "xplayer:standard:$codec")
                }
            }
        }

        val modelSources = initials?.path("videoModel")?.path("sources")
        if (modelSources != null && modelSources.isObject) {
            for (codec in modelSources.fieldNames().asSequence().toList()) {
                if (codec.equals("download", true)) continue
                val formats = modelSources.path(codec)
                if (!formats.isObject) continue
                for (qualityName in formats.fieldNames().asSequence().toList()) {
                    val url = resolve(formats.path(qualityName).asText(""), key) ?: continue
                    val type = if (url.contains(".m3u8", ignoreCase = true)) {
                        XhamsterStreamType.HLS
                    } else {
                        XhamsterStreamType.MP4
                    }
                    val quality = normalizeQuality(qualityName) ?: "auto"
                    emit(url, type, quality, "$codec $quality", "videoModel:$codec")
                }
            }
        }

        // Highest resolution first; the page preload keeps the lead among the auto entries.
        return out.sortedWith(
            compareByDescending<XhamsterStream> { it.resolvedHeight ?: 0 }
                .thenBy { if (it.source == "page:preload") 0 else 1 },
        ).let { dedupeByQuality(it) }
    }

    /** One source per quality, keeping the first (highest ranked codec) of each. */
    private fun dedupeByQuality(streams: List<XhamsterStream>): List<XhamsterStream> {
        val automatic = streams.filter { it.resolvedHeight == null }
        val perHeight = LinkedHashMap<Int, XhamsterStream>()
        for (stream in streams.filter { it.resolvedHeight != null }) {
            val height = stream.resolvedHeight ?: continue
            val existing = perHeight[height]
            if (existing == null) {
                perHeight[height] = stream
            } else if (existing.type == XhamsterStreamType.MP4 && stream.type == XhamsterStreamType.HLS) {
                // Prefer the adaptive playlist for the same resolution.
                perHeight[height] = stream
            }
        }
        return (perHeight.values.toList() + automatic)
    }

    /**
     * Decodes one player source. The decoded value already carries the CDN host
     * the page chose; the signed path/query is passed through untouched.
     */
    internal fun resolve(raw: String, key: XhamsterCipher.Key?): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val decoded = XhamsterCipher.decode(text, key) ?: return null
        return when {
            decoded.startsWith("https://", true) || decoded.startsWith("http://", true) -> decoded
            decoded.startsWith("//") -> "https:$decoded"
            else -> null
        }
    }

    /** `720p` / `1080` / `auto`; the site sometimes omits the suffix. */
    fun normalizeQuality(value: String?): String? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        val numeric = Regex("""^\d{3,4}$""")
        return if (numeric.matches(text)) "${text}p" else text
    }

    // ------------------------------------------------------------ HLS master

    fun parseM3u8Master(text: String?, baseUrl: String): List<XhamsterHlsVariant> {
        val lines = text.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
        val variants = ArrayList<XhamsterHlsVariant>()
        for ((index, line) in lines.withIndex()) {
            if (!line.startsWith("#EXT-X-STREAM-INF")) continue
            val attributes = parseAttributeList(line.substringAfter(':'))
            val uri = lines.drop(index + 1).firstOrNull { !it.startsWith("#") } ?: continue
            val resolution = attributes["RESOLUTION"]
            val height = resolution?.substringAfter('x')?.toIntOrNull()
            variants += XhamsterHlsVariant(
                url = baseUrl.toHttpUrlOrNullCompat()?.resolve(uri)?.toString() ?: uri,
                quality = height?.let { "${it}p" } ?: attributes["NAME"] ?: "auto",
                height = height,
                bandwidth = (attributes["AVERAGE-BANDWIDTH"] ?: attributes["BANDWIDTH"])?.toLongOrNull(),
                codecs = attributes["CODECS"],
            )
        }
        return variants.sortedByDescending { it.height ?: 0 }
    }

    private fun parseAttributeList(body: String): Map<String, String> =
        Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""").findAll(body).mapNotNull { match ->
            val name = match.groupValues[1]
            val value = match.groupValues[2].trim().removeSurrounding("\"")
            name to value
        }.toMap()

    /** Variant playlist with relative segments resolved against the final playlist URL. */
    fun parseM3u8MediaUrls(text: String?, playlistUrl: String): List<String> {
        val base = playlistUrl.toHttpUrlOrNullCompat() ?: return emptyList()
        return text.orEmpty().lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { base.resolve(it)?.toString() }
    }

    // -------------------------------------------------------------- helpers

    fun parseDuration(value: String?): Int? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        text.toIntOrNull()?.let { return it }
        val parts = text.split(':').mapNotNull { it.trim().toIntOrNull() }
        if (parts.size != text.split(':').size) return null
        if (parts.isEmpty()) return null
        return parts.fold(0) { total, part -> total * 60 + part }
    }

    fun parseCount(value: String?): Long? {
        val text = value?.trim().orEmpty()
        val match = Regex("""([\d.,]+)\s*([kmb])?""", RegexOption.IGNORE_CASE).find(text) ?: return null
        val base = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val scale = when (match.groupValues[2].lowercase()) {
            "k" -> 1_000L
            "m" -> 1_000_000L
            "b" -> 1_000_000_000L
            else -> 1L
        }
        return (base * scale).toLong()
    }

    fun decodeEntities(value: String): String = value
        .replace(Regex("""&#x([0-9a-f]+);""", RegexOption.IGNORE_CASE)) {
            codePoint(it.groupValues[1].toInt(16))
        }
        .replace(Regex("""&#(\d+);""")) { codePoint(it.groupValues[1].toInt()) }
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&apos;", "'", ignoreCase = true)
        .replace("&#39;", "'", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)

    private fun codePoint(value: Int): String = String(Character.toChars(value))

    fun stripTags(value: String): String = decodeEntities(value.replace(Regex("""<[^>]*>"""), " "))
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun extractAttribute(html: String, attribute: Regex): String? =
        attribute.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }

    private fun absoluteUrl(value: String?, base: String): String? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        return when {
            text.startsWith("//") -> "https:$text"
            text.startsWith("http://", true) || text.startsWith("https://", true) -> text
            text.startsWith("/") -> base.toHttpUrlOrNull()?.resolve(text)?.toString()
            else -> null
        }
    }

    private fun firstNonBlank(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }?.trim()
}

/** Small helper so this file does not depend on cloudstream's `fixUrl` extension. */
private fun String.toHttpUrlOrNullCompat() = this.toHttpUrlOrNull()
