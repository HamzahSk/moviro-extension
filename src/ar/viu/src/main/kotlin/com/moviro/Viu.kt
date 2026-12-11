package com.moviro
import com.moviro.lib.viu.ViuPlayback.PlaybackData

import com.moviro.lib.viu.ViuPlayback.PlaybackStream

import com.moviro.lib.viu.ViuPlayback.TokenData

import com.moviro.lib.viu.ViuPlayback.TokenResponse

import com.moviro.lib.viu.ViuPlayback.ViuDetailData

import com.moviro.lib.viu.ViuPlayback.ViuDetailResponse

import com.moviro.lib.viu.ViuPlayback.ViuPlaybackResponse

import com.moviro.lib.viu.ViuPlayback.ViuProductDetail

import com.moviro.lib.viu.ViuPlayback.ViuSubtitle

import com.moviro.lib.viu.*

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import java.util.UUID
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.AppUtils
import android.R.attr.mimeType
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.getQualityFromName
class Viu : MainAPI() {
    private val playback by lazy { ViuPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://www.viu.com"
    override var name = "Viu"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.AsianDrama)

     // Iraq/MENA

     // Arabic

    private suspend fun getAuthenticatedHeaders(): Map<String, String> { with(playback) {
        val token = getAuthToken()
        return baseHeaders + mapOf("Authorization" to "Bearer $token")
    } }
    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse { with(playback) {
        val headers = getAuthenticatedHeaders()
        val items = ArrayList<HomePageList>()
        val url = "$mobileApiUrl?r=/home/index" +
                "&platform_flag_label=phone" +
                "&language_flag_id=$languageId" +
                "&ut=0" +
                "&area_id=$areaId" +
                "&os_flag_id=2" +
                "&countryCode=$countryCode"

        val response = app.get(url, headers = headers).parsedSafe<ViuHomeResponse>()
        val data = response?.data ?: return newHomePageResponse(items)
        if (!data.banners.isNullOrEmpty()) {
            val bannerItems = data.banners.mapNotNull { it.toSearchResponse() }
            if (bannerItems.isNotEmpty()) {
                items.add(HomePageList("Featured", bannerItems))
            }
        }
        data.grids?.forEach { grid ->
            val title = grid.name ?: "Unknown Category"
            val products = grid.products?.mapNotNull { it.toSearchResponse() }

            if (!products.isNullOrEmpty()) {
                items.add(HomePageList(title, products))
            }
        }

        return newHomePageResponse(items)
    } }
    private fun ViuHomeItem.toSearchResponse(): SearchResponse? {
        val name = this@toSearchResponse.seriesName ?: this@toSearchResponse.title?.takeIf { it.isNotEmpty() } ?: this@toSearchResponse.synopsis?.split("-")?.firstOrNull() ?: "Unknown"
        val image = this@toSearchResponse.coverLandscapeImage
            ?: this@toSearchResponse.seriesCoverLandscapeImage
            ?: this@toSearchResponse.imageUrl // البانر عادة يكون أفقي
            ?: this@toSearchResponse.coverImageUrl // احتياطي عمودي
            ?: this@toSearchResponse.productImageUrl

        val isMovieType = this@toSearchResponse.isMovie == 1
        val type = if (isMovieType) TvType.Movie else TvType.TvSeries

        val finalId = if (isMovieType) (this@toSearchResponse.productId ?: this@toSearchResponse.id) else (this@toSearchResponse.seriesId ?: this@toSearchResponse.id)
        if (finalId == null) return null

        val dataUrl = "$mainUrl/load?type=${if (isMovieType) "movie" else "series"}&id=$finalId"

        return if (isMovieType) {
            newMovieSearchResponse(name, dataUrl, type) {
                this.posterUrl = image
            }
        } else {
            newTvSeriesSearchResponse(name, dataUrl, type) {
                this.posterUrl = image
            }
        }

    }    override suspend fun search(query: String): List<SearchResponse> {
        return search(query, 1)?.items ?: emptyList()
    }
    override suspend fun search(query: String, page: Int): SearchResponseList? { with(playback) {
        val headers = getAuthenticatedHeaders()
        val url =
            "$mobileApiUrl?platform_flag_label=web&r=/search/video" +
                    "&keyword=$query&page=$page&limit=20" +
                    "&area_id=$areaId&language_flag_id=$languageId"

        val resp = app.get(url, headers = headers)
            .parsedSafe<ViuSearchResponse>()

        val results = ArrayList<SearchResponse>()
        resp?.data?.series?.forEach { item ->
            val seriesId = item.seriesId ?: item.id ?: return@forEach
            val title = item.seriesName ?: item.name ?: return@forEach

            val dataUrl = "$mainUrl/load?type=series&id=$seriesId"

            results.add(
                newTvSeriesSearchResponse(
                    title,
                    dataUrl,
                    TvType.TvSeries
                ) {
                    posterUrl = item.coverImage ?: item.posterUrl
                }
            )
        }
        resp?.data?.movies?.forEach { item ->
            val productId = item.productId ?: return@forEach
            val title = item.name ?: item.title ?: return@forEach

            val dataUrl = "$mainUrl/load?type=movie&id=$productId"

            results.add(
                newMovieSearchResponse(
                    title,
                    dataUrl,
                    TvType.Movie
                ) {
                    posterUrl = item.coverImage ?: item.posterUrl
                }
            )
        }
        val merged = results
        return newSearchResponseList(merged, merged.isNotEmpty())
    } }

