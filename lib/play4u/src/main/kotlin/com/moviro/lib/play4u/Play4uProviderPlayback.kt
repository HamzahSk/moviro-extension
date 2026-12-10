package com.moviro.lib.play4u

import com.lagradost.api.Log
import com.lagradost.cloudstream3.Actor
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink





class Play4uProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun maxHeight(list: List<StreamQuality>?): Int? {
        return list.orEmpty()
            .mapNotNull { q ->
                q.height ?: q.slug?.removeSuffix("p")?.takeIf { it.all(Char::isDigit) }?.toIntOrNull()
            }
            .maxOrNull()
    }

    // site relative paths resolve against the site itself, a network path
    // rides the site scheme, anything else cannot be played
    fun usableLink(raw: String): String? {
        return when {
            raw.startsWith("https://") || raw.startsWith("http://") -> raw
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> "${Play4uApi.MAIN_URL}$raw"
            else -> null
        }
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // an episode click arrives as the ref json built during load, so the
        // stream url never needs a second page fetch
        val ref = try {
            parseJson<EpisodeRef>(data)
        } catch (e: Exception) {
            null
        }
        if (ref?.u != null) {
            emitLink("Play4u", ref.u, ref.q, ref.a, callback)
            return true
        }

        val html = Play4uApi.page(data) ?: return false
        val play = Play4uApi.playVar(html) ?: return false
        if (play.ok != true) return false
        val sealKey = Play4uApi.sealKeyOf(html)
        var emitted = false
        for (stream in play.streams) {
            // a page that ships the plain path plus its cdn domain still
            // resolves without the sealed url
            val link = usableLink(Play4uApi.unseal(stream.m3u8_url, sealKey))
                ?: stream.let {
                    val host = it.domain_name?.takeIf { d -> d.isNotBlank() }
                    val path = it.m3u8_path?.takeIf { p -> p.startsWith("/") }
                    if (host != null && path != null) "https://$host$path" else null
                }
            if (link == null) continue
            val audio = stream.languages.orEmpty()
                .mapNotNull { l -> l.name?.takeIf { it.isNotBlank() } }
            emitLink(
                stream.label?.takeIf { it.isNotBlank() } ?: "Play4u",
                link,
                maxHeight(stream.qualities)?.toString(),
                audio.joinToString("/").takeIf { it.isNotBlank() },
                callback
            )
            emitted = true
        }
        return emitted
    }

    suspend fun emitLink(
        label: String,
        url: String,
        quality: String?,
        audio: String?,
        callback: (ExtractorLink) -> Unit
    ) {
        val linkName = buildString {
            append(label)
            quality?.let { append(" ${it}p") }
            audio?.let { append(" · $it") }
        }
        callback.invoke(
            newExtractorLink(
                source = name,
                name = linkName,
                url = url,
                type = ExtractorLinkType.M3U8
            ) {
                this.quality = quality?.toIntOrNull() ?: 0
                this.headers = Play4uApi.streamHeaders
            }
        )
    }

}
