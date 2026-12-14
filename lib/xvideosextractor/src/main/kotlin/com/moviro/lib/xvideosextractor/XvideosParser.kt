package com.moviro.lib.xvideosextractor

import com.moviro.lib.core.jsonInstance
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Offline HTML parser for the public xvideos.com pages.
 *
 * The markup is server-rendered, so both the listing cards and the player URLs
 * are plain HTML/JS. Everything here is pure: no network, no Android APIs, so
 * the behaviour can be verified against sanitized fixtures.
 */
object XvideosParser {
    const val SITE = "https://www.xvideos.com"

    private val BLOCK_START = Regex(
        """<div\b[^>]*\bid="video(?:[_-]thumb)?[-_][a-z0-9]{4,}"[^>]*>""",
        RegexOption.IGNORE_CASE,
    )
    private val ANCHOR = Regex("""<a\b([^>]*)>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
    private val DURATION = Regex("""<span class="duration">([^<]*)</span>""", RegexOption.IGNORE_CASE)
    private val VIEWS_COUNT = Regex("""class="views-count"[^>]*>([^<]*)<""", RegexOption.IGNORE_CASE)
    private val LEGACY_META = Regex("""<(?:p|div)\b[^>]*class="(?:metadata|video-metadata)"[^>]*>([\s\S]*?)</(?:p|div)>""", RegexOption.IGNORE_CASE)
    private val DURATION_VIEWS = Regex("""([\d.,]+\s*[KMB]?)\s*Views?""", RegexOption.IGNORE_CASE)
    private val DATA_VIDEO = Regex("""data-video='([\s\S]*?)'""", RegexOption.IGNORE_CASE)
    private val THUMB_SRC = Regex("""data-src="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val H2_TITLE = Regex("""<h2\b[^>]*class="[^"]*\bpage-title\b[^"]*"[^>]*>([\s\S]*?)</h2>""", RegexOption.IGNORE_CASE)
    private val OG_IMAGE = Regex("""<meta\b[^>]*property="og:image"[^>]*>""", RegexOption.IGNORE_CASE)
    private val OG_DURATION = Regex("""property="og:duration"\s+content="(\d+)"""", RegexOption.IGNORE_CASE)
    private val META_DESCRIPTION = Regex("""<meta\b[^>]*name="description"[^>]*>""", RegexOption.IGNORE_CASE)
    private val JSON_LD = Regex("""<script\b[^>]*type="application/ld\+json"[^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE)
    private val TAGS = Regex("""<a\b([^>]*class="[^"]*\bis-keyword\b[^"]*"[^>]*)>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)

    private val ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "hellip" to "…", "ndash" to "–", "mdash" to "—", "rsquo" to "’", "lsquo" to "‘",
        "ldquo" to "“", "rdquo" to "”", "middot" to "·", "bull" to "•",
    )

    fun decodeEntities(value: String?): String {
        val source = value ?: return ""
        return Regex("""&(#x?[0-9a-f]+|[a-z][a-z0-9]*);""", RegexOption.IGNORE_CASE).replace(source) { match ->
            val code = match.groupValues[1]
            if (code.startsWith("#")) {
                val hex = code.length > 1 && (code[1] == 'x' || code[1] == 'X')
                val point = runCatching {
                    if (hex) code.substring(2).toInt(16) else code.substring(1).toInt(10)
                }.getOrNull()
                if (point != null && point > 0) String(Character.toChars(point)) else match.value
            } else {
                ENTITIES[code.lowercase()] ?: match.value
            }
        }
    }

    fun stripTags(value: String?): String = decodeEntities((value ?: "").replace(Regex("<[^>]*>"), " "))
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun attr(tag: String?, name: String): String? {
        if (tag.isNullOrBlank()) return null
        val match = Regex("""\b$name\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE).find(tag)
            ?: return null
        return decodeEntities(match.groupValues[1].ifEmpty { match.groupValues[2] })
    }

    /** Resolve any relative URL without restricting the host (thumbnails live on CDNs). */
    fun resolveUrl(value: String?, base: String): String? {
        val raw = decodeEntities(value).trim()
        if (raw.isEmpty()) return null
        if (raw.startsWith("data:", true)) return null
        return when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
            else -> base.toHttpUrlOrNull()?.resolve(raw)?.toString()
        }
    }

    /** Only explicit video-preview fields are candidates; poster/sprite fields never enter here.
     * Unknown/extensionless formats remain absent until their media protocol is verified.
     */
    fun videoPreview(value: String?, base: String = SITE): String? {
        val resolved = resolveUrl(value, base) ?: return null
        val url = resolved.toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (!url.encodedPath.lowercase().let { it.endsWith(".mp4") || it.endsWith(".webm") }) return null
        return resolved
    }

    /** Listing pagination must stay on the public site, never follow an arbitrary card URL. */
    private fun listingPageUrl(value: String?, base: String = SITE): String? {
        val resolved = resolveUrl(value, base) ?: return null
        val url = resolved.toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (url.host != "xvideos.com" && !url.host.endsWith(".xvideos.com")) return null
        return resolved
    }

    fun absoluteVideoUrl(value: String?, base: String = SITE): String? {
        val resolved = resolveUrl(value, base) ?: return null
        val url = resolved.toHttpUrlOrNull() ?: return null
        val host = url.host.lowercase()
        if (host != "xvideos.com" && !host.endsWith(".xvideos.com")) return null
        if (!url.encodedPath.contains("/video.") && !url.encodedPath.contains("/video/")) return null
        return resolved
    }

    fun parseCount(value: String?): Long? {
        val text = (value ?: "").replace(Regex("\\s+"), "").replace(",", "")
        val match = Regex("""^([\d.]+)\s*([KMB])?""", RegexOption.IGNORE_CASE).find(text) ?: return null
        val number = match.groupValues[1].toDoubleOrNull() ?: return null
        val factor = when (match.groupValues[2].uppercase()) {
            "K" -> 1_000L
            "M" -> 1_000_000L
            "B" -> 1_000_000_000L
            else -> 1L
        }
        return (number * factor).toLong()
    }

    fun parseDurationSeconds(value: String?): Int? {
        val text = (value ?: "").lowercase()
        var total = 0
        Regex("""(\d+)\s*h""").find(text)?.let { total += it.groupValues[1].toInt() * 3600 }
        Regex("""(\d+)\s*m(?:in)?""").find(text)?.let { total += it.groupValues[1].toInt() * 60 }
        Regex("""(\d+)\s*s(?:ec)?""").find(text)?.let { total += it.groupValues[1].toInt() }
        return total.takeIf { it > 0 }
    }

    private fun thumbBlocks(html: String): List<String> {
        val starts = BLOCK_START.findAll(html).map { it.range.first }.toList()
        if (starts.isEmpty()) return emptyList()
        return starts.mapIndexed { index, start ->
            val end = starts.getOrNull(index + 1) ?: html.length
            html.substring(start, end)
        }
    }

    fun parseListing(html: String, baseUrl: String = SITE): XvideosListing {
        val seen = mutableSetOf<String>()
        val items = thumbBlocks(html).mapNotNull { parseThumb(it, baseUrl) }
            .filter { seen.add(it.eid.lowercase()) }
        val pagination = parsePagination(html)
        return XvideosListing(
            items = items,
            page = pagination.page,
            totalPages = pagination.totalPages,
            hasNext = pagination.hasNext,
        )
    }

    private fun parseThumb(block: String, baseUrl: String): XvideosListingItem? {
        val headEnd = block.indexOf('>')
        val head = if (headEnd >= 0) block.substring(0, headEnd + 1) else block
        val headId = attr(head, "id").orEmpty()
        val dataVideo = DATA_VIDEO.find(block)?.groupValues?.get(1)?.let { raw ->
            runCatching { jsonInstance.readTree(decodeEntities(raw)) }.getOrNull()
        }
        val eid = dataVideo?.get("id")?.asText()?.takeIf { it.isNotBlank() }
            ?: attr(head, "data-eid")?.takeIf { it.isNotBlank() }
            ?: Regex("""video(?:[_-]thumb)?[-_](.+)$""", RegexOption.IGNORE_CASE).find(headId)?.groupValues?.get(1)
            ?: return null

        val linkTag = Regex("""<a\b[^>]*href="([^"]*video\.[^"]*)"[^>]*>""", RegexOption.IGNORE_CASE).find(block)?.value
            ?: return null
        val url = absoluteVideoUrl(attr(linkTag, "href"), baseUrl) ?: return null

        val titleFromAnchor = Regex("""\btitle="([^"]*)"""", RegexOption.IGNORE_CASE).find(linkTag)?.groupValues?.get(1)
        val titleFromText = Regex(
            """<(?:div|p|span)\b[^>]*class="title"[^>]*>([\s\S]*?)</(?:div|p|span)>""",
            RegexOption.IGNORE_CASE,
        ).find(block)?.groupValues?.get(1)
        val title = stripTags(titleFromAnchor ?: titleFromText)
        if (title.isBlank()) return null

        val durationText = DURATION.find(block)?.groupValues?.get(1)?.let(::stripTags)
        val viewsText = VIEWS_COUNT.find(block)?.groupValues?.get(1)
            ?: LEGACY_META.find(block)?.let { stripTags(it.groupValues[1]) }
                ?.let { DURATION_VIEWS.find(it)?.groupValues?.get(1) }
        val uploader = Regex("""<a\b[^>]*class="name"[^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
            .find(block)?.groupValues?.get(1)?.let(::stripTags)
            ?: Regex("""<span class=['"]name['"]>([^<]*)</span>""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.let(::stripTags)
        val thumbnail = THUMB_SRC.find(block)?.groupValues?.get(1)?.let { resolveUrl(it, SITE) }
        val numericId = attr(head, "data-id")?.toLongOrNull()
            ?: Regex("""data-videoid="(\d+)"""", RegexOption.IGNORE_CASE).find(block)?.groupValues?.get(1)?.toLongOrNull()

        return XvideosListingItem(
            eid = eid,
            numericId = numericId,
            url = url,
            title = title,
            thumbnail = thumbnail,
            videoPreview = videoPreview(attr(block, "data-pvv"), baseUrl)
                ?: videoPreview(dataVideo?.get("previewVideo")?.takeIf { it.isTextual }?.asText(), baseUrl),
            duration = durationText?.takeIf { it.isNotBlank() },
            durationSeconds = parseDurationSeconds(durationText),
            views = parseCount(viewsText),
            uploader = uploader?.takeIf { it.isNotBlank() },
        )
    }

    fun parsePagination(html: String): XvideosPagination {
        val containers = Regex(
            """<div\b[^>]*class="[^"]*\bpagination\b[^"]*"[^>]*>([\s\S]*?)</div>""",
            RegexOption.IGNORE_CASE,
        ).findAll(html).map { it.groupValues[1] }.toList()
        val scope = if (containers.isEmpty()) html else containers.joinToString("\n")

        var activePage: Int? = null
        var activeFallback: Int? = null
        var totalPages: Int? = null
        var nextUrl: String? = null
        val dataPages = mutableListOf<Triple<Int, Boolean, String?>>()

        for (match in ANCHOR.findAll(scope)) {
            val attrs = match.groupValues[1]
            val label = stripTags(match.groupValues[2])
            val classes = attr(attrs, "class").orEmpty()
            val current = Regex("""\b(?:active|current)\b""", RegexOption.IGNORE_CASE).containsMatchIn(classes)
            attr(attrs, "data-page")?.toIntOrNull()?.takeIf { it >= 0 }?.let {
                dataPages += Triple(it, current, attr(attrs, "href")?.takeIf { href -> href.isNotBlank() && href != "#" }?.let { href -> listingPageUrl(href) })
                totalPages = maxOf(totalPages ?: 0, it + 1)
                if (current) activePage = it + 1
            }
            val numeric = label.toIntOrNull()
            if (numeric != null) {
                activeFallback = activeFallback ?: 1
                if (Regex("""\b(?:active|current)\b""", RegexOption.IGNORE_CASE).containsMatchIn(classes)) activePage = numeric
                if (Regex("""\blast-page\b""", RegexOption.IGNORE_CASE).containsMatchIn(classes)) totalPages = numeric
            }
            if (Regex("""\bnext-page\b""", RegexOption.IGNORE_CASE).containsMatchIn(classes)) {
                val href = attr(attrs, "href")?.takeIf { it.isNotBlank() && it != "#" }
                nextUrl = href?.let { listingPageUrl(it) }
            }
        }

        if (nextUrl == null) {
            val active = dataPages.firstOrNull { it.second }
            if (active != null) nextUrl = dataPages.firstOrNull { it.first == active.first + 1 }?.third
        }
        return XvideosPagination(
            page = activePage ?: activeFallback ?: 1,
            totalPages = totalPages,
            nextPageUrl = nextUrl,
        )
    }

    fun parsePlayer(html: String): XvideosPlayerConfig {
        fun pick(pattern: Regex): String? = pattern.find(html)?.groupValues?.get(1)
            ?.let { decodeEntities(it).replace("\\/", "/") }
            ?.takeIf { it.isNotBlank() }

        return XvideosPlayerConfig(
            title = pick(Regex("""setVideoTitle\('((?:[^'\\]|\\.)*)'\)""")),
            eid = pick(Regex("""setEncodedIdVideo\('([^']+)'\)""")),
            uploader = pick(Regex("""setUploaderName\('((?:[^'\\]|\\.)*)'\)""")),
            numericId = pick(Regex("""HTML5Player\(\s*'[^']*'\s*,\s*'(\d+)'"""))?.toLongOrNull(),
            thumbnail = pick(Regex("""setThumbUrl\('([^']+)'\)""")),
            mp4Low = pick(Regex("""setVideoUrlLow\('([^']+)'\)""")),
            mp4High = pick(Regex("""setVideoUrlHigh\('([^']+)'\)""")),
            hls = pick(Regex("""setVideoHLS\('([^']+)'\)""")),
        )
    }

    fun parseVideo(html: String, url: String): XvideosVideoDetail {
        val player = parsePlayer(html)
        val meta = parsePageMeta(html)
        val headingHtml = H2_TITLE.find(html)?.groupValues?.get(1).orEmpty()
        val cleanHeading = headingHtml.replace(
            Regex(
                """<span\b[^>]*class="(?:duration|video-hd-mark|video-cc-mark)"[^>]*>[\s\S]*?</span>""",
                RegexOption.IGNORE_CASE,
            ),
            "",
        )
        val heading = stripTags(cleanHeading)
        val title = heading.ifBlank { player.title.orEmpty() }.ifBlank { meta.title.orEmpty() }
        val durationText = DURATION.find(html)?.groupValues?.get(1)?.let(::stripTags)
        val durationSeconds = OG_DURATION.find(html)?.groupValues?.get(1)?.toIntOrNull()
            ?: parseDurationSeconds(durationText)
            ?: parseIsoDuration(html)
        val viewsBlock = Regex("""id="v-views"[^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.let(::stripTags)
        val viewsText = viewsBlock?.let { Regex("""([\d.,]+\s*[KMB]?)""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
        val uploader = player.uploader ?: run {
            val block = Regex("""<li\b[^>]*class="main-uploader"[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1).orEmpty()
            Regex("""<span\b[^>]*class="name"[^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)?.let(::stripTags)
        }
        val tags = TAGS.findAll(html).mapNotNull { match ->
            stripTags(match.groupValues[2]).takeIf { it.isNotBlank() }
        }.distinct().toList()
        val thumbnail = player.thumbnail
            ?: OG_IMAGE.find(html)?.let { attr(it.value, "content") }
            ?: meta.image
        val eid = player.eid ?: Regex("""video\.([a-z0-9]+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.get(1)
        val numericId = player.numericId
            ?: Regex("""data-id="(\d{4,})"""").find(html)?.groupValues?.get(1)?.toLongOrNull()

        return XvideosVideoDetail(
            url = meta.canonical ?: url,
            title = title,
            description = meta.description,
            durationSeconds = durationSeconds,
            thumbnail = thumbnail,
            uploader = uploader?.takeIf { it.isNotBlank() },
            views = parseCount(viewsText),
            tags = tags,
            eid = eid,
            numericId = numericId,
            player = player,
            streams = XvideosStreams(
                hlsUrl = player.hls,
                hlsVariants = emptyList(),
                mp4High = player.mp4High,
                mp4Low = player.mp4Low,
            ),
            related = parseRelated(html),
        )
    }

    private fun parseIsoDuration(html: String): Int? {
        for (script in JSON_LD.findAll(html)) {
            val raw = decodeEntities(script.groupValues[1]).replace("&quot;", "\"")
            val node = runCatching { jsonInstance.readTree(raw) }.getOrNull() ?: continue
            val video = if (node.isArray) {
                node.firstOrNull { it.get("@type")?.asText() == "VideoObject" }
            } else if (node.get("@type")?.asText() == "VideoObject") node else null
            val duration = video?.get("duration")?.asText() ?: continue
            val match = Regex("""P(?:(\d+)D)?T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""", RegexOption.IGNORE_CASE)
                .find(duration) ?: continue
            val total = match.groupValues[1].toIntOrNull().orZero() * 86400 +
                match.groupValues[2].toIntOrNull().orZero() * 3600 +
                match.groupValues[3].toIntOrNull().orZero() * 60 +
                match.groupValues[4].toIntOrNull().orZero()
            if (total > 0) return total
        }
        return null
    }

    private fun Int?.orZero(): Int = this ?: 0

    private data class PageMeta(val title: String?, val description: String?, val canonical: String?, val image: String?)

    private fun parsePageMeta(html: String): PageMeta {
        val titleTag = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
        val heading = Regex("""<h1\b[^>]*>([\s\S]*?)</h1>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
        val title = stripTags(heading).ifBlank {
            stripTags(titleTag).replace(Regex("""\s*-\s*XVIDEOS\.COM$""", RegexOption.IGNORE_CASE), "")
        }.ifBlank { null }
        val canonical = Regex("""<link\b[^>]*rel="canonical"[^>]*>""", RegexOption.IGNORE_CASE)
            .find(html)?.let { attr(it.value, "href") }?.let { resolveUrl(it, SITE) }
        val description = META_DESCRIPTION.find(html)?.let { attr(it.value, "content") }
        val image = OG_IMAGE.find(html)?.let { attr(it.value, "content") }?.let { resolveUrl(it, SITE) }
        return PageMeta(title, description?.takeIf { it.isNotBlank() }, canonical, image)
    }

    fun parseRelated(html: String): List<XvideosListingItem> {
        val marker = html.indexOf("var video_related")
        if (marker < 0) return emptyList()
        val bracket = html.indexOf('[', marker)
        if (bracket < 0) return emptyList()
        val raw = readJsonValue(html, bracket) ?: return emptyList()
        val array = runCatching { jsonInstance.readTree(raw.replace("\\/", "/")) }.getOrNull() ?: return emptyList()
        if (!array.isArray) return emptyList()
        return array.mapNotNull { node ->
            val eid = node.get("eid")?.asText()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val url = absoluteVideoUrl(node.get("u")?.asText()) ?: return@mapNotNull null
            val title = node.get("tf")?.asText()?.takeIf { it.isNotBlank() }
                ?: node.get("t")?.asText()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val duration = node.get("d")?.asText()?.takeIf { it.isNotBlank() }
            XvideosListingItem(
                eid = eid,
                numericId = node.get("id")?.asText()?.toLongOrNull(),
                url = url,
                title = title,
                thumbnail = node.get("i")?.asText()?.let { resolveUrl(it, SITE) },
                videoPreview = videoPreview(node.get("ipu")?.takeIf { it.isTextual }?.asText()),
                duration = duration,
                durationSeconds = parseDurationSeconds(duration),
                views = parseCount(node.get("n")?.asText()),
                uploader = node.get("pn")?.asText()?.takeIf { it.isNotBlank() },
            )
        }
    }

    /** Reads a JSON array/object that starts at [start] without being confused by strings. */
    private fun readJsonValue(text: String, start: Int): String? {
        var depth = 0
        var inString = false
        var quote = ' '
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == quote -> inString = false
                }
                continue
            }
            if (char == '"' || char == '\'') {
                inString = true
                quote = char
                continue
            }
            if (char == '[' || char == '{') depth += 1
            else if (char == ']' || char == '}') {
                depth -= 1
                if (depth == 0) return text.substring(start, index + 1)
            }
        }
        return null
    }

    /** Master/media playlist into quality variants, keeping the signed query intact. */
    fun parseHls(text: String, baseUrl: String): List<XvideosHlsVariant> {
        val variants = mutableListOf<XvideosHlsVariant>()
        var pending: Triple<String?, Int?, Long?>? = null
        for (line in text.split(Regex("\\r?\\n")).map { it.trim() }.filter { it.isNotEmpty() }) {
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                val attrs = line.substringAfter(':')
                val resolution = Regex("""RESOLUTION=(\d+)x(\d+)""", RegexOption.IGNORE_CASE).find(attrs)
                val height = resolution?.groupValues?.get(2)?.toIntOrNull()
                val name = Regex("""NAME="([^"]+)"""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.get(1)
                val bandwidth = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
                    .find(attrs)?.groupValues?.get(1)?.toLongOrNull()
                pending = Triple(name, height, bandwidth)
                continue
            }
            if (line.startsWith("#")) continue
            val attrs = pending ?: continue
            pending = null
            val url = resolveUrl(line, baseUrl) ?: continue
            val (name, height, bandwidth) = attrs
            variants.add(XvideosHlsVariant(url, name ?: heightQuality(height) ?: "Auto", height, bandwidth))
        }
        return variants.sortedWith(
            compareByDescending<XvideosHlsVariant> { it.height ?: 0 }.thenByDescending { it.bandwidth ?: 0L },
        )
    }

    private fun heightQuality(height: Int?): String? = height?.takeIf { it > 0 }?.let { "${it}p" }

    /** Canonical absolute video URL from any URL/eid/numeric id accepted by the site. */
    fun normalizeVideoUrl(value: String): String {
        val text = value.trim()
        require(text.isNotEmpty()) { "XVideos video URL is empty" }
        if (text.all { it.isDigit() } && text.length >= 4) return "$SITE/video.$text"
        if (Regex("""^/?video\.([a-z0-9]+)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            val path = text.substringBefore('?')
            return "$SITE/${path.removePrefix("/")}"
        }
        if (Regex("""^[a-z0-9]{6,16}$""", RegexOption.IGNORE_CASE).matches(text)) return "$SITE/video.$text"
        val resolved = resolveUrl(text, SITE) ?: throw IllegalArgumentException("Invalid XVideos video URL")
        val url = resolved.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid XVideos video URL")
        val host = url.host.lowercase()
        require(host == "xvideos.com" || host.endsWith(".xvideos.com")) { "Not an xvideos.com URL" }
        require(url.encodedPath.contains("/video.") || url.encodedPath.contains("/video/")) { "Not an xvideos.com video URL" }
        return resolved
    }
}

/** Builds the site URLs the way the toolkit does, including its different page indexes. */
object XvideosUrls {
    const val SITE = XvideosParser.SITE
    const val SEARCH_SORTS = "relevance,uploaddate,rating,length,views,random"
    const val SEARCH_DATES = "all,today,week,month,year"

    fun listingUrl(
        kind: XvideosListingKind,
        mode: XvideosMode = XvideosMode.STRAIGHT,
        page: Int = 1,
        query: String = "",
        tag: String = "",
        period: String = "",
        sort: String? = null,
        date: String? = null,
    ): String {
        val safePage = page.coerceAtLeast(1)
        return when (kind) {
            XvideosListingKind.SEARCH -> {
                val builder = SITE.toHttpUrlOrNull()!!.newBuilder()
                    .addQueryParameter("k", query)
                if (safePage > 1) builder.addQueryParameter("p", (safePage - 1).toString())
                if (!sort.isNullOrBlank()) builder.addQueryParameter("sort", sort)
                if (!date.isNullOrBlank() && date != "all") builder.addQueryParameter("datef", date)
                builder.build().toString()
            }
            XvideosListingKind.TAG -> {
                val slug = normalizeTag(tag)
                "$SITE/tags/$slug" + if (safePage > 1) "/${safePage - 1}" else ""
            }
            XvideosListingKind.BEST -> {
                "$SITE/best/$period" + if (safePage > 1) "/${safePage - 1}" else ""
            }
            XvideosListingKind.HOME -> SITE + mode.pagePath(safePage)
        }
    }

    fun switchUrl(next: XvideosMode, from: XvideosMode): String =
        "$SITE/switch-sexual-orientation/${next.id}/${from.id}"

    fun normalizeTag(tag: String): String = tag.trim().lowercase()
        .removePrefix("/tags/")
        .replace(Regex("\\s+"), "-")

    fun currentMonthMillis(now: Long = System.currentTimeMillis()): String {
        val calendar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = now }
        return "%04d-%02d".format(calendar.get(java.util.Calendar.YEAR), calendar.get(java.util.Calendar.MONTH) + 1)
    }
}

enum class XvideosListingKind { HOME, SEARCH, TAG, BEST }
