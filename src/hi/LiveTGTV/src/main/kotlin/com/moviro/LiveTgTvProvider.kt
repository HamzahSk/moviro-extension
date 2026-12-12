package com.moviro

import com.moviro.lib.remotedomains.FirebaseDomainHelper
import com.moviro.lib.livetgtv.*

import android.util.Base64
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newLiveSearchResponse
import com.lagradost.cloudstream3.newLiveStreamLoadResponse
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.CLEARKEY_UUID
import com.lagradost.cloudstream3.utils.DrmExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newDrmExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class LiveTgTvProvider(
    playlistName: String,
    private val playlistUrl: String,
    private val firebaseKey: String? = null
) : MainAPI() {
    private val playback = LiveTgTvProviderPlayback()
    companion object {
        private const val DEFAULT_USER_AGENT =
            "OTT Navigator/1.7.1.4 (Linux;Android 13; en; 1fin92n)"

        // the feed regenerates server side, holding the parse keeps pages instant
        private const val PLAYLIST_TTL_MS = 10L * 60L * 1000L

        private val CENC_KID = Regex("cenc:default_KID=[\"']([0-9a-fA-F\\-]{36})[\"']")
    }

    override var name = playlistName
    override var mainUrl = playlistUrl
    override var lang = "hi"
    override val hasMainPage = true
    override val hasChromecastSupport = true
    override val supportedTypes = setOf(TvType.Live)
    private val baseHeaders = mapOf("User-Agent" to DEFAULT_USER_AGENT)

    private val baseClient: OkHttpClient by lazy { clientFor(baseHeaders) }

    // generation on the feed server alone takes up to half a minute
    private fun clientFor(replacement: Map<String, String>): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .addInterceptor(HeaderReplacementInterceptor(replacement))
            .build()
    }

    private val cacheLock = Any()
    private var cachedItems: List<PlaylistItem> = emptyList()
    private var cachedAt = 0L

    private suspend fun resolvePlaylistUrl(): String {
        val override = firebaseKey
            ?.let { FirebaseDomainHelper.getDomain(it) }
            ?.trim()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val url = override ?: playlistUrl
        mainUrl = url
        return url
    }

    suspend fun channels(): List<PlaylistItem> {
        synchronized(cacheLock) {
            if (cachedItems.isNotEmpty() && System.currentTimeMillis() - cachedAt < PLAYLIST_TTL_MS) {
                return cachedItems
            }
        }
        return try {
            val url = resolvePlaylistUrl()
            val raw = getWithCustomHeaders(url)
            val parsed = IptvPlaylistParser.parse(decryptContent(raw))
            synchronized(cacheLock) {
                cachedItems = parsed
                cachedAt = System.currentTimeMillis()
                parsed
            }
        } catch (e: Exception) {
            // keep serving the last good parse while the feed is unreachable
            val fallback = synchronized(cacheLock) { cachedItems }
            if (fallback.isEmpty()) throw e
            fallback
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val byGroup = LinkedHashMap<String?, MutableList<PlaylistItem>>()
        for (channel in channels()) {
            val group = channel.attributes["group-title"]
            byGroup.getOrPut(group) { mutableListOf() }.add(channel)
        }
        val lists = byGroup.map { (group, groupChannels) ->
            HomePageList(
                group ?: "Channels",
                groupChannels.map { channel -> toSearch(channel) },
                true
            )
        }
        return newHomePageResponse(lists, false)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return emptyList()
        return channels()
            .filter { it.title?.lowercase()?.contains(q) == true }
            .map { channel -> toSearch(channel) }
    }

    private fun toSearch(channel: PlaylistItem): SearchResponse {
        val data = LoadData(
            url = channel.url ?: "",
            title = channel.title ?: "Unknown Channel",
            poster = channel.attributes["tvg-logo"] ?: "",
            nation = channel.attributes["group-title"] ?: "",
            key = channel.key ?: "",
            keyid = channel.keyid ?: "",
            userAgent = channel.userAgent ?: "",
            cookie = channel.cookie ?: "",
            licenseUrl = channel.licenseUrl ?: "",
            drmKeys = channel.drmKeys,
            headers = channel.headers
        )
        return newLiveSearchResponse(data.title, data.toJson(), TvType.Live) {
            posterUrl = data.poster.takeIf { it.startsWith("http") }
            lang = data.nation
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val data = try {
            parseJson<LoadData>(url)
        } catch (_: Exception) {
            throw ErrorLoadingException("Channel data is unreadable")
        }
        return newLiveStreamLoadResponse(data.title, url, url) {
            posterUrl = data.poster.takeIf { it.startsWith("http") }
            plot = data.nation
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return playback.apply {
            mainUrl = this@LiveTgTvProvider.mainUrl
            name = this@LiveTgTvProvider.name
        }.resolve(data, isCasting, subtitleCallback, callback)
    }

    private suspend fun getWithCustomHeaders(url: String): String {
        var finalUrl = url
        var replacement: Map<String, String>? = null
        if (url.contains("|")) {
            val parts = url.split("|", limit = 2)
            val dynamic = baseHeaders.toMutableMap()
            var changed = false
            for (pair in parts[1].split("&")) {
                val kv = pair.split("=", limit = 2)
                if (kv.size != 2) continue
                val headerName = kv[0].trim()
                val headerValue = kv[1].trim()
                dynamic.keys.firstOrNull { it.equals(headerName, ignoreCase = true) }
                    ?.let { dynamic.remove(it) }
                dynamic[headerName] = headerValue
                changed = true
            }
            finalUrl = parts[0]
            if (changed) replacement = dynamic
        }
        val client = replacement?.let { clientFor(it) } ?: baseClient
        return client.newCall(Request.Builder().url(finalUrl).build()).execute().use { response ->
            response.body?.string() ?: ""
        }
    }

    // a few feeds ship the playlist as an aes blob instead of text
    private fun decryptContent(content: String): String {
        if (content.startsWith("#EXTM3U") || content.startsWith("#EXTINF") || content.startsWith("#KODIPROP")) {
            return content
        }
        return try {
            val trimmed = content.trim()
            if (trimmed.length < 79) return trimmed
            val encrypted = trimmed.substring(0, 10) +
                trimmed.substring(34, trimmed.length - 54) +
                trimmed.substring(trimmed.length - 10)
            val iv = Base64.decode(trimmed.substring(10, 34), Base64.DEFAULT)
            val keyBytes = Base64.decode(
                trimmed.substring(trimmed.length - 54, trimmed.length - 10),
                Base64.DEFAULT
            )
            val cipher = Cipher.getInstance("AES/CBC/PKCS5PADDING")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
            String(cipher.doFinal(Base64.decode(encrypted, Base64.DEFAULT)), Charsets.UTF_8)
        } catch (_: Exception) {
            content
        }
    }

    override fun getVideoInterceptor(extractorLink: ExtractorLink): Interceptor? {
        return CookieRefreshInterceptor(extractorLink)
    }

    // stream hosts rotate set-cookies, the starting cookie has to survive every segment request
}
