package com.moviro

import com.moviro.lib.shahid4uplayback.Shahid4uPlayback.Companion.TRANSPARENT_PNG_DATA_URI
import com.moviro.lib.shahid4uplayback.Shahid4uPlayback.Companion.BG_URL_REGEX
import com.moviro.lib.shahid4uplayback.Shahid4uPlayback.Companion.STREAM_REGEX

import com.moviro.lib.arabichosts.*

import com.moviro.lib.shahid4uplayback.*

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.Collections

class Shahid4u : MainAPI() {
    private val legacy = LegacyShahid4u()

    private val playback by lazy { Shahid4uPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://shahheed4u.co/"
    override var name = "Shahid4u"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)

    override var sequentialMainPage = true
    override var sequentialMainPageDelay = 50L
    override var sequentialMainPageScrollDelay = 50L

    private fun buildBrowserHeaders(referer: String? = null): Map<String, String> { with(playback) {
        val safeRef = encodeUri(referer ?: mainUrl)
        return mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Mobile Safari/537.36",
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8",
            "Accept-Language" to "ar-IQ,ar;q=0.9,en-US;q=0.8,en;q=0.7",
            "Referer" to safeRef,
            "Upgrade-Insecure-Requests" to "1",
            "sec-ch-ua" to "\"Chromium\";v=\"158\", \"Not.A/Brand\";v=\"24\", \"Google Chrome\";v=\"158\"",
            "sec-ch-ua-mobile" to "?1",
            "sec-ch-ua-platform" to "\"Android\""
        )
    } }

    private fun buildMergedHeaders(url: String, referer: String? = null): Map<String, String> { with(playback) {
        val base = buildBrowserHeaders(referer).toMutableMap()
        return try {
            val cloudHeaders = cloudflareKiller.getCookieHeaders(url).toMultimap()
                .mapValues { entry -> entry.value.joinToString("; ") }
            base.putAll(cloudHeaders)
            base
        } catch (e: Exception) {
            base
        }
    } }

    private suspend fun httpGet(url: String, referer: String? = null): Document { with(playback) {
        val encodedUrl = encodeUri(url)
        val headers = buildMergedHeaders(encodedUrl, referer)
        val safeRef = encodeUri(referer ?: mainUrl)

        val response = app.get(
            encodedUrl,
            referer = safeRef,
            headers = headers,
            interceptor = cfInterceptor
        )

        try {
            val requestedHost = URI(encodedUrl).host
            val finalUri = URI(encodeUri(response.url))
            val mainHost = URI(mainUrl).host

            if (
                !requestedHost.isNullOrBlank() &&
                !finalUri.host.isNullOrBlank() &&
                !mainHost.isNullOrBlank() &&
                requestedHost.equals(mainHost, ignoreCase = true) &&
                !finalUri.host.equals(requestedHost, ignoreCase = true)
            ) {
                mainUrl = "${finalUri.scheme}://${finalUri.authority}/"
            }
        } catch (e: Exception) {
        }

        return response.document
    } }

    private fun extractPosterFromElement(el: Element?): String? { with(playback) {
        if (el == null) return null
        val style = el.attr("style")
        val bgUrl = BG_URL_REGEX.find(style)?.groupValues?.get(1)
        if (!bgUrl.isNullOrBlank()) return makeAbsoluteUrl(bgUrl)

        val img = el.selectFirst("img")
        val imgSrc = img?.attr("data-src")?.ifBlank { img.attr("src") }
        return makeAbsoluteUrl(imgSrc)
    } }

    override val mainPage = mainPageOf(
        "legacy" to "Shahid4u — الأرشيف",
        "" to "أبرز العروض",
        "category/افلام-اجنبي" to "أفلام أجنبي",
        "category/افلام-عربي" to "أفلام عربي"

    )

    private fun parseCard(element: Element): SearchResponse? { with(playback) {
        if (isHiddenOrTrapElement(element)) return null
        val linkElement = if (element.tagName() == "a") {
            element
        } else {
            element.selectFirst("a.show-card, a.show.card, a.glide_post, a")
        } ?: return null

        if (isHiddenOrTrapElement(linkElement)) return null

        val rawHref = linkElement.attr("href").ifBlank { linkElement.absUrl("href") }
        val href = makeAbsoluteUrl(rawHref) ?: return null
        if (href.isBlank() || href.contains("/m/")) return null

        val title = element.selectFirst("p.title, h5.title, .title")?.text()?.trim()
            ?: element.selectFirst("div.card-content")?.text()?.trim()
            ?: element.selectFirst("h3")?.text()?.trim()
            ?: element.selectFirst("img[alt]")?.attr("alt")?.trim()
        if (title.isNullOrBlank()) return null

        val posterUrl = extractPosterFromElement(linkElement)
            ?: extractPosterFromElement(element)
            ?: TRANSPARENT_PNG_DATA_URI

        val isTvSeries = element.selectFirst("span.ep, .ep_num") != null ||
            href.contains("/episode/") ||
            href.contains("/series/") ||
            href.contains("/season/")

        val headers = buildBrowserHeaders()
        return if (isTvSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.posterHeaders = headers
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                this.posterHeaders = headers
            }
        }
    } }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data == "legacy") return legacy.getMainPage(page, MainPageRequest(name = request.name, data = "", horizontalImages = false))
        with(playback) {
        val base = mainUrl.trimEnd('/')
        val spec = request.data.trim().trimStart('/')
        if (spec.isEmpty()) {
            val pageUrl = if (page <= 1) "$base/" else "$base/?page=$page"
            val document = httpGet(pageUrl, referer = mainUrl)

            val cards = if (page <= 1) {
                document.select("div.glide li.glide__slide:not(.glide__slide--clone) a.show-card, div.glide li.glide__slide:not(.glide__slide--clone)")
                    .ifEmpty { document.select(".shows-container a.show-card") }
            } else {
                document.select(".shows-container a.show-card, div.shows-container.row div[class*=col-]")
            }

            val items = cards.mapNotNull { parseCard(it) }.distinctBy { it.url }
            val nextTarget = "page=${page + 1}"
            val hasNext = items.isNotEmpty() && (
                document.select("ul.pagination a.page-link[href]").any { it.attr("href").contains(nextTarget) } ||
                    document.selectFirst("ul.pagination li.page-item:last-child:not(.disabled) a.page-link") != null
                )

            return newHomePageResponse(request.name, items, hasNext)
        }
        val categoryUrl = when {
            page <= 1 -> "$base/$spec"
            spec.contains("?") -> "$base/$spec&page=$page"
            else -> "$base/$spec?page=$page"
        }

        val document = httpGet(categoryUrl, referer = mainUrl)
        val cards = document.select(".shows-container a.show-card, .shows-container a.show.card")
            .ifEmpty { document.select("div.shows-container.row div[class*=col-]") }

        val items = cards.mapNotNull { parseCard(it) }.distinctBy { it.url }

        val nextTarget = "page=${page + 1}"
        val hasNext = items.isNotEmpty() && (
            document.select("ul.pagination a.page-link[href]").any { it.attr("href").contains(nextTarget) } ||
                document.selectFirst("ul.pagination li.page-item.active + li.page-item:not(.disabled) a") != null ||
                document.selectFirst("ul.pagination li.page-item:last-child:not(.disabled) a.page-link") != null
            )

        return newHomePageResponse(request.name, items, hasNext)
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val searchUrl = "${mainUrl}search?s=$encoded"
        val current = try {
            val document = httpGet(searchUrl, referer = mainUrl)
            document.select("div.shows-container.row div[class*=col-]").mapNotNull { parseCard(it) }
        } catch (e: Exception) {
            emptyList()
        }
        val old = try { legacy.search(query).orEmpty() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
        return (current + old).distinctBy { it.url }
    } }

    override suspend fun load(url: String): LoadResponse = with(playback) {
        if (java.net.URI(url).host == java.net.URI(legacy.mainUrl).host) return@with legacy.load(url)
        coroutineScope {
        val document = httpGet(url)
        val headers = buildBrowserHeaders()

        var ldTitle: String? = null
        var ldDesc: String? = null
        var ldImage: String? = null
        var ldSeriesName: String? = null

        document.select("script[type=application/ld+json]").forEach { script ->
            val rawJson = script.data().trim()
            if (rawJson.startsWith("{")) {
                runCatching {
                    val obj = JSONObject(rawJson)
                    val type = obj.optString("@type")
                    if (type == "Movie" || type == "TVEpisode" || type == "TVSeries") {
                        ldTitle = obj.optString("name").takeIf { it.isNotBlank() } ?: ldTitle
                        ldDesc = obj.optString("description").takeIf { it.isNotBlank() } ?: ldDesc
                        ldImage = obj.optString("image").takeIf { it.isNotBlank() } ?: ldImage
                        ldSeriesName = obj.optJSONObject("partOfSeries")
                            ?.optString("name")?.takeIf { it.isNotBlank() } ?: ldSeriesName
                    }
                }
            }
        }

        val rawTitle = document.selectFirst(".info-side h1.title, h1.title, h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: ldTitle
            ?: document.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?: document.title().substringBefore(" - شاهد فور يو").trim().ifEmpty { "غير متوفر" }

        val poster = extractPosterFromElement(document.selectFirst(".poster-side .poster"))
            ?: document.selectFirst(".poster-side img")?.attr("src")?.let(::makeAbsoluteUrl)
            ?: document.selectFirst("meta[property=og:image]")?.attr("content")?.let(::makeAbsoluteUrl)
            ?: ldImage?.let(::makeAbsoluteUrl)

        val plot = document.selectFirst(".info-side .description, div.description")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: ldDesc
            ?: document.selectFirst("meta[property=og:description]")?.attr("content")?.trim()
            ?: document.selectFirst("meta[name=description]")?.attr("content")?.trim()

        val yearText = document.selectFirst("a[href*='/release-year/']")?.text()?.trim()
            ?: document.selectFirst("a[href*='/release-year/']")?.attr("href")?.substringAfter("/release-year/")
        val year = yearText?.let { Regex("""\b(19\d{2}|20\d{2})\b""").find(it)?.value?.toIntOrNull() }
            ?: Regex("""\b(19\d{2}|20\d{2})\b""").find(rawTitle)?.value?.toIntOrNull()

        val tags = linkedSetOf<String>().apply {
            document.select("a[href*='/genre/']").forEach { a ->
                a.text().trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
            document.select(".info-side a[href*='/category/']").forEach { a ->
                a.text().trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
            document.select(".qualities a").forEach { a ->
                a.text().trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
        }.toList()

        val actors = mutableListOf<ActorData>().apply {
            val seen = hashSetOf<String>()
            fun collectRole(selector: String, role: String?) {
                document.select(selector).forEach { a ->
                    val personName = a.text().trim()
                    if (personName.isNotEmpty() && seen.add("$role:$personName")) {
                        val imgSrc = a.selectFirst("img")?.attr("src")
                            ?.takeIf { it.isNotBlank() && !it.contains("avatar.png") }
                            ?.let(::makeAbsoluteUrl)
                        add(ActorData(Actor(personName, imgSrc), roleString = role))
                    }
                }
            }
            collectRole(".stuff a[href*='/actor/']", null)
            collectRole(".stuff a[href*='/director/']", "إخراج")
            collectRole(".stuff a[href*='/writer/']", "تأليف")
        }

        val recommendations = document.select("div.glide li.glide__slide:not(.glide__slide--clone)")
            .mapNotNull { parseCard(it) }
            .distinctBy { it.url }

        fun parseEpisodesFromDoc(doc: Document, seasonNum: Int): List<Episode> {
            return doc.select("a.epss[href*='/episode/']").mapNotNull { epEl ->
                val epUrl = makeAbsoluteUrl(epEl.attr("href")) ?: return@mapNotNull null
                val spanNum = epEl.select("span").lastOrNull()?.text()?.trim()?.toIntOrNull()
                val epNum = spanNum ?: Regex("""\d+""").find(epEl.text())?.value?.toIntOrNull()
                val epTitle = if (epNum != null) "الحلقة $epNum" else epEl.text().trim()

                newEpisode(epUrl) {
                    this.name = epTitle
                    this.episode = epNum
                    this.season = seasonNum
                    this.posterUrl = poster
                }
            }
        }

        val seasons = document.select("a.epss[href*='/season/']")
        val currentInlineEpisodes = document.select("a.epss[href*='/episode/']")
        val episodes = ArrayList<Episode>()

        if (seasons.isNotEmpty()) {
            val sem = Semaphore(5)
            val perSeason = seasons.mapIndexed { idx, seasonEl ->
                val seasonUrl = makeAbsoluteUrl(seasonEl.attr("href"))
                val seasonNum = seasonEl.select("span").lastOrNull()?.text()?.trim()?.toIntOrNull()
                    ?: Regex("""\d+""").find(seasonEl.text())?.value?.toIntOrNull()
                    ?: (idx + 1)

                async(Dispatchers.IO) {
                    if (seasonEl.hasClass("active") && currentInlineEpisodes.isNotEmpty()) {
                        parseEpisodesFromDoc(document, seasonNum)
                    } else if (!seasonUrl.isNullOrBlank()) {
                        sem.withPermit {
                            runCatching {
                                val seasonDoc = httpGet(seasonUrl, referer = url)
                                parseEpisodesFromDoc(seasonDoc, seasonNum)
                            }.getOrElse { e ->
                                emptyList()
                            }
                        }
                    } else {
                        emptyList()
                    }
                }
            }.awaitAll()

            episodes.addAll(perSeason.flatten())
        } else if (currentInlineEpisodes.isNotEmpty()) {
            val activeSeasonNum =
                Regex("""الموسم\s*(\d+)""").find(rawTitle)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            episodes.addAll(parseEpisodesFromDoc(document, activeSeasonNum))
        }

        val sortedEpisodes = episodes
            .distinctBy { it.data }
            .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))

        val isSeriesPage = sortedEpisodes.isNotEmpty() ||
            url.contains("/series/") ||
            url.contains("/season/") ||
            url.contains("/episode/")

        if (isSeriesPage) {
            val seriesTitle = document.selectFirst("nav.bc a[href*='/series/']")?.text()?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: ldSeriesName
                ?: rawTitle

            newTvSeriesLoadResponse(seriesTitle, url, TvType.TvSeries, sortedEpisodes) {
                this.posterUrl = poster
                this.posterHeaders = headers
                this.plot = plot
                this.year = year
                this.tags = tags
                if (actors.isNotEmpty()) this.actors = actors
                if (recommendations.isNotEmpty()) this.recommendations = recommendations
            }
        } else {
            newMovieLoadResponse(rawTitle, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.posterHeaders = headers
                this.plot = plot
                this.year = year
                this.tags = tags
                if (actors.isNotEmpty()) this.actors = actors
                if (recommendations.isNotEmpty()) this.recommendations = recommendations
            }
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val capture: (ExtractorLink) -> Unit = { found = true; callback(it) }
        try {
            playback.loadLinks(data, isCasting, subtitleCallback, capture)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) { }
        if (!found) legacy.loadLinks(data, isCasting, subtitleCallback, capture)
        return found
    }

}
