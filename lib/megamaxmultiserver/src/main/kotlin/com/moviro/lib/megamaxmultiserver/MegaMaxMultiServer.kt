package com.moviro.lib.megamaxmultiserver

import com.moviro.lib.megamaxmultiserver.dto.IframeResponse
import com.moviro.lib.megamaxmultiserver.dto.LeechResponse
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.UrlUtils
import com.moviro.lib.core.parseAs
import okhttp3.Headers
import okhttp3.OkHttpClient
import kotlin.math.abs

class MegaMaxMultiServer(private val client: OkHttpClient = com.moviro.lib.core.extractorClient, private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders) : com.lagradost.cloudstream3.utils.ExtractorApi() {
    override val name = "MegaMax"
    override val mainUrl = ""
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (com.lagradost.cloudstream3.SubtitleFile) -> Unit,
        callback: (com.lagradost.cloudstream3.utils.ExtractorLink) -> Unit,
    ) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        extractUrls(url).forEach { stream ->
            if (stream.name.equals("Leech", true)) {
                callback(com.lagradost.cloudstream3.utils.newExtractorLink(name, "${stream.name} ${stream.quality} ${stream.size}", stream.url) {
                    this.referer = referer.orEmpty()
                    this.headers = headers.toMap()
                    this.quality = stream.quality.removeSuffix("p").toIntOrNull() ?: 0
                })
            } else {
                com.lagradost.cloudstream3.utils.loadExtractor(stream.url, referer, subtitleCallback, callback)
            }
        }
    }

    fun extractUrls(url: String): List<Provider> {
        val type = if ("/iframe/" in url) "mirror" else "leech"
        val newHeaders = headers.newBuilder()
            .add("X-Inertia", "true")
            .add("X-Inertia-Partial-Component", "files/$type/video")
            .add("X-Inertia-Partial-Data", "streams")
            .add("X-Inertia-Version", getInertiaVersion(url))
            .build()
        val response = client.newCall(getRequest(url, newHeaders)).execute()
        val urls = mutableListOf<Provider>()
        if (type == "mirror") {
            val resolved = response.parseAs<IframeResponse>()
            resolved.props.streams.data.forEach {
                val quality = it.resolution.substringAfter("x").let(::stnQuality)
                val size = it.size.let(::convertSize)
                it.mirrors.forEach { mirror ->
                    val link = UrlUtils.fixUrl(mirror.link, url) ?: return@forEach
                    urls += Provider(link, mirror.driver, quality, size)
                }
            }
        } else {
            val resolved = response.parseAs<LeechResponse>()
            resolved.props.streams.data.forEach {
                val size = it.size.let(::convertSize)
                urls += Provider(it.file, "Leech", it.label.substringBefore(" "), size)
            }
        }
        return urls
    }

    private fun getInertiaVersion(url: String): String {
        val response = client.newCall(getRequest(url, headers)).execute()
        response.body.use { body ->
            val source = body.source()
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: continue
                VERSION_REGEX.find(line)?.groupValues?.get(1)?.let { return it }
            }
        }

        return ""
    }

    data class Provider(val url: String, val name: String, val quality: String, val size: String)

    private fun stnQuality(quality: String): String {
        val intQuality = quality.toIntOrNull() ?: return quality
        val standardQualities = listOf(144, 240, 360, 480, 720, 1080)
        val result = standardQualities.minByOrNull { abs(it - intQuality) } ?: return quality
        return "${result}p"
    }

    private fun convertSize(bits: Long): String {
        val bytes = bits / 8
        return when {
            bytes >= 1 shl 30 -> "%.2f GB".format(bytes / (1 shl 30).toDouble())
            bytes >= 1 shl 20 -> "%.2f MB".format(bytes / (1 shl 20).toDouble())
            bytes >= 1 shl 10 -> "%.2f KB".format(bytes / (1 shl 10).toDouble())
            else -> "$bytes bytes"
        }
    }

    companion object {
        private val VERSION_REGEX = Regex(""","version":"(.*?)",""")
    }
}
