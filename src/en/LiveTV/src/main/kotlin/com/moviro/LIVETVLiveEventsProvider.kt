package com.moviro

import com.moviro.lib.livetv.*

import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.CLEARKEY_UUID
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newDrmExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LIVETVLiveEventsProvider(
    override var name: String = "LIVE TV Live Events",
    private val mode: String = "live",
) : MainAPI() {
    private val playback = LIVETVLiveEventsProviderPlayback()
    companion object {
        var context: android.content.Context? = null
    }

    override var mainUrl = "https://reliablewebcenter.online"
    override var lang = "en"
    override val hasMainPage = true
    override val hasChromecastSupport = true
    override val supportedTypes = setOf(
        TvType.Live,
    )

    private fun createDisplayTitle(channel: LIVETVChannel): String {
        val eventInfo = channel.eventInfo
        if (eventInfo != null &&
            !eventInfo.teamA.isNullOrBlank() &&
            !eventInfo.teamB.isNullOrBlank()
        ) {
            return if (isSameTeam(eventInfo.teamA, eventInfo.teamB)) {
                eventInfo.teamA.orEmpty()
            } else {
                "${eventInfo.teamA} vs ${eventInfo.teamB}"
            }
        }
        return channel.title ?: "Unknown"
    }

    private fun getEventStatus(channel: LIVETVChannel): String {
        val eventInfo = channel.eventInfo ?: return ""
        val now = System.currentTimeMillis()

        return try {
            val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm:ss Z", Locale.US)
            val startTime = eventInfo.startTime?.let { dateFormat.parse(it)?.time }
            val endTime = eventInfo.endTime?.let { dateFormat.parse(it)?.time }

            when {
                endTime != null && now >= endTime -> "ENDED"
                startTime != null && now < startTime -> "UPCOMING"
                startTime != null && now >= startTime -> "LIVE"
                else -> ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun isEventLive(channel: LIVETVChannel): Boolean {
        val eventInfo = channel.eventInfo ?: return false
        val now = System.currentTimeMillis()

        return try {
            val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm:ss Z", Locale.US)
            val startTime = eventInfo.startTime?.let { dateFormat.parse(it)?.time }
            val endTime = eventInfo.endTime?.let { dateFormat.parse(it)?.time }

            (endTime == null || now < endTime) && startTime != null && now >= startTime
        } catch (_: Exception) {
            false
        }
    }

    private fun isEventEnded(channel: LIVETVChannel): Boolean {
        val eventInfo = channel.eventInfo ?: return false
        val now = System.currentTimeMillis()

        return try {
            val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm:ss Z", Locale.US)
            val endTime = eventInfo.endTime?.let { dateFormat.parse(it)?.time }
            endTime != null && now >= endTime
        } catch (_: Exception) {
            false
        }
    }

    private fun isSameTeam(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) {
            return false
        }
        return a.trim().equals(b.trim(), ignoreCase = true)
    }

    private fun generateMatchCardUrl(channel: LIVETVChannel): String {
        val eventInfo = channel.eventInfo
        val title = java.net.URLEncoder.encode(eventInfo?.eventName ?: channel.title ?: "", "UTF-8")
        val teamA = java.net.URLEncoder.encode(eventInfo?.teamA ?: "Team A", "UTF-8")
        val teamB = java.net.URLEncoder.encode(eventInfo?.teamB ?: "Team B", "UTF-8")
        val sameTeams = isSameTeam(eventInfo?.teamA, eventInfo?.teamB)
        var teamAImg = eventInfo?.teamAFlag ?: ""
        if (teamAImg.isBlank() && sameTeams) {
            teamAImg = eventInfo?.teamBFlag ?: ""
        }
        val teamBImg = if (sameTeams) "" else (eventInfo?.teamBFlag ?: "")
        val eventLogo = eventInfo?.eventBanner ?: ""
        val isLive = isEventLive(channel)
        val isEnded = isEventEnded(channel)
        val time = try {
            eventInfo?.startTime?.let {
                val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm:ss Z", Locale.US)
                val displayFormat = SimpleDateFormat("MMM dd, yyyy hh:mm a z", Locale.US)
                dateFormat.parse(it)?.let { d ->
                    java.net.URLEncoder.encode(displayFormat.format(d), "UTF-8")
                } ?: ""
            } ?: ""
        } catch (_: Exception) {
            ""
        }
        return buildString {
            append("https://card.cncverse.dpdns.org/?")
            append("title=$title")
            append("&teamA=$teamA")
            if (!sameTeams) append("&teamB=$teamB")
            if (teamAImg.isNotBlank()) append("&teamAImg=$teamAImg")
            if (teamBImg.isNotBlank()) append("&teamBImg=$teamBImg")
            if (eventLogo.isNotBlank()) append("&eventLogo=$eventLogo")
            if (time.isNotBlank()) append("&time=$time")
            append("&isLive=$isLive")
            append("&isEnded=$isEnded")
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        LIVETVProviderManager.refreshFromFirebase()

        val channels = if (mode == "highlights") {
            LIVETVProviderManager.fetchHighlights()
        } else {
            LIVETVProviderManager.fetchLiveEvents()
        }

        return newHomePageResponse(
            channels.groupBy { it.category ?: "Other" }.map { (category, categoryChannels) ->
                val searchResponses = categoryChannels
                    .sortedWith(
                        compareBy<LIVETVChannel> { channel ->
                            when (getEventStatus(channel)) {
                                "LIVE" -> 0
                                "UPCOMING" -> 1
                                "ENDED" -> 2
                                else -> 3
                            }
                        }.thenBy { channel ->
                            try {
                                channel.eventInfo?.startTime?.let {
                                    SimpleDateFormat("yyyy/MM/dd HH:mm:ss Z", Locale.US).parse(it)?.time
                                } ?: Long.MAX_VALUE
                            } catch (_: Exception) {
                                Long.MAX_VALUE
                            }
                        }
                    )
                    .map { channel -> channel.toSearchResponse() }
                HomePageList(
                    name = category,
                    list = searchResponses,
                    isHorizontalImages = true,
                )
            },
            hasNext = false,
        )
    }

    private fun LIVETVChannel.toSearchResponse(): LiveSearchResponse {
        val displayTitle = createDisplayTitle(this)
        val status = getEventStatus(this)
        val fullTitle = if (status.isNotBlank()) "$status $displayTitle" else displayTitle
        val posterUrl = if (cat == "Custom" && !image.isNullOrBlank()) {
            image
        } else {
            generateMatchCardUrl(this)
        }
        val loadData = LiveEventLoadData(
            channelId = id ?: "",
            title = displayTitle,
            poster = posterUrl.orEmpty(),
            category = category,
            eventInfo = eventInfo,
            formats = formats ?: emptyList(),
        )
        return newLiveSearchResponse(
            name = fullTitle,
            url = loadData.toJson(),
            type = TvType.Live,
        ) { this.posterUrl = posterUrl }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val channels = if (mode == "highlights") {
            LIVETVProviderManager.fetchHighlights()
        } else {
            LIVETVProviderManager.fetchLiveEvents()
        }
        return channels
            .filter { channel ->
                val searchText = listOfNotNull(
                    channel.title,
                    channel.eventInfo?.teamA,
                    channel.eventInfo?.teamB,
                    channel.eventInfo?.eventName,
                ).joinToString(" ")
                searchText.contains(query, ignoreCase = true)
            }
            .map { it.toSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse {
        val data = parseJson<LiveEventLoadData>(url)

        val plot = buildString {
            data.eventInfo?.let { info ->
                info.eventName?.let { append("Tournament: $it\n") }
                info.startTime?.let { startTime ->
                    try {
                        val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm:ss Z", Locale.US)
                        val displayFormat = SimpleDateFormat("MMM dd, yyyy HH:mm z", Locale.US)
                        append("Starts: " + displayFormat.format(dateFormat.parse(startTime)!!) + "\n")
                    } catch (_: Exception) {
                        append("Starts: $startTime\n")
                    }
                }
            }
            if (data.formats.isNotEmpty()) {
                append("\nAvailable servers: ${data.formats.size}")
            }
        }

        return newLiveStreamLoadResponse(data.title, url, url) {
            this.posterUrl = data.poster
            this.plot = plot.ifBlank { null }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        return playback.apply {
            mainUrl = this@LIVETVLiveEventsProvider.mainUrl
            name = this@LIVETVLiveEventsProvider.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

}
