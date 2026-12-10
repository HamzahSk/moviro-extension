package com.moviro.lib.savefileextractor

import android.content.SharedPreferences
import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.asJsoup
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class SavefileExtractor(
    private val client: OkHttpClient = com.moviro.lib.core.extractorClient,
    private val preferences: SharedPreferences? = null,
    private val subtitleLanguage: String = "eng",
) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Savefile"
    override val mainUrl = "https://savefile.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        SavefileExtractor(com.moviro.lib.core.withReferer(client, referer), preferences, subtitleLanguage).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client) }

    fun resolveStreams(url: String, prefix: String = "Savefile - ", headers: Headers? = null): List<StreamResult> {
        val httpUrl = url.toHttpUrl()
        val videoHeaders = (headers?.newBuilder() ?: Headers.Builder())
            .set("Referer", url)
            .set("Origin", "https://${httpUrl.host}")
            .build()

        val doc = client.newCall(getRequest(url, videoHeaders)).execute().asJsoup()
        val js = doc.selectFirst("script:containsData(m3u8)")!!.data()
        val masterUrl = js.takeIf(String::isNotBlank)
            ?.substringAfter("{file:\"", "")
            ?.substringBefore("\"}", "")
            ?.takeIf(String::isNotBlank)
            ?: return emptyList()

        val videoList = playlistUtils.extractFromHls(
            masterUrl,
            referer = "https://${httpUrl.host}/",
            videoNameGen = { "$prefix$it" },
        )

        val subPref = preferences?.getString(PREF_SUBTITLE_KEY, subtitleLanguage) ?: subtitleLanguage
        return videoList.map {
            it.copy(
                subtitleTracks = it.subtitleTracks.filter { tracks -> tracks.lang.contains(subPref, true) },
            )
        }
    }

    companion object {
        private const val PREF_SUBTITLE_KEY = "pref_savefile_sub_lang_key"
        private const val PREF_SUBTITLE_DEFAULT = "eng"
    }
}
