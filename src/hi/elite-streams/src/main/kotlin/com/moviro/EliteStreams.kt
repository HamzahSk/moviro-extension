package com.moviro

import com.moviro.lib.elitestreams.*

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.CLEARKEY_UUID
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newDrmExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink

class EliteStreams : MainAPI() {
    private val playback = EliteStreamsPlayback()
    override var mainUrl = "https://premiumplugx.com"
    override var name = "Elite Streams"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Live)
    override var lang = "hi"

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        EsFeeds.refreshDomain()
        mainUrl = EsFeeds.BASE
        if (page > 1) {
            return newHomePageResponse(request.name, emptyList<SearchResponse>(), hasNext = false)
        }
        val channels = EsFeeds.allChannels()
        val lists = mutableListOf<HomePageList>()
        EsFeeds.sources.forEach { source ->
            val items = channels.filter { it.sourceId == source.id }.map { it.toSearchResponse() }
            if (items.isNotEmpty()) {
                lists.add(HomePageList(source.label, items, isHorizontalImages = true))
            }
        }
        listOf(
            "Sports" to EsFeeds.CAT_SPORTS,
            "Movies" to EsFeeds.CAT_MOVIES,
            "Kids" to EsFeeds.CAT_KIDS
        ).forEach { (label, category) ->
            val items = channels.filter { it.category == category }.map { it.toSearchResponse() }
            if (items.isNotEmpty()) {
                lists.add(HomePageList(label, items, isHorizontalImages = true))
            }
        }
        return newHomePageResponse(lists, hasNext = false)
    }

    private fun EsFeeds.ChannelData.toSearchResponse(): SearchResponse {
        return newLiveSearchResponse(name, toPayload().toJson(), TvType.Live) {
            posterUrl = logo
        }
    }

    private fun EsFeeds.ChannelData.toPayload(): ChannelPayload {
        return ChannelPayload(
            key = key,
            name = name,
            sourceId = sourceId,
            sourceLabel = sourceLabel,
            logo = logo,
            jioId = jioId,
            streams = streams
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        if (query.isBlank()) return emptyList()
        EsFeeds.refreshDomain()
        mainUrl = EsFeeds.BASE
        return EsFeeds.allChannels()
            .filter { it.name.contains(query, ignoreCase = true) }
            .take(60)
            .map { it.toSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse? {
        EsFeeds.refreshDomain()
        mainUrl = EsFeeds.BASE
        val payload = try {
            parseJson<ChannelPayload>(url)
        } catch (_: Exception) {
            return null
        }
        return newLiveStreamLoadResponse(payload.name, url, url) {
            this.posterUrl = payload.logo
            this.plot = payload.sourceLabel
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@EliteStreams.mainUrl
            name = this@EliteStreams.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
