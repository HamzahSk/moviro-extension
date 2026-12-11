package com.moviro.lib.cee

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.getQualityFromName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jsoup.nodes.Element
import java.net.URLEncoder
import com.lagradost.cloudstream3.Actor
import com.lagradost.cloudstream3.ActorData
import com.lagradost.cloudstream3.utils.*

class CeeProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val apiV2 get() = "$mainUrl/api/android"

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val extractedId = data.substringAfterLast("/")

        val videosUrl = "$apiV2/transcoddedFiles/id/$extractedId"
        val videoResponse = app.get(videosUrl).parsedSafe<List<Map<String, Any>>>()

        if (videoResponse.isNullOrEmpty()) {
            return false
        }

        videoResponse.reversed().forEach { videoMap ->
            val videoUrl = videoMap["videoUrl"] as? String
            val resolution = videoMap["resolution"] as? String
            val linkName = resolution ?: "Default"

            if (videoUrl != null) {
                val headers = mapOf("Referer" to mainUrl)
                callback(
                    newExtractorLink(
                        source = name,
                        name = linkName,
                        url = videoUrl
                    ) {
                        getQualityFromName(resolution)
                    }
                )
            } else {
            }
        }

        val detailsUrl = "$apiV2/allVideoInfo/id/$extractedId"
        app.get(detailsUrl).parsedSafe<Map<String, Any>>()?.let { detailsMap ->
            (detailsMap["translations"] as? List<Map<String, Any>>)?.forEach { sub ->
                val file = sub["file"] as? String
                val lang = sub["name"] as? String
                if (file != null && lang != null) {
                    subtitleCallback(SubtitleFile(lang, file))
                }
            }
        }

        return true
    }
}
