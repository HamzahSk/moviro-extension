package com.moviro.lib.vegamovies

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

@JsonIgnoreProperties(ignoreUnknown = true)
data class VegaLinkData(
    val groups: List<VegaGroup> = emptyList(),
    val season: Int? = null,
    val episode: Int? = null
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VegaGroup(
        val label: String = "",
        val urls: List<String> = emptyList()
    )
}





class VegaMoviesPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun langTagOf(label: String): String =
        if (Regex("""(?i)english with subtitles""").containsMatchIn(label)) "English" else ""

    // dolby vision gets its own slot, decoders choke
    fun dvEncode(label: String): Boolean =
        Regex("""(?i)\bDV\b|dolby|hybrid""").containsMatchIn(label)

    // one link per server, quality, language and encode
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val parsed = try {
            parseJson<VegaLinkData>(data)
        } catch (_: Exception) {
            return false
        }
        val groups = parsed.groups
        if (groups.isEmpty()) return false
        VegaSources.resetSession()

        val claimed = ConcurrentHashMap.newKeySet<String>()
        val seenUrls = ConcurrentHashMap.newKeySet<String>()

        fun targetsOf(page: VegaSources.DrivePage): List<Pair<String, String>> {
            return if (parsed.episode != null) {
                page.episodes[parsed.episode]
                    ?: page.servers.takeIf { page.episodes.isEmpty() }
            } else {
                page.servers
            }.orEmpty()
        }

        // a live mirror fills the slot, a dead one waits
        suspend fun offer(server: VegaSources.Server, tier: Int, lang: String, dv: Boolean) {
            if (!seenUrls.add(server.url)) return
            val key = "${server.name}|$tier|$lang|${if (dv) "dv" else ""}"
            if (key in claimed) return
            if (!VegaSources.alive(server.url)) return
            if (claimed.add(key)) {
                val extras = buildString {
                    if (lang.isNotBlank()) append(" [").append(lang).append("]")
                    if (dv) append(" [DV]")
                }
                val linkName = if (tier > 0) {
                    "${server.name} ${tier}p$extras"
                } else {
                    server.name + extras
                }
                callback(
                    newExtractorLink(
                        source = name,
                        name = linkName,
                        url = server.url,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = tier
                    }
                )
            }
        }

        coroutineScope {
            val gate = Semaphore(6)
            groups.forEach { group ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val tier = VegaNet.qualityOf(group.label)
                        val lang = langTagOf(group.label)
                        val dv = dvEncode(group.label)
                        for (url in group.urls.distinct()) {
                            val page = try {
                                VegaSources.fetchDrivePage(url)
                            } catch (_: Exception) {
                                null
                            } ?: continue
                            for ((_label, href) in targetsOf(page)) {
                                if (href.contains("nexdrive", true)) {
                                    val nested = try {
                                        VegaSources.fetchDrivePage(href)
                                    } catch (_: Exception) {
                                        null
                                    } ?: continue
                                    for ((_innerLabel, innerHref) in targetsOf(nested)) {
                                        for (server in VegaSources.resolve(innerHref)) {
                                            offer(server, tier, lang, dv)
                                        }
                                    }
                                } else {
                                    for (server in VegaSources.resolve(href)) {
                                        offer(server, tier, lang, dv)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return true
    }

}
