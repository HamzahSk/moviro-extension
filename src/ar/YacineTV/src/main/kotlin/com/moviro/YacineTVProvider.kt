package com.moviro

import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.FB_PROJECT_ID
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.FB_PROJECT_NUMBER
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.FB_APP_ID
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.FB_API_KEY
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.FB_PKG
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.FB_CERT
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.PREF_SAVED_DOMAIN_KEY
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.cachedUrl
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.cachedEtag
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.cachedFid
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.Companion.cachedToken
import com.moviro.lib.yacinetv.YacineTVProviderPlayback.FirebaseInstallationResponse

import com.moviro.lib.yacinetv.YacineTVProviderPlayback.LinkData

import com.moviro.lib.yacinetv.YacineTVProviderPlayback.RemoteConfigResponse

import com.moviro.lib.yacinetv.YacineTVProviderPlayback.YacineData

import com.moviro.lib.yacinetv.YacineTVProviderPlayback.YacineResponse

import com.moviro.lib.yacinetv.*

import android.content.Context
import android.content.Intent
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.core.graphics.PathParser

class YacineTVProvider : MainAPI() {
    private val playback by lazy { YacineTVProviderPlayback({ mainUrl }, { name }, setBaseUrl = { mainUrl = it }) }

    override var mainUrl = "https://def11.ycnapi.com/api"

    override var name = "Yacine TV"
    override val hasMainPage = true
    override var lang = "ar"
    override val supportedTypes = setOf(TvType.Live)

    private suspend fun fetchYacine(path: String): YacineResponse? = with(playback) {  withContext(Dispatchers.IO) {
        val currentSavedUrl = getSavedApiUrl()
        val initialEndpoints = listOf(currentSavedUrl, fallbackUrl).distinct()

        for (baseUrl in initialEndpoints) {
            val res = executeYacineRequest(baseUrl, path)
            if (res != null) {
                saveApiUrl(baseUrl)
                return@withContext res
            }
        }

        val newDynamicUrl = syncDynamicApiUrl()

        if (!initialEndpoints.contains(newDynamicUrl)) {
            val res = executeYacineRequest(newDynamicUrl, path)
            if (res != null) {
                saveApiUrl(newDynamicUrl)
                return@withContext res
            }
        }

        null
    } }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse = with(playback) {  withContext(Dispatchers.IO) {
        val categories = fetchYacine("categories")?.data ?: emptyList()

        val homePageLists = categories.map { cat ->
            async {
                val channels = fetchYacine("categories/${cat.id}/channels")?.data ?: emptyList()
                if (channels.isEmpty()) return@async null

                val channelItems = channels.map { chan ->
                    val data = LinkData(chan.id ?: "", chan.name ?: "Unknown", chan.logo).toJson()
                    newLiveSearchResponse(chan.name ?: "Unknown", data, TvType.Live) {
                        this.posterUrl = chan.logo
                    }
                }
                HomePageList(cat.name ?: "Category", channelItems)
            }
        }.awaitAll().filterNotNull()

        newHomePageResponse(homePageLists)
    } }

    override suspend fun search(query: String): List<SearchResponse> = with(playback) {  withContext(Dispatchers.IO) {
        val categories = fetchYacine("categories")?.data ?: emptyList()
        val deferredList = categories.map { cat ->
            async {
                val channels = fetchYacine("categories/${cat.id}/channels")?.data ?: emptyList()
                channels.filter { it.name?.contains(query, ignoreCase = true) == true }.map { chan ->
                    val data = LinkData(chan.id ?: "", chan.name ?: "Unknown", chan.logo).toJson()
                    newLiveSearchResponse(chan.name ?: "Unknown", data, TvType.Live) {
                        this.posterUrl = chan.logo
                    }
                }
            }
        }
        deferredList.awaitAll().flatten()
    } }

    override suspend fun load(url: String): LoadResponse { with(playback) {
        val data = parseJson<LinkData>(url)
        return newMovieLoadResponse(
            data.name,
            url,
            TvType.Live,
            url
        ) {
            this.posterUrl = data.poster
            this.plot = "شاهد بث مباشر لقناة ${data.name}"
        }
    } }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = playback.loadLinks(data, isCasting, subtitleCallback, callback)

}
