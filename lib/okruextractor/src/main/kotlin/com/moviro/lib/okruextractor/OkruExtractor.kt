package com.moviro.lib.okruextractor

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.get
import com.moviro.lib.core.useAsJsoup
import okhttp3.Headers
import okhttp3.OkHttpClient

class OkruExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Okru"
    override val mainUrl = "https://ok.ru"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        OkruExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client) }

    private fun fixQuality(quality: String): String {
        val qualities = listOf(
            Pair("ultra", "2160p"),
            Pair("quad", "1440p"),
            Pair("full", "1080p"),
            Pair("hd", "720p"),
            Pair("sd", "480p"),
            Pair("low", "360p"),
            Pair("lowest", "240p"),
            Pair("mobile", "144p"),
        )
        return qualities.find { it.first == quality }?.second ?: quality
    }

    suspend fun resolveStreams(url: String, prefix: String = "", fixQualities: Boolean = true): List<StreamResult> {
        val document = client.get(url.replace("/video/", "/videoembed/"), headers).useAsJsoup()
        val videoString = document.selectFirst("[data-options]")
            ?.attr("data-options")
            ?: return emptyList<StreamResult>()

        val root = runCatching { com.moviro.lib.core.jsonInstance.readTree(videoString) }.getOrNull()
        val rawMetadata = root?.get("flashvars")?.get("metadata")
        val metadata = if (rawMetadata?.isTextual == true) {
            runCatching { com.moviro.lib.core.jsonInstance.readTree(rawMetadata.asText()) }.getOrNull()
        } else rawMetadata
        if (metadata != null) {
            val hls = listOf("hlsManifestUrl", "hlsMasterPlaylistUrl").firstNotNullOfOrNull { metadata.get(it)?.asText()?.takeIf(String::isNotBlank) }
            val videoHeaders = headers.newBuilder().set("Referer", "$mainUrl/").build()
            val direct = metadata.get("videos")?.mapNotNull { video ->
                val source = video.get("url")?.asText()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
                val quality = video.get("name")?.asText().orEmpty().let { if (fixQualities) fixQuality(it) else it }
                StreamResult(videoUrl = source, videoTitle = "Okru:$quality".addPrefix(prefix), headers = videoHeaders)
            }.orEmpty()
            val hlsVideos = hls?.let { playlist ->
                runCatching { playlistUtils.extractFromHls(playlist, referer = "$mainUrl/", videoNameGen = { "Okru:$it".addPrefix(prefix) }) }
                    .getOrElse { listOf(StreamResult(videoUrl = playlist, videoTitle = "Okru Auto".addPrefix(prefix), headers = videoHeaders)) }
            }.orEmpty()
            if (direct.isNotEmpty() || hlsVideos.isNotEmpty()) return hlsVideos + direct
        }
        return when {
            "ondemandHls" in videoString -> {
                val playlistUrl = videoString.extractLink("ondemandHls")
                playlistUtils.extractFromHls(playlistUrl, videoNameGen = { "Okru:$it".addPrefix(prefix) })
            }
            "ondemandDash" in videoString -> {
                val playlistUrl = videoString.extractLink("ondemandDash")
                playlistUtils.extractFromDash(playlistUrl, videoNameGen = { "Okru:$it".addPrefix(prefix) })
            }
            else -> videosFromJson(videoString, prefix, fixQualities)
        }
    }

    private fun String.addPrefix(prefix: String) = prefix.takeIf(String::isNotBlank)
        ?.let { "$prefix $this" }
        ?: this

    private fun String.extractLink(attr: String) = Regex("""$attr(\\*")\s*:\s*\1(.*?)\1""").find(this)?.groupValues?.get(2)
        ?.replace(STRING_REGEX, "&")
        ?: ""

    private fun videosFromJson(videoString: String, prefix: String = "", fixQualities: Boolean = true): List<StreamResult> {
        val arrayData = VIDEOS_JSON_REGEX.find(videoString)?.groupValues?.get(1)
            ?: return emptyList()

        return arrayData.split(NAME_REGEX).reversed().mapNotNull { data ->
            val videoUrl = data.extractLink("url")
            val quality = data.substringBefore("\"").trimEnd('\\').let {
                if (fixQualities) fixQuality(it) else it
            }
            val videoQuality = "Okru:$quality".addPrefix(prefix)

            if (videoUrl.startsWith("https://")) {
                StreamResult(videoUrl = videoUrl, videoTitle = videoQuality)
            } else {
                null
            }
        }
    }

    companion object {
        private val STRING_REGEX = Regex("""\\+u0026""")
        private val NAME_REGEX = Regex("""\{\s*\\*"name\\*"\s*:\s*\\*"""")
        private val VIDEOS_JSON_REGEX = Regex("""videos\\*"\s*:\s*\\*\[(.*?)(?:\]|$)""")
    }
}
