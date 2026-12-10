package com.moviro.lib.anichan

import com.lagradost.api.Log
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDate
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean




    data class EpisodeRef(
        val anilistId: Int,
        val ep: Int,
        val isDub: Boolean
    )


class AniChanProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val ref = try {
            parseJson<EpisodeRef>(data)
        } catch (e: Exception) {
            Log.e("AniChan", "bad episode data: ${e.message}")
            null
        } ?: return false
        val category = if (ref.isDub) "dub" else "sub"

        val raw = AniChanWebView.fetchServers(ref.anilistId, ref.ep, category) ?: return false
        val servers = try {
            parseJson<ServersEnvelope>(raw).servers ?: emptyList()
        } catch (e: Exception) {
            Log.e("AniChan", "bad servers payload: ${e.message}")
            emptyList()
        }
        if (servers.isEmpty()) return false

        val linkHeaders = mapOf(
            "User-Agent" to AniChanApi.USER_AGENT,
            "Referer" to "$mainUrl/"
        )
        val seenSubs = HashSet<String>()
        val found = AtomicBoolean(false)

        // direct streams go out first, embeds in parallel so a dead host cannot stall the list
        val embeds = ArrayList<Server>()
        for (server in servers) {
            if (server.type.equals("embed", true) && !server.embed.isNullOrBlank()) {
                embeds.add(server)
                continue
            }
            val stream = server.stream?.takeIf { it.startsWith("http") }
                ?: server.stream?.takeIf { it.startsWith("/") }?.let { "$mainUrl$it" }
                ?: continue
            callback.invoke(
                newExtractorLink(name, serverLabel(server), stream, type = ExtractorLinkType.M3U8) {
                    this.headers = linkHeaders
                }
            )
            found.set(true)

            for (sub in server.subtitles.orEmpty()) {
                val url = sub.url?.takeIf { it.startsWith("http") } ?: continue
                val lang = sub.lang ?: "English"
                if (seenSubs.add(lang)) {
                    subtitleCallback.invoke(SubtitleFile(lang, url))
                }
            }
        }

        if (embeds.isNotEmpty()) {
            coroutineScope {
                for (server in embeds) {
                    launch {
                        if (resolveEmbed(server, ref, category, subtitleCallback, callback)) {
                            found.set(true)
                        }
                    }
                }
            }
        }
        return found.get()
    }

    suspend fun resolveEmbed(
        server: Server,
        ref: EpisodeRef,
        category: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val embed = server.embed ?: return false
        val label = serverLabel(server)

        if (embed.contains("vidhawk")) {
            val vidServer = Regex("[?&]server=([^&]+)").find(embed)?.groupValues?.get(1)
                ?: "kari"
            val embedAudio = Regex("/embed/ani/\\d+/\\d+/([a-z]+)/").find(embed)?.groupValues?.get(1)
                ?: category
            var any = false
            for (link in VidhawkResolver.resolveAll(ref.anilistId, ref.ep, embedAudio, vidServer)) {
                callback.invoke(
                    newExtractorLink(name, link.label, link.src, type = ExtractorLinkType.M3U8) {
                        this.headers = mapOf(
                            "User-Agent" to AniChanApi.USER_AGENT,
                            "Referer" to "$mainUrl/"
                        )
                    }
                )
                any = true
            }
            return any
        }

        if (server.name == "anihq" || embed.substringAfter("//").substringBefore("/").startsWith("voe.")) {
            return emitVoeMaster(embed, label, subtitleCallback, callback)
        }

        if (server.name == "kiwi") {
            val (file, kwikPage) = KiwiDownloadResolver.resolve(embed) ?: return false
            callback.invoke(
                newExtractorLink(
                    name, label, file,
                    if (file.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.headers = mapOf(
                        "User-Agent" to AniChanApi.USER_AGENT,
                        "Referer" to kwikPage
                    )
                }
            )
            return true
        }

        return loadExtractor(embed, "$mainUrl/", subtitleCallback, callback)
    }

    // voe hands out one master plus per quality variants, the master alone is enough
    suspend fun emitVoeMaster(
        embed: String,
        label: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val captured = ArrayList<ExtractorLink>()
        loadExtractor(embed, "$mainUrl/", subtitleCallback) { captured.add(it) }
        val master = captured.firstOrNull { it.url.substringBefore('?').endsWith("master.m3u8") }
            ?: captured.firstOrNull { it.url.contains(".m3u8") }
            ?: return false
        callback.invoke(
            newExtractorLink(
                name, label, master.url,
                if (master.url.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.referer = master.referer
                this.headers = master.headers
            }
        )
        return true
    }

    fun serverLabel(server: Server): String {
        val raw = (server.label ?: server.name ?: "AniChan")
            .replace("★", "")
            .replace(Regex("\\s*⧉\\s*\\(ads\\)"), "")
            .trim()
        val hardsub = server.subType.equals("hard", true)
        return if (hardsub) "$raw (Hardsub)" else raw
    }


}
