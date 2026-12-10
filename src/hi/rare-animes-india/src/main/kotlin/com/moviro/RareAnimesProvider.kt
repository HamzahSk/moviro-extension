package com.moviro

import com.moviro.lib.remotedomains.FirebaseDomainHelper
import com.moviro.lib.rareanimesindia.*

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.util.UUID

class RareAnimesProvider : MainAPI() {
    private val playback = RareAnimesProviderPlayback()
    override var mainUrl = "https://$MAIN_HOST"
    override var name = "Rare Toons India"
    override var lang = "hi"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Anime, TvType.Cartoon, TvType.TvSeries, TvType.Movie)

    private val EPISODE_HEADER = Regex("""^(?:Episode|EP)\s*[.\-]?\s*(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val SEASON_MARKER = Regex("""^\s*Seasons?\s*[-\u2013:.]?\s*(\d{1,2})\s*$""", RegexOption.IGNORE_CASE)
    override val mainPage = mainPageOf(
        "hindi-dub" to "Hindi Dub",
        "cartoon-network" to "Cartoon Network",
        "disney-xd" to "Disney XD",
        "hungama" to "Hungama",
        "marvel-hq" to "Marvel HQ",
        "pokemon" to "Pokemon"
    )

    private fun isSiteLink(url: String): Boolean {
        val host = try {
            android.net.Uri.parse(url).host
        } catch (_: Exception) { null } ?: return false
        val base = try {
            android.net.Uri.parse(mainUrl).host
        } catch (_: Exception) { null }
        return host == base || host == MAIN_HOST || host == LEGACY_HOST ||
            host == MAIN_HOST.removePrefix("www.") || host == LEGACY_HOST.removePrefix("www.")
    }

    private fun parseListings(html: String): List<PageEntry> {
        val doc = Jsoup.parse(html)
        return doc.select("article").mapNotNull { art ->
            val link = art.selectFirst("h2.entry-title a, .entry-title a")?.attr("abs:href")
            if (link.isNullOrBlank() || !isSiteLink(link)) return@mapNotNull null
            val title = art.selectFirst("h2.entry-title, .entry-title")?.text()?.trim()
                ?: return@mapNotNull null
            val poster = art.selectFirst("img")?.let { img ->
                val src = img.attr("src").ifBlank { img.attr("data-src") }
                when {
                    src.startsWith("//") -> "https:$src"
                    src.startsWith("http") -> src
                    else -> null
                }
            }
            PageEntry(title, link, poster)
        }.distinctBy { it.url }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        mainUrl = FirebaseDomainHelper.getDomain("rareanimes") ?: mainUrl
        return try {
            val url = if (page <= 1) "$mainUrl/category/${request.data}/"
            else "$mainUrl/category/${request.data}/page/$page/"
            val response = raiGet(url)
            val entries = parseListings(response.text)
            val items = entries.map {
                newMovieSearchResponse(it.title, it.url, TvType.Anime) {
                    this.posterUrl = it.poster
                }
            }
            newHomePageResponse(request.name, items, hasNext = entries.isNotEmpty())
        } catch (_: Exception) {
            newHomePageResponse(request.name, emptyList(), hasNext = false)
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        if (query.isBlank()) return emptyList()
        mainUrl = FirebaseDomainHelper.getDomain("rareanimes") ?: mainUrl
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val results = mutableListOf<PageEntry>()
            for (pageNum in 1..3) {
                val url = if (pageNum == 1) "$mainUrl/?s=$encoded"
                else "$mainUrl/page/$pageNum/?s=$encoded"
                val response = raiGet(url)
                val entries = parseListings(response.text)
                if (entries.isEmpty()) break
                results.addAll(entries)
            }
            results.distinctBy { it.url }.map {
                newMovieSearchResponse(it.title, it.url, TvType.Anime) {
                    this.posterUrl = it.poster
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun dubKeyOf(text: String): String {
        val t = " $text ".lowercase()
        val isCn = t.contains("cartoon network") || t.contains("caroon network") ||
            t.contains("cn dub") || Regex("""[\s(\[-]cn[)\],\s–-]""").containsMatchIn(t)
        val isXd = t.contains("hungama") || t.contains("disney xd") || t.contains("marvel hq")
        if (isCn && isXd) return ""
        if (isCn) return "cn"
        if (isXd) return "xd"
        val langs = listOf(
            "tamil" to "ta", "telugu" to "te", "english" to "en",
            "bengali" to "be", "hindi" to "hi"
        ).filter { t.contains(it.first) }.map { it.second }.distinct()
        return when (langs.size) {
            1 -> langs.first()
            0 -> ""
            else -> "multi"
        }
    }

    private fun dubLabel(key: String): String {
        return when (key) {
            "cn" -> "Hindi (Cartoon Network)"
            "xd" -> "Hindi (Hungama XD)"
            "hi" -> "Hindi"
            "ta" -> "Tamil"
            "te" -> "Telugu"
            "en" -> "English"
            "be" -> "Bengali"
            "multi" -> "Multi Audio"
            else -> "Main"
        }
    }

    private fun extractSources(doc: Document): List<SourceRef> {
        val content = doc.selectFirst("div.entry-content") ?: return emptyList()
        val sources = mutableListOf<SourceRef>()
        var context = ""
        val all: List<Element> = content.allElements
        for (el in all) {
            when (el.tagName()) {
                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    val t = el.text().trim()
                    if (t.isNotBlank()) context = t
                }
                "a" -> {
                    if (isProseRow(el)) continue
                    val href = el.attr("abs:href")
                    val text = el.text().trim()
                    if (isInfoLabel(text) || (text.isBlank() && isInfoLabel(context))) continue
                    when {
                        href.contains("$STORE_HOST/archives/") ->
                            sources.add(SourceRef(text.ifBlank { context }, href, "archive", dubKeyOf(context)))
                        href.contains("$CODEDEW_HOST/zipper/") ->
                            sources.add(SourceRef(text.ifBlank { context }, href, "zipper", dubKeyOf(context)))
                        href.contains("$CODEDEW_HOST/zipcloud/") ->
                            sources.add(SourceRef(text.ifBlank { context }, href, "zipcloud", dubKeyOf(context)))
                    }
                }
            }
        }
        return sources.distinctBy { it.url }
    }

    // bare links inside long paragraphs are seo keyword links, real buttons are always bracket wrapped
    private fun isProseRow(a: Element): Boolean {
        val row = blockRowOf(a)
        val tag = row.tagName().lowercase()
        if (tag == "p" || tag == "li") {
            if (row.text().length <= 80) return false
            val html = row.html()
            val total = Regex("""<a\s""").findAll(html).count()
            val wrapped = Regex("""\[\s*<a\s""").findAll(html).count()
            return total == 0 || wrapped != total
        }
        return false
    }

    private fun blockRowOf(a: Element): Element {
        var cur = a
        while (true) {
            val parent = cur.parent() ?: return cur
            when (parent.tagName().lowercase()) {
                "p", "li", "h1", "h2", "h3", "h4", "h5", "h6" -> return parent
            }
            cur = parent
        }
    }

    private fun archiveSourceName(title: String, fallback: String): String {
        val t = title.lowercase()
        return when {
            t.contains("multiquality") -> "WatchMultiQuality"
            t.contains("hubcloud") -> "HubCloud"
            t.contains("watchnow") -> "WatchNow"
            else -> fallback.ifBlank { "Watch" }
        }
    }

    // linker pages sometimes label every row with the button name instead of the episode
    private fun isSourceLabel(name: String): Boolean {
        return when (name.trim().lowercase()) {
            "multiquality", "watchmultiquality", "watchmultquality", "quickmulti", "watchnow",
            "watchbeta", "hubcloud", "gofile", "mega", "zip", "download", "watch", "dlbeta" -> true
            else -> false
        }
    }

    // the site hides dead ad redirects behind info headings, they never resolve to a file
    private fun isInfoLabel(name: String): Boolean {
        return when (name.trim().lowercase().removeSuffix(":")) {
            "movie info", "movies info", "series info", "cartoon series info", "anime info" -> true
            else -> false
        }
    }

    private fun parseArchiveEpisodes(html: String): List<Pair<String, String>> {
        val doc = Jsoup.parse(html)
        val content = doc.selectFirst("div.entry-content") ?: doc.body() ?: return emptyList()
        return content.select("a[href]").mapNotNull { a ->
            val href = a.attr("abs:href")
            val text = a.text().trim()
            val isCodedew = href.contains("$CODEDEW_HOST/zipper/") ||
                    href.contains("$CODEDEW_HOST/zipcloud/")
            if (isCodedew && text.isNotBlank()) text to href else null
        }.distinctBy { it.second }
    }

    private fun languageFromText(text: String): String {
        val t = text.lowercase()
        return when {
            t.contains("telugu") -> "Telugu"
            t.contains("tamil") -> "Tamil"
            t.contains("bengali") -> "Bengali"
            t.contains("english") || t.contains(" eng") -> "English"
            t.contains("hindi") -> "Hindi"
            else -> ""
        }
    }

    private val ROW_BLOCK_TAGS = setOf(
        "p", "div", "ul", "ol", "li", "table", "thead", "tbody", "tr", "td", "th",
        "blockquote", "section", "article", "figure",
        "h1", "h2", "h3", "h4", "h5", "h6"
    )

    // posts wrap their episode rows in arbitrary containers, the parser needs the rows flat
    private fun contentRows(content: Element): List<Element> {
        val rows = mutableListOf<Element>()
        fun walk(el: Element) {
            for (child in el.children()) {
                if (!ROW_BLOCK_TAGS.contains(child.tagName())) {
                    rows.add(child)
                    continue
                }
                if (child.children().any { ROW_BLOCK_TAGS.contains(it.tagName()) }) {
                    walk(child)
                } else {
                    rows.add(child)
                }
            }
        }
        walk(content)
        return rows
    }

    private val ROW_TAIL_NOISE = Regex(
        """\s*[-\u2013]\s*(?:Download|Watch(?:/Download)?|Download/Watch|Online)\s*$""",
        RegexOption.IGNORE_CASE
    )

    private fun cleanRowContext(context: String): String {
        return ROW_TAIL_NOISE.replace(context, "").replace(Regex("""\s+"""), " ").trim(' ', '-', ':', '|')
    }

    private fun isBatchLabel(name: String): Boolean {
        val t = name.lowercase()
        return t.contains("zip") || t.contains("batch") || t.contains("all episode")
    }

    // a page whose rows repeat the same server set is an un-numbered episode list,
    // one row per episode, otherwise the rows are alternate servers of a single file
    private fun rowsAsEpisodes(rows: List<DirectRow>): List<DirectEpisode>? {
        if (rows.size < 3) return null
        val signatures = mutableSetOf<String>()
        var repeated = false
        for (row in rows) {
            val sig = row.variants.sortedBy { it.n }.joinToString("|") { it.n.substringAfterLast(' ') }
            if (!signatures.add(sig)) repeated = true
        }
        if (!repeated) return null
        val counters = HashMap<Int, Int>()
        val out = mutableListOf<DirectEpisode>()
        for (row in rows) {
            val real = row.variants.filter { !isBatchLabel(it.n) }
            if (real.isEmpty()) continue
            val epNum = counters.merge(row.season, 1, Int::plus) ?: 1
            out.add(DirectEpisode(row.season, epNum, "", real.toMutableList()))
        }
        return if (out.size >= 2) out else null
    }

    private fun parseDirectEpisodes(
        doc: Document,
        defaultSeason: Int
    ): DirectParse {
        val content = doc.selectFirst("div.entry-content") ?: return DirectParse(emptyList(), emptyList())
        val episodes = mutableListOf<DirectEpisode>()
        val rows = mutableListOf<DirectRow>()
        var current: DirectEpisode? = null
        var sectionContext = ""
        var sectionKey = ""
        var sectionBrand = ""
        var sectionSeason: Int? = null
        for (el in contentRows(content)) {
            val tag = el.tagName().lowercase()
            if (tag == "hr") continue
            val text = el.text().trim()
            if (text.isBlank()) continue

            val headerMatch = EPISODE_HEADER.find(text)
            val links = el.select(
                "a[href*=$CODEDEW_HOST/zipper/], a[href*=$CODEDEW_HOST/zipcloud/]"
            ).filter { !isProseRow(it) }

            var startedEpisode = false
            if (headerMatch != null) {
                val epNum = headerMatch.groupValues[1].toIntOrNull()
                if (epNum != null) {
                    current = DirectEpisode(sectionSeason ?: defaultSeason, epNum, text, mutableListOf())
                    episodes.add(current)
                    startedEpisode = true
                    if (links.isEmpty()) continue
                }
            }

            if (links.isEmpty()) {
                val marker = SEASON_MARKER.find(text)?.groupValues?.get(1)?.toIntOrNull()
                val isHeading = tag.startsWith("h") && el.select("a").isEmpty()
                if (isHeading || marker != null) {
                    if (marker != null) sectionSeason = marker
                    sectionContext = text
                    sectionKey = dubKeyOf(text)
                    sectionBrand = if (text.length <= 32 && text.contains("dub", ignoreCase = true)) {
                        text.replace("↓", " ").replace("↑", " ")
                            .replace(Regex("""\bdubs?\b""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""\s+"""), " ").trim()
                    } else ""
                    if (!startedEpisode) current = null
                }
                continue
            }

            val langSpan = el.selectFirst("span:not(.ra-serv-txt)")?.text()
            val lang = languageFromText(langSpan ?: text.substringBefore("["))
            val rowVariants = mutableListOf<RAIVariant>()
            for (a in links) {
                val href = a.attr("abs:href")
                if (href.isBlank()) continue
                val label = a.text().trim()
                if (label.isBlank() || isInfoLabel(label)) continue
                val effectiveLang = if (lang.isBlank()) languageFromText(sectionContext) else lang
                val parts = mutableListOf<String>()
                if (effectiveLang.isNotBlank()) parts.add(effectiveLang)
                if (sectionBrand.isNotBlank()) parts.add(sectionBrand)
                parts.add(label)
                rowVariants.add(RAIVariant(parts.joinToString(" "), href, dubKeyOf(effectiveLang.ifBlank { sectionContext })))
            }
            if (rowVariants.isEmpty()) continue
            val target = current
            if (target != null) {
                target.variants.addAll(rowVariants)
            } else {
                rows.add(DirectRow(sectionSeason ?: defaultSeason, cleanRowContext(sectionContext), rowVariants))
            }
        }
        return DirectParse(episodes, rows)
    }

    private suspend fun loadArchive(
        url: String,
        sourceLabel: String,
        contextKey: String,
        depth: Int
    ): ArchiveResult? {
        if (depth > 2) return null
        return try {
            val response = raiGet(url)
            val html = response.text
            val doc = Jsoup.parse(html)
            val docTitle = doc.title()
            val dubKey = dubKeyOf(docTitle).ifBlank { contextKey }
            val sourceName = archiveSourceName(docTitle, sourceLabel)
            val eps = parseArchiveEpisodes(html)

            when {
                eps.size > 1 -> ArchiveResult(
                    dubKey,
                    sourceName,
                    eps.map { (name, u) -> ArchiveEpisode(name, listOf(RAIVariant(sourceName, u, dubKey))) }
                )
                eps.size == 1 -> {
                    val single = eps.first()
                    val target = try {
                        CodedewResolver.resolveUrl(single.second)
                    } catch (_: Exception) {
                        null
                    }
                    if (target is ResolvedTarget.Archive) {
                        loadArchive(target.url, sourceLabel, dubKey, depth + 1)
                    } else {
                        ArchiveResult(
                            dubKey,
                            sourceName,
                            listOf(ArchiveEpisode(single.first, listOf(RAIVariant(sourceName, single.second, dubKey))))
                        )
                    }
                }
                else -> {
                    val codedew = doc.selectFirst(
                        "div.entry-content a[href*=$CODEDEW_HOST]"
                    )?.attr("abs:href") ?: return null
                    val target = try {
                        CodedewResolver.resolveUrl(codedew)
                    } catch (_: Exception) {
                        null
                    }
                    when (target) {
                        is ResolvedTarget.Archive -> loadArchive(target.url, sourceLabel, dubKey, depth + 1)
                        is ResolvedTarget.Argon ->
                            ArchiveResult(dubKey, sourceName, listOf(ArchiveEpisode("Full", listOf(RAIVariant(sourceName, codedew, dubKey)))))
                        is ResolvedTarget.ArgonDownload ->
                            ArchiveResult(dubKey, sourceName, listOf(ArchiveEpisode("Full", listOf(RAIVariant(sourceName, codedew, dubKey)))))
                        is ResolvedTarget.HubCloud ->
                            ArchiveResult(dubKey, sourceName, listOf(ArchiveEpisode("Full", listOf(RAIVariant(sourceName, codedew, dubKey)))))
                        is ResolvedTarget.PixelDrain ->
                            ArchiveResult(dubKey, sourceName, listOf(ArchiveEpisode("Full", listOf(RAIVariant(sourceName, codedew, dubKey)))))
                        else -> null
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseEpisodeNumber(name: String): Pair<Int?, Int>? {
        val m = Regex("""S\s*(\d{1,2})\s*E\s*(\d{1,3})""", RegexOption.IGNORE_CASE).find(name)
        if (m != null) {
            val s = m.groupValues[1].toIntOrNull() ?: return null
            val e = m.groupValues[2].toIntOrNull() ?: return null
            return s to e
        }
        val sn = HUB_SEASON_NUMBER.find(name)?.groupValues?.get(1)?.toIntOrNull()
        val e2 = Regex("""\bE\s*(\d{1,3})\b""", RegexOption.IGNORE_CASE).find(name)
            ?: Regex("""\bEpisode\s+(\d{1,3})\b""", RegexOption.IGNORE_CASE).find(name)
        if (e2 != null) {
            val e = e2.groupValues[1].toIntOrNull() ?: return null
            return sn to e
        }
        return null
    }

    private fun jsonEscape(s: String): String {
        return s.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", " ")
            .replace("\r", " ")
            .replace("\t", " ")
    }

    private fun variantsJson(variants: List<RAIVariant>): String {
        return """{"v":[""" + variants.joinToString(",") {
            """{"n":"${jsonEscape(it.n)}","u":"${jsonEscape(it.u)}","k":"${jsonEscape(it.k)}"}"""
        } + """]}"""
    }

    private fun extractMeta(doc: Document): Map<String, String> {
        val content = doc.selectFirst("div.entry-content")?.text() ?: ""
        val map = mutableMapOf<String, String>()
        Regex("""Season\s*No[.:]?\s*(\d{1,2})""", RegexOption.IGNORE_CASE).find(content)?.let {
            map["season"] = it.groupValues[1]
        } ?: Regex("""Season[.:]\s*(\d{1,2})\b""", RegexOption.IGNORE_CASE).find(content)?.let {
            map["season"] = it.groupValues[1]
        }
        Regex("""Release\s*Year[.:]?\s*(\d{4})""", RegexOption.IGNORE_CASE).find(content)?.let {
            map["year"] = it.groupValues[1]
        }
        Regex("""Episodes[.:]?\s*(\d{1,4})""", RegexOption.IGNORE_CASE).find(content)?.let {
            map["episodes"] = it.groupValues[1]
        }
        return map
    }

    private val HUB_SEASON_NUMBER =
        Regex("""\bSeasons?\s*[-\u2013:.]?\s*(\d{1,2})\b""", RegexOption.IGNORE_CASE)
    private val HUB_MOVIE_NUMBER =
        Regex("""\bMovie\s*[-\u2013:.]?\s*(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val HUB_SELF_SLUG = Regex("""\ball-(?:movies|seasons?|series|episodes?)-""")

    private fun cleanHubName(name: String): String {
        val n = name.replace("OPEN POST", " ")
            .replace("\u2192", " ").replace("\u2193", " ")
        return n.replace(Regex("""\s+"""), " ").trim(' ', '-', '\u2013', ':', '|')
    }

    private fun isInternalPostLink(href: String): Boolean {
        if (href.isBlank() || !href.startsWith("http")) return false
        if (!isSiteLink(href)) return false
        if (href.contains("discord") || href.contains("?s=") || href.contains("#")) return false
        return try {
            val uri = android.net.Uri.parse(href)
            val path = uri.path ?: return false
            if (path.isBlank() || path == "/") return false
            if (path.startsWith("/hindi/category/") || path.startsWith("/category/") ||
                path.startsWith("/tag/") || path.startsWith("/author/") ||
                path.startsWith("/page/") || path.startsWith("/home")
            ) return false
            if (HUB_SELF_SLUG.containsMatchIn(path)) return false
            path.length > 8
        } catch (_: Exception) {
            false
        }
    }

    private fun parseHubHeadings(doc: Document): List<HubLink> {
        val content = doc.selectFirst("div.entry-content") ?: return emptyList()
        val out = mutableListOf<HubLink>()
        val seen = mutableSetOf<String>()
        for (h in content.select("h2, h3, h4, li")) {
            val candidates = h.select("a[href]").mapNotNull { a ->
                val href = a.attr("abs:href")
                if (isInternalPostLink(href)) a else null
            }
            if (candidates.isEmpty()) continue
            val isListItem = h.tagName() == "li"
            // list rows carry one entry each, anything else is a menu or a tag cloud
            if (isListItem && (candidates.size != 1)) continue
            val link = candidates.firstOrNull { it.text().isNotBlank() } ?: candidates.first()
            val href = link.attr("abs:href")
            if (!seen.add(href)) continue
            val headingText = h.text().trim()
            val text = cleanHubName(link.text().trim().ifBlank { headingText })
            if (text.isBlank()) continue
            if (isListItem && text.length < 8) continue
            val seasonNumber = HUB_SEASON_NUMBER.find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?: HUB_SEASON_NUMBER.find(headingText)?.groupValues?.get(1)?.toIntOrNull()
            val movieNumber = if (seasonNumber == null) {
                HUB_MOVIE_NUMBER.find(text)?.groupValues?.get(1)?.toIntOrNull()
                    ?: HUB_MOVIE_NUMBER.find(headingText)?.groupValues?.get(1)?.toIntOrNull()
            } else null
            val kind = when {
                seasonNumber != null -> "season"
                movieNumber != null -> "movie"
                else -> "extra"
            }
            out.add(HubLink(kind, seasonNumber ?: movieNumber, text, href))
        }
        return out
    }

    private suspend fun parsePageContent(doc: Document, defaultSeason: Int): PageContent {
        val sources = extractSources(doc)
        val direct = parseDirectEpisodes(doc, defaultSeason)
        val archives = mutableListOf<ArchiveResult>()
        for (src in sources.filter { it.kind == "archive" }) {
            loadArchive(src.url, src.label, src.contextKey, 0)?.let { archives.add(it) }
        }
        return PageContent(sources, direct, archives, defaultSeason)
    }

    private fun buildSubPageEpisodes(content: PageContent): List<HubEpisode> {
        val out = LinkedHashMap<String, HubEpisode>()
        val dubKeys = mutableSetOf<String>()
        content.archives.forEach { if (it.dubKey.isNotBlank()) dubKeys.add(it.dubKey) }
        content.direct.episodes.forEach { ep -> ep.variants.forEach { if (it.k.isNotBlank()) dubKeys.add(it.k) } }
        val multiDub = dubKeys.size >= 2

        fun add(season: Int, epNum: Int, name: String, variant: RAIVariant) {
            val key = "$season:$epNum"
            val entry = out.getOrPut(key) { HubEpisode(season, epNum, name, mutableListOf()) }
            if (entry.variants.none { it.u == variant.u }) entry.variants.add(variant)
        }

        for (ep in content.direct.episodes) {
            val parsed = parseEpisodeNumber(ep.name)
            val season = parsed?.first ?: ep.season
            val epNum = parsed?.second ?: ep.epNum
            for (v in ep.variants) {
                val name = if (multiDub && v.k.isNotBlank()) "${v.n} ${dubLabel(v.k)}" else v.n
                add(season, epNum, ep.name, RAIVariant(name, v.u, v.k))
            }
        }

        rowsAsEpisodes(content.direct.rows)?.forEach { ep ->
            for (v in ep.variants) {
                val name = if (multiDub && v.k.isNotBlank()) "${v.n} ${dubLabel(v.k)}" else v.n
                add(ep.season, ep.epNum, "", RAIVariant(name, v.u, v.k))
            }
        }

        for (archive in content.archives) {
            val suffix = if (multiDub && archive.dubKey.isNotBlank()) " ${dubLabel(archive.dubKey)}" else ""
            archive.episodes.forEachIndexed { idx, ep ->
                val parsed = parseEpisodeNumber(ep.name)
                val season = parsed?.first ?: content.defaultSeason
                val epNum = parsed?.second ?: (idx + 1)
                val epName = if (isSourceLabel(ep.name)) "" else ep.name
                val used = mutableSetOf<String>()
                for (v in ep.variants) {
                    var name = "${v.n}$suffix"
                    if (!used.add(name)) {
                        var i = 2
                        while (!used.add("$name $i")) i++
                        name = "$name $i"
                    }
                    add(season, epNum, epName, RAIVariant(name, v.u, archive.dubKey))
                }
            }
        }

        return out.values.toList()
    }

    private fun buildSubPageVariants(content: PageContent): List<RAIVariant> {
        val variants = mutableListOf<RAIVariant>()
        val dubKeys = mutableSetOf<String>()
        content.archives.forEach { if (it.dubKey.isNotBlank()) dubKeys.add(it.dubKey) }
        content.direct.rows.forEach { row -> row.variants.forEach { if (it.k.isNotBlank()) dubKeys.add(it.k) } }
        content.direct.episodes.forEach { ep -> ep.variants.forEach { if (it.k.isNotBlank()) dubKeys.add(it.k) } }
        val multiDub = dubKeys.size >= 2
        for (archive in content.archives) {
            val suffix = if (multiDub && archive.dubKey.isNotBlank()) " ${dubLabel(archive.dubKey)}" else ""
            archive.episodes.forEachIndexed { idx, ep ->
                ep.variants.forEach { v ->
                    if (variants.none { it.u == v.u }) {
                        val label = when {
                            archive.episodes.size == 1 -> "${v.n}$suffix"
                            isSourceLabel(ep.name) -> "${v.n}$suffix ${idx + 1}"
                            else -> "${v.n}$suffix ${ep.name}"
                        }
                        variants.add(RAIVariant(label.trim(), v.u, archive.dubKey))
                    }
                }
            }
        }
        content.direct.rows.forEach { row ->
            for (v in row.variants) {
                if (variants.none { it.u == v.u }) {
                    val base = if (row.context.isBlank()) v.n else "${row.context} ${v.n}"
                    val label = if (multiDub && v.k.isNotBlank()) "$base ${dubLabel(v.k)}" else base
                    variants.add(RAIVariant(label.trim(), v.u, v.k))
                }
            }
        }
        content.sources.filter { it.kind != "archive" }.forEach { src ->
            if (variants.none { it.u == src.url }) {
                variants.add(RAIVariant(src.label, src.url, src.contextKey))
            }
        }
        if (content.archives.isEmpty()) {
            content.sources.filter { it.kind == "archive" }.forEach { src ->
                if (variants.none { it.u == src.url }) {
                    variants.add(RAIVariant(src.label, src.url, src.contextKey))
                }
            }
        }
        return variants
    }

    private suspend fun loadHubSubPage(link: HubLink): PageContent? {
        return try {
            val response = raiGet(link.url)
            val doc = Jsoup.parse(response.text)
            if (isHubPage(doc)) {
                null
            } else {
                val subMeta = extractMeta(doc)
                val subDefault = subMeta["season"]?.toIntOrNull() ?: 1
                val content = parsePageContent(doc, subDefault)
                content.copy(
                    finalUrl = response.url,
                    seasonKnown = pageHasSeasonIdentity(doc, content, subMeta)
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun pageHasSeasonIdentity(doc: Document, content: PageContent, meta: Map<String, String>): Boolean {
        if (meta.containsKey("season")) return true
        for (archive in content.archives) {
            for (ep in archive.episodes) {
                if (parseEpisodeNumber(ep.name)?.first != null) return true
            }
        }
        for (ep in content.direct.episodes) {
            if (parseEpisodeNumber(ep.name)?.first != null) return true
        }
        val contentEl = doc.selectFirst("div.entry-content") ?: return false
        return contentEl.select("h1,h2,h3,h4,h5,h6,p").any { SEASON_MARKER.matches(it.text().trim()) }
    }

    private fun isHubPage(doc: Document): Boolean {
        val probe = parseDirectEpisodes(doc, 1)
        if (probe.episodes.isNotEmpty() || probe.rows.isNotEmpty()) return false
        if (extractSources(doc).isNotEmpty()) return false
        if (parseHubHeadings(doc).count { it.kind == "season" || it.kind == "movie" } >= 2) return true
        return parseParagraphHubLinks(doc).size >= 4
    }

    private fun parseParagraphHubLinks(doc: Document): List<HubLink> {
        val content = doc.selectFirst("div.entry-content") ?: return emptyList()
        val out = mutableListOf<HubLink>()
        val seen = mutableSetOf<String>()
        for (p in content.select("p")) {
            val candidates = p.select("a[href]").filter { isInternalPostLink(it.attr("abs:href")) }
            if (candidates.size != 1) continue
            val a = candidates.first()
            val rawText = a.text().trim()
            val text = cleanHubName(rawText)
            if (text.length < 8) continue
            val rowText = p.text().trim()
            val rest = rowText.replaceFirst(rawText, "").trim()
            if (rest.length > 15) continue
            val href = a.attr("abs:href")
            if (!seen.add(href)) continue
            val seasonNumber = HUB_SEASON_NUMBER.find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?: HUB_SEASON_NUMBER.find(rowText)?.groupValues?.get(1)?.toIntOrNull()
            val movieNumber = if (seasonNumber == null) {
                HUB_MOVIE_NUMBER.find(text)?.groupValues?.get(1)?.toIntOrNull()
                    ?: HUB_MOVIE_NUMBER.find(rowText)?.groupValues?.get(1)?.toIntOrNull()
            } else null
            val kind = when {
                seasonNumber != null -> "season"
                movieNumber != null -> "movie"
                else -> "extra"
            }
            out.add(HubLink(kind, seasonNumber ?: movieNumber, text, href))
        }
        return out
    }

    private fun seasonEpisodesForLink(link: HubLink, content: PageContent): List<HubEpisode> {
        val episodes = buildSubPageEpisodes(content)
        val target = link.number ?: return episodes
        // hub headings go stale when a post moves, the post itself is the safer source
        if (content.seasonKnown) return episodes
        return episodes.map { HubEpisode(target, it.epNum, it.name, it.variants) }
    }

    private suspend fun buildHubResponse(
        title: String,
        url: String,
        poster: String?,
        year: Int?,
        plot: String?,
        genres: List<String>,
        links: List<HubLink>
    ): LoadResponse? {
        val capped = links.take(40)
        val results = HashMap<Int, PageContent>(capped.size)

        for (chunkStart in capped.indices step 6) {
            val chunk = capped.withIndex().filter { it.index >= chunkStart && it.index < chunkStart + 6 }
            coroutineScope {
                chunk.map { (index, link) ->
                    async { index to loadHubSubPage(link) }
                }.awaitAll()
            }.forEach { (index, content) ->
                if (content != null) results[index] = content
            }
        }

        val epMap = LinkedHashMap<String, HubEpisode>()
        fun addEp(season: Int, epNum: Int, name: String, variant: RAIVariant) {
            val key = "$season:$epNum"
            val entry = epMap.getOrPut(key) { HubEpisode(season, epNum, name, mutableListOf()) }
            if (entry.variants.none { it.u == variant.u }) entry.variants.add(variant)
        }

        val seasonNames = sortedMapOf<Int, String>()
        val movieEntries = mutableListOf<Pair<String, List<RAIVariant>>>()
        val extraSeries = mutableListOf<Pair<String, List<HubEpisode>>>()
        val filledSeasons = HashMap<Int, String>()
        val loadedUrls = mutableSetOf<String>()

        for ((index, link) in capped.withIndex()) {
            val content = results[index] ?: continue
            val finalUrl = content.finalUrl.ifBlank { link.url }
            val twin = !loadedUrls.add(finalUrl)
            if (link.kind == "season") {
                val episodes = seasonEpisodesForLink(link, content)
                if (episodes.isEmpty()) {
                    val variants = buildSubPageVariants(content)
                    if (variants.isNotEmpty()) movieEntries.add(link.name to variants)
                    continue
                }
                val landed = episodes.map { it.season }.toSet()
                val conflict = landed.any { filledSeasons.containsKey(it) && filledSeasons[it] != finalUrl }
                when {
                    twin -> {
                        if (link.number != null && landed.contains(link.number) &&
                            !seasonNames.containsKey(link.number)
                        ) {
                            seasonNames[link.number] = link.name
                        }
                    }
                    conflict -> extraSeries.add(link.name to episodes)
                    else -> {
                        episodes.forEach { e ->
                            e.variants.forEach { v -> addEp(e.season, e.epNum, e.name, v) }
                        }
                        landed.forEach { filledSeasons[it] = finalUrl }
                        if (link.number != null && landed.contains(link.number)) {
                            seasonNames[link.number] = link.name
                        }
                    }
                }
            } else {
                if (twin) continue
                val episodes = buildSubPageEpisodes(content)
                // movie linker rows are server buttons for one file, only numbered rows make a real episode list
                val asSeries = episodes.size > 1 &&
                    (link.kind != "movie" ||
                        episodes.any { it.name.isNotBlank() && parseEpisodeNumber(it.name) != null })
                if (asSeries) {
                    extraSeries.add(link.name to episodes)
                } else {
                    val variants = buildSubPageVariants(content)
                    if (variants.isNotEmpty()) movieEntries.add(link.name to variants)
                }
            }
        }

        val realSeasons = epMap.values.map { it.season }.toSortedSet()
        var nextSeason = realSeasons.maxOrNull() ?: 0
        val moviesSeason = if (movieEntries.isNotEmpty()) {
            nextSeason += 1
            nextSeason
        } else 0

        val finalEpisodes = epMap.values.toMutableList()
        movieEntries.forEachIndexed { idx, entry ->
            finalEpisodes.add(HubEpisode(moviesSeason, idx + 1, entry.first, entry.second.toMutableList()))
        }
        extraSeries.forEach { (name, eps) ->
            val internal = eps.map { it.season }.distinct().sorted()
            if (internal.size > 1) {
                internal.forEachIndexed { i, s ->
                    nextSeason += 1
                    seasonNames[nextSeason] = "$name - Season ${i + 1}"
                    eps.filter { it.season == s }.forEach { e ->
                        finalEpisodes.add(HubEpisode(nextSeason, e.epNum, e.name, e.variants))
                    }
                }
            } else {
                nextSeason += 1
                seasonNames[nextSeason] = name
                eps.forEach { e ->
                    finalEpisodes.add(HubEpisode(nextSeason, e.epNum, e.name, e.variants))
                }
            }
        }

        if (finalEpisodes.isEmpty()) return null

        finalEpisodes.sortWith(compareBy({ it.season }, { it.epNum }))
        val seasonData = seasonNames.entries.map { (season, name) ->
            com.lagradost.cloudstream3.SeasonData(season, name)
        }.toMutableList()
        if (movieEntries.isNotEmpty()) {
            seasonData.add(com.lagradost.cloudstream3.SeasonData(moviesSeason, "Movies"))
        }

        val episodes = finalEpisodes.map { e ->
            newEpisode(variantsJson(e.variants)) {
                this.season = e.season
                this.episode = e.epNum
                if (e.name.isNotBlank()) this.name = e.name
            }
        }.toMutableList()

        return newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
            this.posterUrl = poster
            this.year = year
            this.plot = plot
            this.tags = genres
            this.seasonNames = seasonData
        }
    }

    private suspend fun buildNormalResponse(
        title: String,
        url: String,
        poster: String?,
        year: Int?,
        plot: String?,
        genres: List<String>,
        content: PageContent
    ): LoadResponse? {
        val sources = content.sources
        val direct = content.direct
        val archiveResults = content.archives
        val defaultSeason = content.defaultSeason

        data class EpEntry(
            val seasonIdx: Int,
            val realSeason: Int,
            val epNum: Int,
            val name: String,
            val variants: MutableList<RAIVariant>
        )

        val dubOrder = mutableListOf<String>()
        fun orderKey(k: String) {
            if (k.isNotBlank() && !dubOrder.contains(k)) dubOrder.add(k)
        }
        archiveResults.forEach { orderKey(it.dubKey) }
        direct.episodes.forEach { ep -> ep.variants.forEach { orderKey(it.k) } }
        val rowEpisodes = rowsAsEpisodes(direct.rows)
        rowEpisodes?.forEach { ep -> ep.variants.forEach { orderKey(it.k) } }
        val splitDubs = dubOrder.size >= 2

        val epMap = LinkedHashMap<String, EpEntry>()
        val usedVariantNames = mutableSetOf<String>()
        var anyNumbered = false

        fun addVariant(seasonIdx: Int, season: Int, epNum: Int, name: String, variant: RAIVariant) {
            val key = "$seasonIdx:$season:$epNum"
            val entry = epMap.getOrPut(key) { EpEntry(seasonIdx, season, epNum, name, mutableListOf()) }
            if (entry.variants.none { it.u == variant.u }) entry.variants.add(variant)
        }

        for (ep in direct.episodes) {
            anyNumbered = true
            val keys = ep.variants.map { it.k }.filter { it.isNotBlank() }.distinct()
            val groups = if (keys.isEmpty()) listOf("") else keys
            for (g in groups) {
                val idx = if (splitDubs) dubOrder.indexOf(g).let { if (it >= 0) it else 0 } else 0
                ep.variants.filter { it.k == g || (g.isEmpty() && it.k.isBlank()) }.forEach { v ->
                    addVariant(idx, ep.season, ep.epNum, ep.name, v)
                }
            }
        }

        rowEpisodes?.forEach { ep ->
            anyNumbered = true
            val keys = ep.variants.map { it.k }.filter { it.isNotBlank() }.distinct()
            val groups = if (keys.isEmpty()) listOf("") else keys
            for (g in groups) {
                val idx = if (splitDubs) dubOrder.indexOf(g).let { if (it >= 0) it else 0 } else 0
                ep.variants.filter { it.k == g || (g.isEmpty() && it.k.isBlank()) }.forEach { v ->
                    addVariant(idx, ep.season, ep.epNum, "", v)
                }
            }
        }

        for (archive in archiveResults) {
            var vName = archive.sourceName
            if (!usedVariantNames.add("${archive.dubKey}:$vName")) {
                var i = 2
                while (!usedVariantNames.add("${archive.dubKey}:$vName $i")) i++
                vName = "$vName $i"
            }
            archive.episodes.forEachIndexed { idx, ep ->
                val parsed = parseEpisodeNumber(ep.name)
                if (parsed != null) anyNumbered = true
                val season = parsed?.first ?: defaultSeason
                val epNum = parsed?.second ?: (idx + 1)
                val epName = if (isSourceLabel(ep.name)) "" else ep.name
                val idx0 = if (splitDubs) dubOrder.indexOf(archive.dubKey).let { if (it >= 0) it else 0 } else 0
                ep.variants.forEach { v ->
                    addVariant(idx0, season, epNum, epName, RAIVariant(vName, v.u, archive.dubKey))
                }
            }
        }

        val isMovie = !anyNumbered

        return if (isMovie) {
            val variants = mutableListOf<RAIVariant>()
            for (archive in archiveResults) {
                archive.episodes.forEachIndexed { idx, ep ->
                    ep.variants.forEach { v ->
                        if (variants.none { it.u == v.u }) {
                            val label = when {
                                archive.episodes.size == 1 -> v.n
                                isSourceLabel(ep.name) -> "${v.n} ${idx + 1}"
                                else -> "${v.n} ${ep.name}"
                            }
                            variants.add(RAIVariant(label, v.u, v.k))
                        }
                    }
                }
            }
            direct.rows.forEach { row ->
                for (v in row.variants) {
                    if (variants.none { it.u == v.u }) {
                        val base = if (row.context.isBlank()) v.n else "${row.context} ${v.n}"
                        variants.add(RAIVariant(base.trim(), v.u, v.k))
                    }
                }
            }
            sources.filter { it.kind != "archive" }.forEach { src ->
                if (variants.none { it.u == src.url }) {
                    variants.add(RAIVariant(src.label, src.url, src.contextKey))
                }
            }
            if (archiveResults.isEmpty()) {
                sources.filter { it.kind == "archive" }.forEach { src ->
                    if (variants.none { it.u == src.url }) {
                        variants.add(RAIVariant(src.label, src.url, src.contextKey))
                    }
                }
            }
            if (variants.isEmpty()) return null
            newMovieLoadResponse(title, url, TvType.Movie, variantsJson(variants)) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = genres
            }
        } else {
            val episodes = epMap.values.sortedWith(
                compareBy({ it.seasonIdx }, { it.realSeason }, { it.epNum })
            ).map { e ->
                newEpisode(variantsJson(e.variants)) {
                    this.season = if (splitDubs) e.seasonIdx + 1 else e.realSeason
                    this.episode = e.epNum
                    if (e.name.isNotBlank()) this.name = e.name
                }
            }.toMutableList()

            if (episodes.isEmpty()) return null

            newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = genres
                if (splitDubs) {
                    val usedIdx = epMap.values.map { it.seasonIdx }.toSortedSet()
                    this.seasonNames = usedIdx.mapNotNull { idx ->
                        dubOrder.getOrNull(idx)?.let { k ->
                            com.lagradost.cloudstream3.SeasonData(idx + 1, dubLabel(k))
                        }
                    }
                }
            }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        mainUrl = FirebaseDomainHelper.getDomain("rareanimes") ?: mainUrl
        return try {
            val response = raiGet(url)
            val doc = Jsoup.parse(response.text)

            val title = doc.selectFirst("h1.entry-title, h1")?.text()?.trim() ?: return null
            val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
                ?: doc.selectFirst(".herald-post-thumbnail img, img.wp-post-image")?.attr("abs:src")

            val meta = extractMeta(doc)
            val year = meta["year"]?.toIntOrNull()
            val defaultSeason = meta["season"]?.toIntOrNull() ?: 1

            val plot = doc.select("div.entry-content p").map { it.text().trim() }
                .firstOrNull {
                    it.startsWith("Synopsis", true) || it.startsWith("Storyline", true) ||
                            it.startsWith("Story:", true)
                }
                ?.substringAfter(":")?.trim()
                ?: doc.select("div.entry-content p").map { it.text().trim() }
                    .filter { it.length > 120 }
                    .maxByOrNull { it.length }

            val genres = doc.select(".meta-category a, .herald-meta a[href*=category]").map {
                it.text().trim()
            }.filter { it.isNotBlank() }.distinct().take(8)

            var hubLinks = parseHubHeadings(doc)
            val probe = parseDirectEpisodes(doc, 1)
            // a post that carries its own episode rows or server buttons is a normal page,
            // its season headings are just cross links to other posts
            val hasOwnContent = probe.episodes.isNotEmpty() || rowsAsEpisodes(probe.rows) != null
            var useHub = !hasOwnContent && hubLinks.count { it.kind == "season" || it.kind == "movie" } >= 2
            if (!useHub && !hasOwnContent) {
                // some collections list their seasons as plain paragraph links instead of headings
                if (probe.rows.isEmpty() && extractSources(doc).isEmpty()) {
                    val paragraphLinks = parseParagraphHubLinks(doc)
                    if (paragraphLinks.size >= 4) {
                        hubLinks = paragraphLinks
                        useHub = true
                    }
                }
            }
            if (useHub) {
                val hub = try {
                    buildHubResponse(title, url, poster, year, plot, genres, hubLinks)
                } catch (_: Exception) {
                    null
                }
                if (hub != null) return hub
            }

            val content = parsePageContent(doc, defaultSeason)
            buildNormalResponse(title, url, poster, year, plot, genres, content)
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
            mainUrl = this@RareAnimesProvider.mainUrl
            name = this@RareAnimesProvider.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
