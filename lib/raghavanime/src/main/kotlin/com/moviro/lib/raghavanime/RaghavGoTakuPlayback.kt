package com.moviro.lib.raghavanime

import com.moviro.lib.gotaku.*
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope




@JsonIgnoreProperties(ignoreUnknown = true)
data class GoTakuEpisodeData(
    val episodeId: String,
    val track: String
)

    class ResolvedStream(
        val proxyUrl: String,
        val masterPlaylist: String
    )


class RaghavGoTakuPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val epData = try {
            parseJson<GoTakuEpisodeData>(data)
        } catch (_: Exception) {
            return false
        }
        if (epData.episodeId.isBlank()) return false

        val trackLabel = if (epData.track == "dub") "Dub" else "Hardsub"
        val embedUrl = GoTakuApi.fetchEmbed(epData.episodeId, epData.track) ?: return false
        val stream = resolveStream(embedUrl) ?: return false

        val qualities = parseQualities(stream.masterPlaylist)
        if (qualities.isEmpty()) {
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name $trackLabel",
                    url = "${stream.proxyUrl}/m/0/master.m3u8",
                    type = ExtractorLinkType.M3U8
                )
            )
            return true
        }
        qualities.forEach { (_, quality, index) ->
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name $trackLabel",
                    url = "${stream.proxyUrl}/m/$index/master.m3u8",
                    type = ExtractorLinkType.M3U8
                ) {
                    this.quality = quality
                }
            )
        }
        return true
    }

    suspend fun resolveStream(embedUrl: String): ResolvedStream? {
        return try {
            // the api now hands out full urls on its own download domain,
            // older responses were site relative paths
            val page = if (embedUrl.startsWith("http")) embedUrl else GoTakuApi.site() + embedUrl
            val html = app.get(
                page,
                headers = GoTakuApi.browserHeaders + mapOf("Referer" to "${GoTakuApi.site()}/")
            ).text

            val base = Regex("""data-manifest-base="([^"]+)"""").find(html)?.groupValues?.get(1) ?: return null
            val stamp = Regex("""data-manifest-stamp="([^"]+)"""").find(html)?.groupValues?.get(1) ?: return null

            // the cdn refuses the first manifest at times, a retry gets a good token
            var master: String? = null
            var manifest: GoTakuApi.ManifestInfo? = null
            for (attempt in 0 until 3) {
                manifest = GoTakuApi.fetchManifest(base, stamp) ?: continue
                val key = GoTakuCrypto.playlistKey(manifest.keySeed, manifest.token)
                val masterBytes = try {
                    val response = app.get(
                        manifest.source,
                        headers = GoTakuApi.browserHeaders + mapOf(
                            "Referer" to "${GoTakuApi.site()}/",
                            "Origin" to GoTakuApi.site()
                        )
                    )
                    if (response.isSuccessful) response.body.bytes() else null
                } catch (_: Exception) {
                    null
                } ?: continue

                master = GoTakuCrypto.decryptPlaylist(key, masterBytes)
                if (master != null && master.startsWith("#EXTM3U")) break
                master = null
            }
            if (master == null || manifest == null) return null

            val proxyBase = GoTakuProxy.register(
                manifestBase = base,
                stamp = manifest.stamp,
                token = manifest.token,
                expiresAt = manifest.expiresAt,
                keySeed = manifest.keySeed,
                segmentBytes = manifest.segmentBytes,
                masterUrl = manifest.source
            ) ?: return null

            ResolvedStream(proxyBase, master)
        } catch (_: Exception) {
            null
        }
    }

    // each link pins one variant, the player adds the resolution to the label
    fun parseQualities(master: String): List<Triple<String, Int, Int>> {
        val lines = master.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val out = mutableListOf<Triple<String, Int, Int>>()
        var index = -1
        for (i in lines.indices) {
            if (!lines[i].startsWith("#EXT-X-STREAM-INF")) continue
            val res = Regex("""RESOLUTION=(\d+)x(\d+)""").find(lines[i])?.groupValues?.get(2)?.toIntOrNull()
            val height = res ?: continue
            index++
            val label = when {
                height >= 2160 -> "2160p"
                height >= 1080 -> "1080p"
                height >= 720 -> "720p"
                height >= 480 -> "480p"
                height >= 360 -> "360p"
                else -> "${height}p"
            }
            val quality = when {
                height >= 2160 -> Qualities.P2160.value
                height >= 1080 -> Qualities.P1080.value
                height >= 720 -> Qualities.P720.value
                height >= 480 -> Qualities.P480.value
                else -> Qualities.P360.value
            }
            out.add(Triple(label, quality, index))
        }
        return out
    }


}
