package com.moviro.lib.cinemana

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import java.net.URLEncoder
import com.lagradost.cloudstream3.Actor
import com.lagradost.cloudstream3.ActorData
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.*

class CinemanaPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, val context: Context, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 val apiV2 get() = "$mainUrl/api/android"

companion object {
         val dynamicUrlCache = mutableMapOf<String, String>()
    }

 fun extractQuality(resolution: String?): Int {
        if (resolution == null) return Qualities.Unknown.value
        val cleanRes = resolution.lowercase().trim()
        return when {
            cleanRes.contains("2160") || cleanRes.contains("4k") -> Qualities.P2160.value
            cleanRes.contains("1440") -> Qualities.P1440.value
            cleanRes.contains("1080") -> Qualities.P1080.value
            cleanRes.contains("720") -> Qualities.P720.value
            cleanRes.contains("480") -> Qualities.P480.value
            cleanRes.contains("360") -> Qualities.P360.value
            cleanRes.contains("240") -> Qualities.P240.value
            else -> Qualities.Unknown.value
        }
    }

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
                callback(
                    newExtractorLink(
                        source = name,
                        name = "",
                        url = videoUrl
                    ) {
                        this.quality = extractQuality(resolution)
                    }
                )
            } else {

            }
        }

        val detailsUrl = "$apiV2/allVideoInfo/id/$extractedId"

        app.get(detailsUrl).parsedSafe<Map<String, Any>>()?.let { detailsMap ->

            val subs = (detailsMap["translations"] as? List<Map<String, Any>>)
                ?.sortedBy { sub ->
                    when ((sub["extention"] as? String)?.lowercase()) {
                        "ass" -> 0
                        "vtt" -> 1
                        "srt" -> 2
                        else -> 3
                    }
                }

            subs?.forEach { sub ->
                val file = sub["file"] as? String
                val ext = sub["extention"] as? String ?: ""
                val originalLang = sub["name"] as? String

                val lang = when (ext.lowercase()) {
                    "ass" -> "arabic"
                    else -> originalLang
                }

                if (file != null && lang != null) {

                    subtitleCallback(
                        SubtitleFile(lang ?: "arabic", file)
                    )
                }
            }
        }

        return true
    }
}