    override suspend fun load(url: String): LoadResponse? { with(playback) {
        val headers = getAuthenticatedHeaders()
        val uri = android.net.Uri.parse(url)
        val seriesId = uri.getQueryParameter("id") ?: return null
        val epUrl = "$mobileApiUrl?platform_flag_label=phone&os_flag_id=2" +
                "&r=/vod/product-list" +
                "&series_id=$seriesId" +
                "&size=1000" +
                "&area_id=$areaId" +
                "&language_flag_id=$languageId"

        val resp = app.get(epUrl, headers = headers).parsedSafe<ViuEpisodeListResponse>()
        val products = resp?.data?.products ?: return null
        if (products.isEmpty()) return null
        val episodes = products.mapNotNull { ep ->
            val ccsId = ep.ccsProductId ?: return@mapNotNull null
            val productId = ep.productId ?: return@mapNotNull null

            newEpisode(ccsId) {
                data = mapOf(
                    "ccs" to ccsId,
                    "pid" to productId
                ).toJson()
                name = ep.synopsis?.trim() ?: "Episode ${ep.number}"

                episode = ep.number?.toIntOrNull()
                posterUrl = ep.coverImage
                description = ep.description
            }
        }.sortedBy { it.episode }
        val first = products.firstOrNull()
        val seriesTitle = first?.seriesCategoryName ?: "Unknown Series" // أو يمكن جلبه من loadLinks لاحقاً

        return newTvSeriesLoadResponse(
            first?.synopsis?.split("-")?.firstOrNull()?.trim() ?: "Viu Series", // محاولة استخراج اسم المسلسل من اسم الحلقة
            url,
            TvType.TvSeries,
            episodes
        ) {
            posterUrl = first?.coverImage
            plot = first?.description
        }
    } }
    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)

    private fun ViuItem.toSearchResponse(): SearchResponse? { with(playback) {
        val id = this@toSearchResponse.productId ?: this@toSearchResponse.id ?: return null
        val title = this@toSearchResponse.seriesName ?: this@toSearchResponse.name ?: this@toSearchResponse.title ?: "Unknown"
        val image = this@toSearchResponse.coverImage ?: this@toSearchResponse.posterUrl

        return newMovieSearchResponse(title, "https://www.viu.com/product/$id", TvType.TvSeries) {
            this.posterUrl = image
        }
    } }

    data class ViuResponse(
        @JsonProperty("data") val data: ViuData?
    )

    data class ViuSearchResponse(
        @JsonProperty("data") val data: ViuSearchData?
    )

    data class ViuSearchData(
        @JsonProperty("series") val series: List<ViuItem>?,
        @JsonProperty("movie") val movies: List<ViuItem>?
    )

    data class ViuData(
        @JsonProperty("items") val items: List<ViuItem>?
    )

    data class ViuSeries(
        @JsonProperty("id") val id: String?,
        @JsonProperty("name") val name: String?,
        @JsonProperty("series_id") val seriesId: String?,
    )

    data class ViuItem(
        @JsonProperty("product_id") val productId: String?,
        @JsonProperty("id") val id: String?,
        @JsonProperty("series_id") val seriesId: String?,
        @JsonProperty("series_name") val seriesName: String?,
        @JsonProperty("name") val name: String?,
        @JsonProperty("title") val title: String?,
        @JsonProperty("description") val description: String?,
        @JsonProperty("synopsis") val synopsis: String?,
        @JsonProperty("cover_image_url") val coverImage: String?,
        @JsonProperty("poster_url") val posterUrl: String?,
        @JsonProperty("is_movie") val isMovie: Int?,
        @JsonProperty("number") val number: String?,
        @JsonProperty("ccs_product_id") val ccsProductId: String?,
        @JsonProperty("subtitles") val subtitles: List<ViuSubtitle>?
    )

    data class ViuEpisodeListResponse(
        @JsonProperty("data") val data: ViuEpisodeListData?
    )

    data class ViuEpisodeListData(
        @JsonProperty("product_list") val products: List<ViuProductItem>?
    )

    data class ViuProductItem(
        @JsonProperty("product_id") val productId: String?,
        @JsonProperty("ccs_product_id") val ccsProductId: String?,
        @JsonProperty("number") val number: String?,
        @JsonProperty("synopsis") val synopsis: String?,
        @JsonProperty("description") val description: String?,

        @JsonProperty("cover_image_url") val coverImage: String?,
        @JsonProperty("series_category_name") val seriesCategoryName: String?
    )

    data class ViuHomeResponse(
        @JsonProperty("data") val data: ViuHomeData?
    )

    data class ViuHomeData(
        @JsonProperty("banner") val banners: List<ViuHomeItem>?,
        @JsonProperty("grid") val grids: List<ViuHomeGrid>?
    )

    data class ViuHomeGrid(
        @JsonProperty("name") val name: String?,
        @JsonProperty("product") val products: List<ViuHomeItem>?
    )

    data class ViuHomeItem(
        @JsonProperty("id") val id: String?,
        @JsonProperty("product_id") val productId: String?,
        @JsonProperty("series_id") val seriesId: String?,

        @JsonProperty("series_name") val seriesName: String?,
        @JsonProperty("title") val title: String?,
        @JsonProperty("synopsis") val synopsis: String?,
        @JsonProperty("image_url") val imageUrl: String?, // عادة للبانر
        @JsonProperty("cover_image_url") val coverImageUrl: String?,
        @JsonProperty("product_image_url") val productImageUrl: String?,
        @JsonProperty("cover_landscape_image_url") val coverLandscapeImage: String?,
        @JsonProperty("series_cover_landscape_image_url") val seriesCoverLandscapeImage: String?,

        @JsonProperty("is_movie") val isMovie: Int?
    )
}
