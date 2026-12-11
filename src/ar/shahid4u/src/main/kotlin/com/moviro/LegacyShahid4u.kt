@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package com.moviro

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.amap
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

import com.moviro.lib.shahid4u.Shahid4uPlayback

class LegacyShahid4u : MainAPI() {
    override var mainUrl = "https://shaheid4u.name/"

    override var name = "Shahid4u"

    override val hasMainPage = true

    override var lang = "ar"

    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)

    private val TRANSPARENT_PNG_DATA_URI =
        "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR4nGMAAQAABQABDQottAAAAABJRU5ErkJggg=="

    override var sequentialMainPage = true

    override var sequentialMainPageDelay = 50L

    override var sequentialMainPageScrollDelay = 50L

    private fun posterheader(referer: String? = null): Map<String, String> {
        val ref = referer ?: playback.resolvedReferer ?: mainUrl
        val safeRef = playback.encodeUri(ref)

        return mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8",
            "Accept-Language" to "ar,en-US;q=0.9,en;q=0.8",
            "Referer" to safeRef,
            "Connection" to "keep-alive",
            "Upgrade-Insecure-Requests" to "1",
            "Sec-Fetch-Site" to "same-origin",
            "Sec-Fetch-Mode" to "navigate",
            "Sec-Fetch-Dest" to "document"
        )
    }

    private fun parseCard(element: Element): SearchResponse? {
        val linkElement = element.selectFirst("a.show-card, a.show.card, a.glide_post, a")
        if (linkElement == null) return null

        val href = linkElement.attr("href").ifBlank { linkElement.absUrl("href") }
        val absHref = playback.makeAbsoluteUrl(href) ?: href

        val mainTitle = element.selectFirst("p.title")?.text()?.trim()
        val description = element.selectFirst("p.description")?.text()?.trim()
        val title = if (!mainTitle.isNullOrBlank()) {
            if (!description.isNullOrBlank()) "$mainTitle - $description" else mainTitle
        } else {
            element.selectFirst("div.card-content")?.text()?.trim()
                ?: element.selectFirst("h3")?.text()?.trim()
                ?: element.selectFirst("img")?.attr("alt")?.trim()
                ?: linkElement.attr("title").trim()
        }
        if (title.isNullOrBlank()) return null

        val posterStyle = linkElement.attr("style")
        var posterUrl = Regex("""url\(['"]?(.*?)['"]?\)""").find(posterStyle)?.groupValues?.get(1)
        if (posterUrl.isNullOrBlank()) posterUrl = element.selectFirst("img")?.attr("data-src")?.trim()
        if (posterUrl.isNullOrBlank()) posterUrl = element.selectFirst("img")?.attr("data-lazy-src")?.trim()
        if (posterUrl.isNullOrBlank()) posterUrl = element.selectFirst("img")?.attr("src")?.trim()
        posterUrl = playback.makeAbsoluteUrl(posterUrl) ?: TRANSPARENT_PNG_DATA_URI

        val isTvSeries =
            element.selectFirst(".ep_num, .الحلقة, .ep") != null || absHref.contains("/episode/") ||
                    href.contains("/episode/") || element.select(".ep").isNotEmpty()

        return if (isTvSeries) {
            newTvSeriesSearchResponse(title, absHref, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.posterHeaders = posterheader()
            }
        } else {
            newMovieSearchResponse(title, absHref, TvType.Movie) {
                this.posterUrl = posterUrl
                this.posterHeaders = posterheader()
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data.isNotEmpty()) {
            val categoryUrl = "${request.data}?page=$page"
            val document = playback.httpGet(categoryUrl, referer = mainUrl)
            val items = document.select("div.shows-container.row div[class*=col-]").mapNotNull { col ->
                col.selectFirst("a.show.card")?.let { parseCard(it) } ?: parseCard(col)
            }
            val hasNext =
                document.selectFirst("ul.pagination li.page-item.active + li.page-item a") != null
            return newHomePageResponse(request.name, items, hasNext)
        }

        if (page > 1) return newHomePageResponse(emptyList())

        val homePageList = mutableListOf<HomePageList>()
        val document = playback.httpGet(mainUrl, referer = mainUrl)

        try {
            val sliderItems =
                document.select("div.glide li.glide__slide:not(.glide__slide--clone)").mapNotNull { slide ->
                    slide.selectFirst("a.show.card")?.let { parseCard(it) } ?: parseCard(slide)
                }
            if (sliderItems.isNotEmpty()) {
                homePageList.add(HomePageList("أبرز العروض", sliderItems))
            }
        } catch (e: Exception) {

        }

        val categories = listOf(
            "افلام اجنبي" to "${mainUrl}category/افلام-اجنبي",
            "افلام عربي" to "${mainUrl}category/افلام-عربي",
            "افلام هندي" to "${mainUrl}category/افلام-هندي",
            "افلام انمي" to "${mainUrl}category/افلام-انمي",
            "مسلسلات أجنبي" to "${mainUrl}category/مسلسلات-اجنبي",
            "مسلسلات عربي" to "${mainUrl}category/مسلسلات-عربي",
            "مسلسلات تركية" to "${mainUrl}category/مسلسلات-تركية",
            "مسلسلات انمي" to "${mainUrl}category/مسلسلات-انمي",
        )

        for ((title, url) in categories) {
            try {
                val doc = playback.httpGet(url, referer = mainUrl)
                val items =
                    doc.select("div.shows-container.row div[class*=col-]").take(40).mapNotNull { col ->
                        col.selectFirst("a.show.card")?.let { parseCard(it) } ?: parseCard(col)
                    }
                if (items.isNotEmpty()) homePageList.add(HomePageList(title, items, true))
            } catch (e: Exception) {

            }
        }

        return newHomePageResponse(homePageList)
    }

    private fun fallbackTitleFromUrl(url: String): String? {
        return runCatching {
            val slug = URI(url).path.substringAfterLast('/').trim()
            if (slug.isBlank()) return@runCatching null
            URLDecoder.decode(slug, "UTF-8")
                .replace('-', ' ')
                .replace(Regex("""\s+"""), " ")
                .trim()
                .takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val searchUrl = "${mainUrl}search?s=$encoded"

        return try {
            val document = playback.httpGet(searchUrl, referer = mainUrl)
            val resultItems = document.select("div.shows-container.row div[class*=col-]")

            if (resultItems.isEmpty()) return emptyList()

            resultItems.mapIndexedNotNull { _, element ->
                try {
                    element.selectFirst("a.show.card")?.let { parseCard(it) } ?: parseCard(element)
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val document = playback.httpGet(url)

        val title = document.selectFirst("span.title, h1.title, h1, [itemprop='name'], meta[name='twitter:title']")?.let {
            if (it.tagName().equals("meta", true)) it.attr("content") else it.text()
        }?.trim()
            ?: document.selectFirst("meta[property='og:title']")?.attr("content")
                ?.replace("- Shahid4u", "", ignoreCase = true)
                ?.replace("- شاهد فور يو", "", ignoreCase = true)?.trim()
            ?: document.selectFirst("title")?.text()
                ?.replace("- Shahid4u", "", ignoreCase = true)
                ?.replace("- شاهد فور يو", "", ignoreCase = true)?.trim()
            ?: fallbackTitleFromUrl(url)
            ?: "غير متوفر"

        val posterStyle = document.selectFirst("div.poster-side div.poster, div.poster")?.attr("style").orEmpty()
        val posterRaw = document.selectFirst("div.poster-side img")?.attr("src")
            ?: document.selectFirst("div.poster img")?.attr("src")
            ?: document.selectFirst("img[itemprop='image']")?.attr("src")
            ?: document.selectFirst("meta[itemprop='image']")?.attr("content")
            ?: document.selectFirst("meta[itemprop='thumbnailUrl']")?.attr("content")
            ?: document.selectFirst("link[rel='image_src']")?.attr("href")
            ?: Regex("""--background-image-url:\s*url\(['"]?(.*?)['"]?\)""")
                .find(posterStyle)?.groupValues?.get(1)
            ?: Regex("""url\(['"]?(.*?)['"]?\)""").find(posterStyle)?.groupValues?.get(1)
            ?: document.selectFirst("meta[property='og:image']")?.attr("content")
            ?: document.selectFirst("meta[name='twitter:image']")?.attr("content")
        val poster = playback.makeAbsoluteUrl(posterRaw)

        val plot = document.selectFirst("span.description, .description, .entry-content p, .story-content, div.story, .movie-story p, p.plot, .summary, .StoryBoxText, .story-box p, [itemprop='description'], meta[itemprop='description'], .MetaDesc")?.let {
            if (it.tagName().equals("meta", true)) it.attr("content") else it.text()
        }?.trim()
            ?: document.selectFirst("meta[name='description']")?.attr("content")?.trim()
            ?: document.selectFirst("meta[property='og:description']")?.attr("content")?.trim()
        val tags = document.select("div.qualities span.q-tag a, a[href*=/category/], a[href*=/genre/]").map { it.text().trim() }.filter { it.isNotBlank() }

        val isAnime = url.contains("انمي") || title.contains("انمي") ||
                url.contains("anime", ignoreCase = true)

        val seasons = document.select("div.w-100.bg-main.rounded.my-4 a.epss[href*='/season/']")
        val episodes = ArrayList<Episode>()

        if (seasons.isNotEmpty()) {
            seasons.amap { seasonElement ->
                val seasonUrl = seasonElement.attr("href")
                val seasonDoc = playback.httpGet(seasonUrl, referer = url)

                seasonDoc.select("div.w-100.bg-main.rounded.my-4 a.epss:not([href*='/season/'])")
                    .forEach { episodeElement ->
                        val epName = episodeElement.text().trim()
                        val epUrl = episodeElement.attr("href")
                        val episodeNumber = Regex("""\d+""").find(epName)?.value?.toIntOrNull()
                        val seasonNumber =
                            Regex("""الموسم\s*(\d+)""").find(seasonElement.text())?.groupValues?.get(
                                1
                            )?.toIntOrNull()

                        episodes.add(newEpisode(epUrl) {
                            this.name = epName
                            episode = episodeNumber
                            season = seasonNumber
                            posterUrl = poster
                        })
                    }
            }
        } else {
            document.select("div.w-100.bg-main.rounded.my-4 a.epss:not([href*='/season/'])")
                .forEach { episodeElement ->
                    val epName = episodeElement.text().trim()
                    val epUrl = episodeElement.attr("href")
                    val episodeNumber = Regex("""\d+""").find(epName)?.value?.toIntOrNull()

                    episodes.add(newEpisode(epUrl) {
                        this.name = epName
                        this.episode = episodeNumber
                        this.posterUrl = poster
                    })
                }
        }

        val sortedEpisodes = episodes.sortedWith(compareBy({ it.season }, { it.episode }))

        return if (sortedEpisodes.isNotEmpty()) {
            newTvSeriesLoadResponse(title, url, if (isAnime) TvType.Anime else TvType.TvSeries, sortedEpisodes) {
                this.posterUrl = poster
                this.posterHeaders = posterheader()
                this.plot = plot
                this.tags = tags
            }
        } else {
            newMovieLoadResponse(title, url, if (isAnime) TvType.Anime else TvType.Movie, url) {
                this.posterUrl = poster
                this.posterHeaders = posterheader()
                this.plot = plot
                this.tags = tags
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.resolve(data, isCasting, subtitleCallback, callback)

    private val playback by lazy { Shahid4uPlayback({ mainUrl }, { name }) }

}
