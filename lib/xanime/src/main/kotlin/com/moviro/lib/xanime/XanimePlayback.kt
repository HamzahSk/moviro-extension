package com.moviro.lib.xanime

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink





class XanimePlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun parseEpisodeData(raw: String): Pair<String, String>? {
        val parts = raw.split("|")
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
        return parts[0] to parts[1]
    }

    fun audioLabel(audio: String): String = when (audio) {
        "sub" -> "SUB"
        "dub" -> "DUB"
        else -> "RAW"
    }

    fun serverName(raw: String): String =
        if (raw.all { it.isDigit() }) "Server $raw" else raw

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // cloudstream can glue mainUrl in front of non http ids, drop it
        val clean = data.removePrefix("$mainUrl/").removePrefix("/")
        val (epId, audio) = parseEpisodeData(clean) ?: return false
        if (epId.isBlank()) return false
        val sources = XanimeApi.sources(epId).filter { it.type == audio }
        if (sources.isEmpty()) return false

        val playHeaders = mapOf("User-Agent" to XanimeApi.USER_AGENT)
        val sameNameCount = HashMap<String, Int>()
        var anyEmitted = false

        for (source in sources) {
            // tokens are minted per api call so links stay fresh, probe to skip dead cdns
            val master = XanimeApi.fetchText(source.path) ?: continue
            if (!master.contains("#EXTM3U")) continue

            val count = sameNameCount.merge(source.name, 1, Int::plus) ?: 1
            val base = "Xanime ${serverName(source.name)}"
            val nameLabel = if (count > 1) "$base $count" else base
            val label = "$nameLabel (${audioLabel(audio)})"

            callback.invoke(
                newExtractorLink(
                    name,
                    label,
                    source.path,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.headers = playHeaders
                    // the master playlist carries every resolution as tracks
                    this.quality = Qualities.Unknown.value
                }
            )
            anyEmitted = true

            if (source.tracks.isNotEmpty() && XanimeApi.tracksAreReal(source)) {
                val seen = HashSet<String>()
                for (track in source.tracks) {
                    if (!seen.add(track.url)) continue
                    subtitleCallback.invoke(newSubtitleFile(track.label, track.url))
                }
            }
        }
        return anyEmitted
    }

}
