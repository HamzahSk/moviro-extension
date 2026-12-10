package com.moviro.lib.themoviesflix

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jsoup.nodes.Element
import java.net.URLEncoder




    data class DownloadGroup(val label: String, val redirectUrl: String)

    // whole season packs arrive as zip archives, they are not playable so
    // the button and its group are dropped before the drive page is fetched

class TheMoviesFlixPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (data.isBlank()) return false

        val parts = data.split("|")
        val isTvEpisode = parts.size >= 3 &&
            parts[parts.size - 2].toIntOrNull() != null &&
            parts[parts.size - 1].toIntOrNull() != null

        val episodeNum: Int?
        val driveUrls: List<String>
        if (isTvEpisode) {
            episodeNum = parts.last().toInt()
            driveUrls = parts.dropLast(2).filter { it.isNotBlank() }
        } else {
            episodeNum = null
            driveUrls = data.split("\n").map { it.trim() }.filter { it.isNotBlank() }
        }
        if (driveUrls.isEmpty()) return false

        return coroutineScope {
            driveUrls.map { driveUrl ->
                async(Dispatchers.IO) {
                    try {
                        val page = TmfNet.fetchDrivePage(driveUrl) ?: return@async false
                        val hrefs = if (episodeNum != null) {
                            page.episodes[episodeNum] ?: emptyList()
                        } else {
                            page.links
                        }
                        if (hrefs.isEmpty()) return@async false
                        TmfSources.emitAll(
                            hrefs, page.quality, page.info,
                            "https://mobilejsr.best/", subtitleCallback, callback
                        )
                    } catch (_: Exception) {
                        false
                    }
                }
            }.awaitAll().any { it }
        }
    }


}
