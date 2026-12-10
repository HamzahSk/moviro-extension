package com.moviro.lib.raghavanime

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.addAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.addMalId
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay




    data class SenshiEpData(
        val malId: Int,
        val ep: Int,
        val type: String
    )


class RaghavSenshiPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val apiHeaders get() = mapOf(
        "User-Agent" to RaghavSenshiVhost.browserUa(),
        "Accept" to "application/json, text/plain, */*",
        "Referer" to "$mainUrl/"
    )

    val cdnHeaders get() = mapOf(
        "User-Agent" to RaghavSenshiVhost.browserUa(),
        "Accept" to "*/*",
        "Accept-Language" to "en-US,en;q=0.9",
        "Origin" to mainUrl,
        "Referer" to "$mainUrl/",
        "sec-fetch-dest" to "empty",
        "sec-fetch-mode" to "cors",
        "sec-fetch-site" to "cross-site"
    )

    val streamHeaders get() = mapOf(
        "User-Agent" to RaghavSenshiVhost.browserUa(),
        "Accept" to "*/*",
        "Origin" to mainUrl,
        "Referer" to "$mainUrl/"
    )

    suspend fun getJson(url: String, timeout: Long = 20_000L): String? {
        return try {
            val res = cfGet(url, headers = apiHeaders, timeout = timeout)
            if (res.code == 200) res.text else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun probeEmbeds(malId: Int, epId: Int): List<SenshiEmbed>? {
        val text = getJson("$mainUrl/episode-embeds/$malId/$epId") ?: return null
        return try {
            parseJson<List<SenshiEmbed>>(text)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val epData = try {
            parseJson<SenshiEpData>(data)
        } catch (_: Exception) {
            return false
        }
        mainUrl = FirebaseDomainHelper.getDomain("senshi") ?: mainUrl
        RaghavSenshiVhost.refreshDomain()
        val wantDub = epData.type == "dub"

        val embeds = probeEmbeds(epData.malId, epData.ep) ?: run {
            return false
        }
        if (embeds.isEmpty()) {
            return false
        }

        val matching = embeds.filter { if (wantDub) it.isDub() else it.isSub() }
            .ifEmpty { embeds }

        val sourceIds = matching.mapNotNull { it.remote_source_id }.distinct()
        if (sourceIds.isEmpty()) {
            return false
        }

        var found = false
        for (sourceId in sourceIds) {
            val sources = fetchVidcloud(sourceId) ?: continue
            for (source in sources) {
                val files = source.filesFor(wantDub)
                if (files.isEmpty()) {
                    continue
                }

                for (track in source.subtitlesFor(wantDub)) {
                    val url = track.vtt_url?.takeIf { it.isNotBlank() } ?: track.url ?: continue
                    if (url.isBlank()) continue
                    subtitleCallback.invoke(
                        newSubtitleFile(track.label ?: "English", url) {
                            this.headers = streamHeaders
                        }
                    )
                }

                for (file in files) {
                    val master = file.src ?: continue
                    if (emitStreamLinks(master, wantDub, callback)) {
                        found = true
                    }
                }
            }
        }
        return found
    }

    suspend fun emitStreamLinks(
        master: String,
        wantDub: Boolean,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var masterText: String? = null
        for (attempt in 0..2) {
            if (attempt > 0) {
                delay(1200L)
            }
            masterText = try {
                val res = cfGet(master, headers = cdnHeaders, timeout = 20_000L)
                if (res.code == 200) res.text else null
            } catch (_: Exception) {
                null
            }
            if (masterText != null) break
        }

        // a plain master plays as it is, both audio tracks included: the token
        // wants the fetch's User-Agent and no Origin, or the CDN ignores byte ranges
        if (masterText != null && masterText.trimStart().startsWith("#EXTM3U")) {
            val height = resolutionTag.findAll(masterText)
                .mapNotNull { it.groupValues[2].toIntOrNull() }
                .maxOrNull()
            callback.invoke(
                newExtractorLink(source = name, name = "Senshi Sub & Dub", url = master, type = ExtractorLinkType.M3U8) {
                    height?.let { this.quality = it }
                    this.headers = mapOf(
                        "User-Agent" to RaghavSenshiVhost.browserUa(),
                        "Referer" to "$mainUrl/"
                    )
                }
            )
            return true
        }

        // Only an encrypted master (EM3U8v1) still needs the local proxy to decrypt it
        var playlist = masterText
        if (playlist != null && RaghavSenshiCrypt.isEncrypted(playlist)) {
            playlist = RaghavSenshiCrypt.decrypt(playlist)
        }

        if (playlist != null && playlist.startsWith("#EXTM3U")) {
            val proxyBase = RaghavSenshiProxy.register(master, playlist, senshiHeaders(cdnHeaders, master))
            if (proxyBase != null) {
                val mode = if (wantDub) "dub" else "sub"
                val variants = parseVariantQualities(playlist)
                if (variants.isEmpty()) {
                    callback.invoke(
                        newExtractorLink(source = name, name = "Senshi Sub & Dub", url = "$proxyBase/m/$mode/0/master.m3u8", type = ExtractorLinkType.M3U8)
                    )
                } else {
                    variants.forEach { q ->
                        val label = "Senshi Sub & Dub ${q.first}"
                        callback.invoke(
                            newExtractorLink(source = name, name = label, url = "$proxyBase/m/$mode/${q.second}/master.m3u8", type = ExtractorLinkType.M3U8) {
                                this.quality = getQualityFromName(q.first)
                            }
                        )
                    }
                }
                return true
            }
        }

        callback.invoke(
            newExtractorLink(source = name, name = "Senshi Sub & Dub", url = master, type = ExtractorLinkType.M3U8) {
                this.referer = "$mainUrl/"
                this.headers = streamHeaders
            }
        )
        return true
    }

    val resolutionTag = Regex("""RESOLUTION=(\d+)x(\d+)""")

    fun parseVariantQualities(master: String): List<Pair<String, Int>> {
        val lines = master.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val qualities = mutableListOf<Pair<String, Int>>()
        var currentRes: String? = null
        var pending = false
        var ordinal = 0
        for (line in lines) {
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                pending = true
                currentRes = resolutionTag.find(line)?.groupValues?.get(2)?.toIntOrNull()
                    ?.takeIf { it > 0 }?.let { "${it}p" }
            } else if (pending && !line.startsWith("#")) {
                currentRes?.let { qualities.add(it to ordinal) }
                ordinal++
                pending = false
            }
        }
        return qualities.sortedByDescending { it.first.dropLast(1).toIntOrNull() ?: 0 }
    }

    suspend fun fetchVidcloud(sourceId: Int): List<VidcloudSource>? {
        for (attempt in 0..1) {
            if (attempt > 0) {
                delay(1500L)
            }
            val result = try {
                RaghavSenshiVhost.fetchSources(sourceId)
            } catch (_: Exception) {
                null
            }
            if (result != null) return result
        }
        return null
    }

    fun SenshiEmbed.isDub(): Boolean = status?.lowercase() == "dub"

    fun SenshiEmbed.isSub(): Boolean {
        val st = status?.lowercase() ?: return false
        return st == "sub" || st == "hardsub"
    }

    fun VidcloudSource.filesFor(wantDub: Boolean): List<VidcloudFile> {
        val labeled = source.filter { !it.label.isNullOrBlank() }
        if (labeled.isEmpty()) return source
        val wanted = labeled.filter {
            val tag = it.label!!.lowercase()
            tag == "both" || tag == if (wantDub) "dub" else "sub"
        }
        return wanted
    }

    fun VidcloudTrack.isDubTrack(): Boolean {
        val label = (label ?: html ?: "").lowercase()
        return label.contains("dub") || (url ?: "").contains("ai_dub")
    }

    fun VidcloudTrack.trackLabel(): String? {
        (label ?: html)?.let { if (it.isNotBlank() && it.lowercase() != "chapter") return it }
        return null
    }

    fun VidcloudSource.subtitlesFor(wantDub: Boolean): List<VidcloudTrack> {
        val usable = tracks.filter { it.trackLabel() != null }
        val dub = usable.filter { it.isDubTrack() }
        val sub = usable.filter { !it.isDubTrack() }
        return if (wantDub) dub.ifEmpty { sub } else sub.ifEmpty { dub }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class SenshiEmbed(
        val id: Int? = null,
        val public_id: String? = null,
        val remote_source_id: Int? = null,
        val url: String? = null,
        val status: String? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VidcloudFile(
        val src: String? = null,
        val label: String? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VidcloudTrack(
        val url: String? = null,
        val vtt_url: String? = null,
        val label: String? = null,
        val html: String? = null,
        val default: Boolean? = null
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VidcloudSource(
        val source: List<VidcloudFile> = emptyList(),
        val tracks: List<VidcloudTrack> = emptyList()
    )

}
