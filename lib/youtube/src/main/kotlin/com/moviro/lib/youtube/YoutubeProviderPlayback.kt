package com.moviro.lib.youtube

import org.json.JSONObject
import android.content.SharedPreferences
import android.util.Log
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import okhttp3.Interceptor
import okhttp3.Response
import java.net.URLEncoder
import com.lagradost.cloudstream3.CloudStreamApp
import androidx.preference.PreferenceManager
import kotlin.collections.remove
import kotlin.text.get

class YoutubeProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String,
    private val sharedPref: SharedPreferences? = null
, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
companion object {

         val homeShorts = mutableListOf<Episode>()
        val searchShorts = mutableListOf<Episode>()
    }

class YouTubeInterceptor( val prefs: SharedPreferences?) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val requestBuilder = chain.request().newBuilder()
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Safari/537.36"
                )

            val cookieBuilder = StringBuilder()
            val visitor = prefs?.getString("VISITOR_INFO1_LIVE", null)

            if (!visitor.isNullOrBlank()) {
                cookieBuilder.append("VISITOR_INFO1_LIVE=$visitor; ")
            } else {
                cookieBuilder.append("VISITOR_INFO1_LIVE=_Mk3UVhY40g; ")
            }

            val authKeys = listOf("SID", "HSID", "SSID", "APISID", "SAPISID")
            authKeys.forEach { key ->
                val value = prefs?.getString(key, null)
                if (!value.isNullOrBlank()) {
                    cookieBuilder.append("$key=$value; ")
                }
            }
            cookieBuilder.append("PREF=f6=40000000&hl=en; CONSENT=YES+fx.456722336;")

            requestBuilder.addHeader("Cookie", cookieBuilder.toString())
            return chain.proceed(requestBuilder.build())
        }
    }

 val ytInterceptor = YouTubeInterceptor(sharedPref)

 fun Map<*, *>.getString(key: String): String? =
        this.entries.firstOrNull { (it.key as? String) == key }?.value as? String

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val videoId = data.extractYoutubeId() ?: data
        val fullUrl = "https://www.youtube.com/watch?v=$videoId"
        val context = CloudStreamApp.context
        val playerType = if (context != null) {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            prefs.getString("youtube_player_type", "advanced")
        } else {
            "advanced"
        }
        if (playerType == "classic") {
            loadExtractor(fullUrl, subtitleCallback, callback)
        } else {
            com.moviro.lib.youtubeextractor.YoutubeExtractor().getUrl(fullUrl, null, subtitleCallback, callback)
        }
        try {
            val apiUrl = "$mainUrl/youtubei/v1/player"
            val payload = mapOf(
                "context" to mapOf(
                    "client" to mapOf(
                        "clientName" to "WEB",
                        "clientVersion" to "2.20240725.01.00",
                        "hl" to "en",
                        "gl" to "US"
                    )
                ),
                "videoId" to videoId
            )

            val responseText = app.post(apiUrl, json = payload, interceptor = ytInterceptor).text

            if (responseText.isNotBlank()) {
                val root = JSONObject(responseText)
                val captions = root.optJSONObject("captions")
                val tracklist = captions?.optJSONObject("playerCaptionsTracklistRenderer")
                val captionTracks = tracklist?.optJSONArray("captionTracks")

                if (captionTracks != null && captionTracks.length() > 0) {
                    val seenSubs = mutableSetOf<String>()

                    var baseTrack = captionTracks.optJSONObject(0)
                    var baseLangCode = ""

                    for (i in 0 until captionTracks.length()) {
                        val t = captionTracks.optJSONObject(i)
                        val lang = t.optString("languageCode")
                        if (lang == "en") {
                            baseTrack = t
                            break
                        }
                    }

                    val baseUrl = baseTrack.optString("baseUrl", "")
                    baseLangCode = baseTrack.optString("languageCode", "original").lowercase()
                    for (i in 0 until captionTracks.length()) {
                        val track = captionTracks.optJSONObject(i)
                        val name = track.optJSONObject("name")?.optString("simpleText") ?: ""
                        val lang = track.optString("languageCode")
                        val url = track.optString("baseUrl")

                        val vttUrl = "$url&fmt=vtt"
                        if (!seenSubs.contains(vttUrl)) {
                            seenSubs.add(vttUrl)
                            val displayTitle = "$name ($lang)"
                            subtitleCallback(SubtitleFile(displayTitle, vttUrl))
                        }
                    }
                    if (baseUrl.isNotEmpty()) {
                        val autoLangs = listOf(
                            "aa","ab","af","ak","am","ar","as","ay","az","ba","be","bg","bho","bn","bo","br","bs","ca","ceb","co","crs",
                            "cs","cy","da","de","dv","dz","ee","el","en","eo","es","et","eu","fa","fi","fil","fj","fo","fr","fy","ga",
                            "gaa","gd","gl","gn","gu","gv","ha","haw","he","hi","hmn","hr","ht","hu","hy","id","ig","is","it","iu","iw",
                            "ja","jv","ka","kha","kk","kl","km","kn","ko","kri","ku","ky","la","lb","lg","ln","lo","lt","lua","luo","lv",
                            "mfe","mg","mi","mk","ml","mn","mr","ms","mt","my","ne","new","nl","no","nso","ny","oc","om","or","os","pa",
                            "pam","pl","ps","pt","pt-BR","pt-PT","qu","rn","ro","ru","rw","sa","sd","sg","si","sk","sl","sm","sn","so","sq",
                            "sr","ss","st","su","sv","sw","ta","te","tg","th","ti","tk","tn","to","tr","ts","tt","tum","ug","uk","ur","uz",
                            "ve","vi","war","wo","xh","yi","yo","zh-Hans","zh-Hant","zu"
                        )

                        for (targetLang in autoLangs) {
                            if (targetLang.equals(baseLangCode, true)) continue

                            val autoUrl = "$baseUrl&fmt=vtt&tlang=$targetLang"

                            if (!seenSubs.contains(autoUrl)) {
                                seenSubs.add(autoUrl)
                                val displayName = "$baseLangCode → $targetLang"
                                subtitleCallback(SubtitleFile(displayName, autoUrl))
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
        }

        return true
    }

 fun String.extractYoutubeId(): String? {
        val regex = Regex("""(?:v=|\/videos\/|embed\/|youtu\.be\/|shorts\/)([A-Za-z0-9_-]{11})""")
        return regex.find(this)?.groupValues?.getOrNull(1)
    }
}
