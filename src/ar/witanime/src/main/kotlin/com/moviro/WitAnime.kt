package com.moviro

import com.moviro.lib.arabichosts.*

import com.moviro.lib.witanime.WitAnimePlayback.Companion.TAG
import com.moviro.lib.witanime.WitAnimePlayback.Companion.DEFAULT_UA
import com.moviro.lib.witanime.WitAnimePlayback.Companion.engineCookieJar
import com.moviro.lib.witanime.WitAnimePlayback.Companion.trustAllManager
import com.moviro.lib.witanime.WitAnimePlayback.Companion.trustAllSslSocketFactory
import com.moviro.lib.witanime.WitAnimePlayback.Companion.clientHintsInterceptor
import com.moviro.lib.witanime.WitAnimePlayback.Companion.engineClient
import com.moviro.lib.witanime.WitAnimePlayback.Companion.noRedirectClient
import com.moviro.lib.witanime.WitAnimePlayback.GateResult

import com.moviro.lib.witanime.WitAnimePlayback.ServerItem

import com.moviro.lib.witanime.*

import android.annotation.SuppressLint
import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.*
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class WitAnime : MainAPI() {
    private val playback by lazy { WitAnimePlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://witanime.site"
    override var name = "WitAnime"
    override val hasMainPage = true
    override var lang = "ar"

    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie)

    private fun fetchDocument(url: String): org.jsoup.nodes.Document { with(playback) {
        val res = engineClient.newCall(buildDocumentRequest(url)).execute()
        val body = res.body?.string().orEmpty()
        res.close()
        return Jsoup.parse(body)
    } }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        return withContext(Dispatchers.IO) {
            val document = fetchDocument(mainUrl)
            val homePageList = ArrayList<HomePageList>()

            document.select("section.mb-14").forEach { section ->
                val title = section.selectFirst("h2")?.text()?.trim() ?: return@forEach

                val items = section.select("a[href*='/watch/'], a[href*='/anime/'], a[href*='/movie/']").mapNotNull { card ->
                    val href = card.attr("href")
                    if (!href.contains("/watch/") && !href.contains("/anime/") && !href.contains("/movie/")) return@mapNotNull null

                    val name = card.selectFirst("h3")?.text()?.trim()
                        ?: card.attr("title")
                        ?: card.selectFirst("img")?.attr("alt")
                        ?: return@mapNotNull null

                    val epText = card.selectFirst("div:contains(الحلقة)")?.text()?.trim()
                    val finalTitle = if (!epText.isNullOrEmpty() && !name.contains("الحلقة")) "$name - $epText" else name
                    val poster = card.selectFirst("img")?.attr("src")

                    newAnimeSearchResponse(finalTitle, fixUrl(href), TvType.Anime) {
                        this.posterUrl = poster
                    }
                }.distinctBy { it.url }

                if (items.isNotEmpty()) {
                    homePageList.add(HomePageList(title, items))
                }
            }

            val aside = document.selectFirst("aside")
            if (aside != null) {
                val asideTitle = aside.selectFirst("h2")?.text()?.trim() ?: "أشهر أنميات الموسم"
                val asideItems = aside.select("a[href*='/anime/']").mapNotNull { item ->
                    val href = item.attr("href")
                    val name = item.selectFirst("span[dir='ltr']")?.text()?.trim() ?: return@mapNotNull null
                    val poster = item.selectFirst("img")?.attr("src")
                    newAnimeSearchResponse(name, fixUrl(href), TvType.Anime) {
                        this.posterUrl = poster
                    }
                }.distinctBy { it.url }

                if (asideItems.isNotEmpty()) {
                    homePageList.add(HomePageList(asideTitle, asideItems))
                }
            }

            newHomePageResponse(homePageList)
        }
    } }

    override suspend fun search(query: String): List<SearchResponse> { with(playback) {
        return withContext(Dispatchers.IO) {
            val url = "$mainUrl/search?q=$query"
            val document = fetchDocument(url)

            document.select("div.grid a[href*='/anime/'], div.grid a[href*='/movie/']").mapNotNull { card ->
                val href = card.attr("href")
                val title = card.selectFirst("h3")?.text()?.trim() ?: return@mapNotNull null
                val poster = card.selectFirst("img")?.attr("src")
                val isMovie = href.contains("/movie/")

                newAnimeSearchResponse(title, fixUrl(href), if (isMovie) TvType.AnimeMovie else TvType.Anime) {
                    this.posterUrl = poster
                }
            }.distinctBy { it.url }
        }
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        return withContext(Dispatchers.IO) {
            val document = fetchDocument(url)

            val title = document.selectFirst("h1 span[dir='ltr']")?.text()?.trim()
                ?: document.selectFirst("h1")?.text()?.trim()
                ?: document.selectFirst("meta[property='og:title']")?.attr("content")
                    ?.replace("مترجم", "")
                    ?.replace("اون لاين", "")
                    ?.replace("فيلم", "")
                    ?.replace("انمي", "")
                    ?.trim()
                ?: ""

            val poster = document.selectFirst("img[src*='/posters/']")?.attr("src")
                ?: document.selectFirst("div.shrink-0 img")?.attr("src")
                ?: document.selectFirst("meta[property='og:image']")?.attr("content")
                ?: document.selectFirst("meta[name='image']")?.attr("content")

            val description = document.selectFirst("p.leading-relaxed")?.text()?.trim()
                ?: document.selectFirst("meta[property='og:description']")?.attr("content")

            val isMovie = url.contains("/movie/")
            val tvType = if (isMovie) TvType.AnimeMovie else TvType.Anime

            val genres = mutableListOf<String>()
            document.select("div.flex-wrap.gap-2 span.rounded-full").forEach {
                val tag = it.text().trim()
                if (tag.isNotEmpty()) genres.add(tag)
            }

            var year: Int? = null
            var status = ShowStatus.Completed

            if (document.selectFirst("span:contains(مستمر)") != null) {
                status = ShowStatus.Ongoing
            }

            document.select("div.grid > div").forEach { box ->
                val label = box.selectFirst("span")?.text()?.trim() ?: ""
                val value = box.selectFirst("p")?.text()?.trim() ?: ""
                if (label.contains("السنة")) {
                    year = Regex("""\d{4}""").find(value)?.value?.toIntOrNull()
                }
            }

            val ratingText = document.selectFirst("span[dir='ltr']:has(svg)")?.text()?.trim()
            val rating = ratingText?.toDoubleOrNull()

            val episodes = mutableListOf<Episode>()

            if (isMovie) {
                val watchUrl = document.selectFirst("a[href*='/watch/movie/']")?.attr("href") ?: url
                episodes.add(newEpisode(fixUrl(watchUrl)) {
                    this.name = title
                    this.episode = 1
                    this.posterUrl = poster
                })
            } else {
                document.select("div[data-episode-list] a[href*='/watch/']").forEach { epTag ->
                    val epHref = epTag.attr("href")
                    val epNum = Regex("""/(\d+)$""").find(epHref)?.groupValues?.get(1)?.toIntOrNull()
                        ?: Regex("""\d+""").find(epTag.text())?.value?.toIntOrNull()

                    episodes.add(newEpisode(fixUrl(epHref)) {
                        this.name = "الحلقة ${epNum ?: ""}".trim()
                        this.episode = epNum
                        this.posterUrl = poster
                    })
                }
                episodes.sortBy { it.episode }
            }

            newAnimeLoadResponse(title, url, tvType) {
                this.posterUrl = poster
                this.plot = description
                this.tags = genres
                this.year = year
                this.showStatus = status
                this.score = rating?.let { Score.from10(it) }

                addEpisodes(DubStatus.Subbed, episodes.distinctBy { it.data })
            }
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)
}
