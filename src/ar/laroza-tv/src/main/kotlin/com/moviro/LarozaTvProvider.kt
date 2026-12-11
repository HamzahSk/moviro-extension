package com.moviro

import com.moviro.lib.larozatv.LarozaTvProviderPlayback.Companion.STREAM_REGEX

import com.moviro.lib.arabichosts.*

import com.moviro.lib.larozatv.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class LarozaTvProvider : MainAPI() {
    private val playback by lazy { LarozaTvProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://laroza1.skin"
    override var name = "LarozaTv"
    override var lang = "ar"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    override val mainPage = mainPageOf(
        "$mainUrl/moslslat4.php" to "المسلسلات",
        "$mainUrl/category.php?cat=all_movies_13" to "الأفلام الأجنبية",
        "$mainUrl/category.php?cat=arabic-movies35" to "الأفلام العربية",
        "$mainUrl/newvideos1.php" to "جديد الحلقات"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val url = if (page <= 1) request.data
        else request.data + (if (request.data.contains("?")) "&" else "?") + "page=$page"
        val doc = app.get(url, headers = playback.defaultHeaders).document
        val items = doc.select("div.thumbnail").mapNotNull { it.toSearchResult() }
        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    } }

    override suspend fun quickSearch(query: String): List<SearchResponse>? = with(playback) {
        search(query, 1)?.items }

    override suspend fun search(query: String, page: Int): SearchResponseList? = coroutineScope {
        val searchUrl = if (page <= 1) {
            "$mainUrl/search.php?keywords=${query.enc()}"
        } else {
            "$mainUrl/search.php?keywords=${query.enc()}&page=$page"
        }

        val doc = try {
            app.get(searchUrl, headers = playback.defaultHeaders).document
        } catch (e: Exception) {
            return@coroutineScope null
        }
        val items = doc.select("ul.pm-ul-browse-videos > li")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
        val hasNext = doc.select("ul.pagination li a").any {
            it.attr("href").contains("page=${page + 1}")
        } || (items.size >= 12) // احتياطياً في حال كانت القائمة مكتملة

        newSearchResponseList(items, hasNext = hasNext)
    }
    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        return search(query, 1)?.items ?: emptyList()
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        val doc = app.get(url, headers = playback.defaultHeaders).document
        val title = doc.selectFirst("h1")?.text()?.clean()
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.clean()
            ?: return null

        val poster = fixUrlNull(
            doc.selectFirst("meta[property=og:image]")?.attr("content")?.clean()
                ?: doc.selectFirst("link[rel=image_src]")?.attr("href")?.clean()
        )

        val plot = doc.selectFirst("[itemprop=description]")?.text()?.clean()
            ?: doc.selectFirst("meta[property=og:description], meta[name=description]")?.attr("content")?.clean()

        val tags = doc.select(".video-tags-wrap a").map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val year = Regex("\\b(19|20)\\d{2}\\b")
            .find(title + " " + (plot ?: ""))
            ?.value?.toIntOrNull()

        val recommendations = doc.select("#pm-related div.thumbnail").mapNotNull { it.toSearchResult() }
        val episodes = mutableListOf<Episode>()
        val seasonContainers = doc.select(".SeasonsEpisodes")

        if (seasonContainers.isNotEmpty()) {
            seasonContainers.forEach { container ->
                val seasonNum = container.attr("data-serie").toIntOrNull() ?: 1
                container.select("a[href]").forEach { epLink ->
                    val epHref = fixUrlNull(epLink.attr("href")) ?: return@forEach
                    val epText = epLink.select("em").text().trim()
                    val epNum = epText.toIntOrNull()
                        ?: Regex("\\d+").find(epLink.attr("title"))?.value?.toIntOrNull()

                    episodes.add(
                        newEpisode(epHref) {
                            this.name = epLink.attr("title").clean() ?: "الحلقة $epNum"
                            this.season = seasonNum
                            this.episode = epNum
                            this.posterUrl = poster // تعيين بوستر المسلسل للحلقة
                        }
                    )
                }
            }
        } else {
            doc.select("select.episodeoption").forEach { select ->
                val seasonNum = Regex("\\d+").find(select.id())?.value?.toIntOrNull() ?: 1
                select.select("option").forEach { opt ->
                    val epVal = opt.attr("value")
                    if (epVal.isNotBlank() && epVal != "select-ep") {
                        val epHref = fixUrlNull(epVal) ?: return@forEach
                        val epNum = Regex("\\d+").find(opt.text())?.value?.toIntOrNull()
                        episodes.add(
                            newEpisode(epHref) {
                                this.name = opt.text().clean()
                                this.season = seasonNum
                                this.episode = epNum
                                this.posterUrl = poster // تعيين بوستر المسلسل للحلقة
                            }
                        )
                    }
                }
            }
        }

        val distinctEpisodes = episodes.distinctBy { it.data }

        return if (distinctEpisodes.isNotEmpty()) {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, distinctEpisodes) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.year = year
                this.recommendations = recommendations
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.year = year
                this.recommendations = recommendations
            }
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)

    private fun Element.toSearchResult(): SearchResponse? { with(playback) {
        val linkElem = if (this@toSearchResult.tagName() == "a") this@toSearchResult else this@toSearchResult.selectFirst("a[href]")
        val href = fixUrlNull(linkElem?.attr("href") ?: this@toSearchResult.attr("href")) ?: return null

        val title = selectFirst("h3")?.text()?.clean()
            ?: attr("title").clean()
            ?: selectFirst(".caption h3 a")?.text()?.clean()
            ?: selectFirst("img[alt]")?.attr("alt")?.clean()
            ?: return null

        val poster = selectFirst("img")?.let { img ->
            img.attr("data-src").ifBlank { img.attr("src") }.substringBefore(" ")
        }

        val isSeries = href.contains("serie", true) ||
                href.contains("moslslat", true) ||
                title.contains("مسلسل")

        val type = if (isSeries) TvType.TvSeries else TvType.Movie

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, type) { this.posterUrl = fixUrlNull(poster) }
        } else {
            newMovieSearchResponse(title, href, type) { this.posterUrl = fixUrlNull(poster) }
        }
    } }

    private fun String?.clean(): String? = with(playback) {  this@clean?.trim()?.takeIf { it.isNotBlank() } }
    private fun String.enc(): String = with(playback) {  URLEncoder.encode(this@enc, "UTF-8") }
    private fun originOf(url: String): String = with(playback) {  Regex("^(https?://[^/]+)").find(url)?.value ?: url }

}
