package com.moviro
import com.moviro.lib.animewitcher.AnimeWitcherProviderPlayback.ServerModel

import com.moviro.lib.animewitcher.AnimeWitcherProviderPlayback.ServerWords

import com.moviro.lib.animewitcher.*

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.PathParser
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class AnimeWitcherProvider : MainAPI() {
    private val playback by lazy { AnimeWitcherProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://animewitcher.com"
    override var name = "AnimeWitcher"
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie)
    override var lang = "ar"
    override val hasMainPage = true
    @Volatile
    private var algoliaAppId = "TVNESH8OZY"
    @Volatile
    private var algoliaApiKey = "b56c01ef52540ef334bcdbaa00ded9e4"
    @Volatile
    private var buAuthKey = "6f1ec205-bbe8-45ce-97eb-1bc25a94bedf"

    private fun getAlgoliaHeaders(): Map<String, String> { with(playback) {
        return mapOf(
            "X-Algolia-Application-Id" to algoliaAppId,
            "X-Algolia-API-Key" to algoliaApiKey,
            "User-Agent" to "Algolia for Android (3.27.0); Android (16)",
            "Content-Type" to "application/json; charset=UTF-8",
        )
    } }

    data class EpisodeInfo(
        val id: String,
        val name: String?,
        val number: Int,
        val imageUrl: String? = null
    )

    private fun algoliaUrl(index: String) = with(playback) {  "https://${algoliaAppId}-dsn.algolia.net/1/indexes/$index/query" }

    private suspend fun postAlgoliaQuery(index: String, body: okhttp3.RequestBody): String { with(playback) {
        val startTime = System.currentTimeMillis()
        return try {
            val response = app.post(algoliaUrl(index), requestBody = body, headers = getAlgoliaHeaders())
            if (response.code != 200) throw Exception("رمز الاستجابة ${response.code}")
            val duration = System.currentTimeMillis() - startTime
            logd("⚡ [Algolia POST Network] Succeeded in $duration ms.")
            response.text
        } catch (e: Exception) {
            val duration = System.currentTimeMillis() - startTime
            logd("⚠️ [Algolia POST Network] Failed after $duration ms: ${e.message}. Attempting keys refresh...")
            refreshAlgoliaKeys()

            val retryStartTime = System.currentTimeMillis()
            val response = app.post(algoliaUrl(index), requestBody = body, headers = getAlgoliaHeaders())
            if (response.code != 200) throw Exception("رمز الاستجابة بعد التجديد ${response.code}")
            logd("⚡ [Algolia POST Network] Retry Succeeded in ${System.currentTimeMillis() - retryStartTime} ms.")
            response.text
        }
    } }

    private suspend fun getAlgoliaObjectByPost(index: String, objectId: String): JSONObject? { with(playback) {
        val startTime = System.currentTimeMillis()
        logd("⏱️ [Algolia Object] Starting POST query for ObjectID: '$objectId'")

        val escapedId = objectId.replace("\"", "\\\"")
        val payload = JSONObject().put("params", "filters=objectID:\"$escapedId\"")
        val body = payload.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())

        return try {
            val res = postAlgoliaQuery(index, body)
            val hits = JSONObject(res).optJSONArray("hits")
            val duration = System.currentTimeMillis() - startTime
            if (hits != null && hits.length() > 0) {
                logd("✅ [Algolia Object] Found matching object. Time: $duration ms.")
                hits.getJSONObject(0)
            } else {
                logd("⚠️ [Algolia Object] Query returned empty hits. Time: $duration ms.")
                null
            }
        } catch (e: Exception) {
            val duration = System.currentTimeMillis() - startTime
            logd("❌ [Algolia Object] Query failed after $duration ms. Error: ${e.message}")
            null
        }
    } }

    private suspend fun refreshAlgoliaKeys() { with(playback) {
        try {
            val url = firestoreDocUrl("Settings/constants")
            val res = app.get(url).text
            val json = JSONObject(res)
            val fields = json.optJSONObject("fields") ?: return

            if (fields.has("search_settings")) {
                val searchSettings = fields.getJSONObject("search_settings")
                    .optJSONObject("mapValue")
                    ?.optJSONObject("fields")

                if (searchSettings != null) {
                    val newAppId = searchSettings.optJSONObject("app_id_v3")?.optString("stringValue")
                        ?: searchSettings.optJSONObject("app_id")?.optString("stringValue")
                        ?: searchSettings.optJSONObject("app_id_v2")?.optString("stringValue")
                    val newApiKey = searchSettings.optJSONObject("api_key")?.optString("stringValue")

                    if (!newAppId.isNullOrEmpty() && !newApiKey.isNullOrEmpty()) {
                        algoliaAppId = newAppId
                        algoliaApiKey = newApiKey
                        logd("✅ [Firestore Keys] Algolia AppId Updated: $algoliaAppId")
                    }
                }
            }

            if (fields.has("BU")) {
                val buSettings = fields.getJSONObject("BU")
                    .optJSONObject("mapValue")
                    ?.optJSONObject("fields")
                if (buSettings != null) {
                    val newAuthKey = buSettings.optJSONObject("auth_key")?.optString("stringValue")
                    if (!newAuthKey.isNullOrEmpty()) {
                        buAuthKey = newAuthKey
                        logd("✅ [Firestore Keys] BU Auth Key Updated: $buAuthKey")
                    }
                }
            }
        } catch (e: Exception) {
            logd("❌ [Firestore Keys] Failed to refresh keys. Error: ${e.message}")
        }
    } }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse = with(playback) {  withContext(Dispatchers.IO) {
        val indexName = "recent"
        val pageParam = (page - 1).coerceAtLeast(0)

        val attributes = URLEncoder.encode(
            "[\"name\",\"date\",\"doc_ref\",\"episode_id\",\"anime_id\",\"episode_name\",\"title\",\"poster_uri\",\"poster_url_aniList\",\"type\",\"tags\",\"thumb_uri\",\"comments_closed\",\"filler\",\"note\"]",
            "utf-8"
        )
        val params = "attributesToRetrieve=$attributes&hitsPerPage=30&page=$pageParam&query="

        val payload = JSONObject().put("params", params)
        val body = payload.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())

        val res = postAlgoliaQuery(indexName, body)
        val json = try { JSONObject(res) } catch (e: Exception) { JSONObject() }
        val hits = json.optJSONArray("hits") ?: JSONArray()

        val list = ArrayList<SearchResponse>()
        for (i in 0 until hits.length()) {
            val obj = hits.getJSONObject(i)
            val title = obj.optString("name")
            if (title.isNullOrEmpty()) continue
            val poster = obj.optString("poster_uri")
            val animeId = obj.optString("anime_id", obj.optString("objectID"))
            val fullData = URLEncoder.encode(obj.toString(), "utf-8")
            val url = "$mainUrl/watch/${URLEncoder.encode(animeId, "utf-8")}?data=$fullData"
            list.add(newAnimeSearchResponse(title, url, TvType.Anime) { this.posterUrl = poster })
        }
        return@withContext newHomePageResponse("أحدث الحلقات", list)
    } }

    override suspend fun search(query: String): List<SearchResponse> = with(playback) {  withContext(Dispatchers.IO) {
        val indexName = "series"
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val attributes = URLEncoder.encode(
            "[\"objectID\",\"name\",\"poster_uri\",\"type\",\"details\",\"tags\",\"story\",\"english_title\",\"poster\",\"rating\",\"dubbed\",\"path\"]",
            "utf-8"
        )
        val params = "attributesToRetrieve=$attributes&hitsPerPage=50&page=0&query=$encodedQuery"
        val payload = JSONObject().put("params", params)
        val body = payload.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())

        val res = postAlgoliaQuery(indexName, body)
        val json = try { JSONObject(res) } catch (e: Exception) { JSONObject() }
        val hits = json.optJSONArray("hits") ?: JSONArray()

        val results = ArrayList<SearchResponse>()
        for (i in 0 until hits.length()) {
            val obj = hits.getJSONObject(i)
            val title = obj.optString("name")
            if (title.isNullOrEmpty()) continue
            val poster = obj.optString("poster_uri")
            val animeId = obj.optString("objectID")
            val fullData = URLEncoder.encode(obj.toString(), "utf-8")
            val url = "$mainUrl/watch/${URLEncoder.encode(animeId, "utf-8")}?data=$fullData"
            results.add(newAnimeSearchResponse(title, url, TvType.Anime) { this.posterUrl = poster })
        }
        return@withContext results
    } }

    override suspend fun load(url: String): LoadResponse = with(playback) {  withContext(Dispatchers.IO) {
        val totalStartTime = System.currentTimeMillis()
        logd("====== [LOAD] PROCESS STARTED ======")
        val animeId = URLDecoder.decode(url.substringAfterLast('/').substringBefore('?'), "utf-8")
        logd("[LOAD] Extracted animeId: '$animeId'")
        val animeJson = getAlgoliaObjectByPost("series", animeId) ?: try {
            logd("⚠️ Algolia query failed or returned empty. Falling back to URL data parameter...")
            val encodedData = url.substringAfter("?data=", "")
            if (encodedData.isNotEmpty()) {
                val decodeStartTime = System.currentTimeMillis()
                val parsed = JSONObject(URLDecoder.decode(encodedData, "utf-8"))
                logd("✅ [LOAD] Decoded local fallback data in ${System.currentTimeMillis() - decodeStartTime} ms.")
                parsed
            } else {
                JSONObject()
            }
        } catch (e: Exception) {
            logd("❌ [LOAD] Failed to parse fallback URL data: ${e.message}")
            JSONObject()
        }

        val docRef = animeJson.optString("doc_ref", animeJson.optString("path", "anime_list/$animeId"))
        val cleanPath = docRef.substringAfter("anime_list/").removePrefix("/")
        val episodes = fetchEpisodes(cleanPath)

        val poster = animeJson.optString("poster_uri", animeJson.optJSONObject("poster")?.optString("medium"))

        val epList = episodes.map { info ->
            val dataStr = "$cleanPath|${info.id}"
            newEpisode(data = dataStr) {
                name = info.name ?: "الحلقة ${info.number}"
                episode = info.number
                posterUrl = info.imageUrl ?: poster
            }
        }

        val title = animeJson.optString("name", animeId)
        val details = animeJson.optJSONObject("details") ?: JSONObject()
        val plot = animeJson.optString("story").ifEmpty {
            animeJson.optJSONObject("_highlightResult")?.optJSONObject("story")?.optString("value")?.replace(Regex("</?em>"), "")
        } ?: ""

        val year = details.optString("year").toIntOrNull()
        val status = if (details.optString("state") == "مكتمل") ShowStatus.Completed else ShowStatus.Ongoing
        val tagsArray = animeJson.optJSONArray("tags")
        val tags = if (tagsArray != null) (0 until tagsArray.length()).map { tagsArray.getString(it) } else emptyList()

        logd("====== [LOAD] PROCESS ENDED - Total Duration: ${System.currentTimeMillis() - totalStartTime} ms ======")

        return@withContext newTvSeriesLoadResponse(title, url, TvType.Anime, epList) {
            this.posterUrl = poster
            this.year = year
            this.plot = plot
            this.showStatus = status
            this.tags = tags
        }
    } }

    private suspend fun fetchEpisodes(animeId: String): List<EpisodeInfo> = with(playback) {  withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val encodedAnimeId = URLEncoder.encode(animeId, "utf-8").replace("+", "%20")
        val docUrl = firestoreDocUrl("anime_list/$encodedAnimeId/episodes_summery/summery")
        val list = ArrayList<EpisodeInfo>()

        logd("⏱ [Firestore Episodes] Fetching starting for URL: $docUrl")

        try {
            val res = app.get(docUrl).text
            val json = JSONObject(res)
            val fields = json.optJSONObject("fields") ?: return@withContext emptyList()
            val episodesObj = fields.optJSONObject("episodes") ?: return@withContext emptyList()
            val arrayValue = episodesObj.optJSONObject("arrayValue") ?: return@withContext emptyList()
            val values = arrayValue.optJSONArray("values") ?: JSONArray()

            for (i in 0 until values.length()) {
                val valueItem = values.getJSONObject(i)
                val mapValue = valueItem.optJSONObject("mapValue") ?: continue
                val epFields = mapValue.optJSONObject("fields") ?: continue

                val docId = epFields.optJSONObject("doc_id")?.optString("stringValue") ?: continue
                val titleTranslated = epFields.optJSONObject("title_translated")
                    ?.optJSONObject("mapValue")
                    ?.optJSONObject("fields")

                val arName = titleTranslated?.optJSONObject("ar")?.optString("stringValue")
                val epName = arName ?: epFields.optJSONObject("name")?.optString("stringValue") ?: "الحلقة $docId"

                val numberValObj = epFields.optJSONObject("number")
                val numberStr = numberValObj?.optString("integerValue") ?: numberValObj?.optString("stringValue")
                val number = numberStr?.toIntOrNull() ?: (i + 1)

                val image = epFields.optJSONObject("thumb_uri")?.optString("stringValue")

                list.add(EpisodeInfo(docId, epName, number, image))
            }

            list.sortBy { it.number }
            val duration = System.currentTimeMillis() - startTime
            logd("✅ [Firestore Episodes] Succeeded in $duration ms. Found ${list.size} episodes.")
            return@withContext list
        } catch (e: Exception) {
            val duration = System.currentTimeMillis() - startTime
            logd("❌ [Firestore Episodes] Failed after $duration ms. Error: ${e.message}")
            return@withContext emptyList()
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)
}
