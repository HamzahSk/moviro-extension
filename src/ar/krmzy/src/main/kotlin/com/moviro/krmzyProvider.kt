
package com.moviro

import com.moviro.lib.krmzy.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import org.jsoup.nodes.Element
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.network.CloudflareKiller
import okhttp3.Interceptor
import com.lagradost.cloudstream3.utils.M3u8Helper
import java.net.URI

class krmzyProvider : MainAPI() {
    private val playback by lazy { krmzyProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://krmzi.org"
    override var name = "قرمزي"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(
        TvType.TvSeries
    )

    override val mainPage = mainPageOf(
        "$mainUrl/series-list/page/" to "جميع المسلسلات",
    )

    private fun Element.toSearchResponse(): SearchResponse? { with(playback) {
        val link = this@toSearchResponse.selectFirst("a") ?: return null
        val href = link.attr("href")
        val title = link.selectFirst("div.title")?.text()?.trim() ?: link.attr("title")
        val posterUrl = link.selectFirst("div.imgSer, div.imgBg")?.attr("style")?.let {
            Regex("""url\(['"]?(.*?)['"]?\)""").find(it)?.groupValues?.get(1)
        }

        return newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
            this.posterUrl = posterUrl
        }
    } }
    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse { with(playback) {

        val document = app.get(request.data + page, interceptor = cfInterceptor).document
        val home = document.select("article.postEp").mapNotNull {
            it.toSearchResponse()
        }
        return newHomePageResponse(request.name, home)
    } }

    override suspend fun search(query: String): List<SearchResponse> {
        return search(query, 1)?.items ?: emptyList()
    }

    override suspend fun search(query: String, page: Int): SearchResponseList? { with(playback) {

        val url = if (page > 1) {

            "$mainUrl/search/$query/page/$page/"
        } else {

            "$mainUrl/?s=$query"
        }

        val document = app.get(url, interceptor = cfInterceptor).document

        val items = document.select("div.block-post").mapNotNull {
            it.toSearchResponse()
        }

        return newSearchResponseList(items, items.isNotEmpty())
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        val document = app.get(url, interceptor = cfInterceptor).document

        val seriesUrl = document.selectFirst("div.singleSeries div.info h1 a")?.attr("href")
        if (seriesUrl != null) {

            return load(seriesUrl)
        }

        val title = document.selectFirst("div.info h1")?.text()?.trim() ?: ""
        val poster = document.selectFirst("div.cover div.img")?.attr("style")
            ?.substringAfter("url(")?.substringBefore(")")
        val description = document.selectFirst("div.story")?.text()?.trim()

        if (url.contains("/movies/")) {
            return newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = description
            }
        } else {
            val episodes = document.select("article.postEp").mapNotNull {
                val epUrl = it.selectFirst("a")?.attr("href") ?: return@mapNotNull null
                val epTitle = it.selectFirst("div.title")?.text()?.trim()
                val epNum = it.selectFirst("div.episodeNum span:last-child")?.text()?.toIntOrNull()

                val epPoster = it.selectFirst("div.imgSer")
                    ?.attr("style")
                    ?.substringAfter("url(")?.substringBefore(")")

                newEpisode(epUrl) {
                    name = epTitle
                    episode = epNum
                    posterUrl = epPoster // إضافة الصورة لكل حلقة
                }
            }.reversed()

            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = description
            }
        }
    } }

    /**
     * دالة مساعدة لمحاكاة منطق البايثون في فحص الريفير المناسب للتشغيل.
     * تتحقق من: رابط الـ Iframe نفسه، ثم qesen، ثم newaat.
     */

    /**
     * تم تعديل الدالة لتقبل قائمة من الـ Referers وتجربها بالتتابع
     */

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)
}
