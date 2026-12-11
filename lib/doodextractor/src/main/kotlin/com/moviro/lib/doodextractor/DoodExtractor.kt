package com.moviro.lib.doodextractor

import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import okhttp3.Headers
import okhttp3.OkHttpClient
import java.net.URI

class DoodExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Dood"
    override val mainUrl = "https://doodstream.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        DoodExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    @Suppress("DEPRECATION")
    fun resolveStream(
        url: String,
        prefix: String? = null,
        redirect: Boolean = true,
        externalSubs: List<MediaTrack> = emptyList(),
    ): StreamResult? {
        return runCatching {
            val response = client.newCall(getRequest(url, doodHeaders(getBaseUrl(url)))).execute()
            val newUrl = if (redirect) response.request.url.toString() else url

            val doodHost = getBaseUrl(newUrl)
            val content = response.body.string()
            val passPath = DoodPage.passPath(content) ?: return null

            // Obtener la calidad del título de la página
            val extractedQuality = Regex("\\d{3,4}p")
                .find(content.substringAfter("<title>").substringBefore("</title>"))
                ?.groupValues
                ?.getOrNull(0)

            // Determinar la calidad a usar
            val newQuality = listOfNotNull(
                prefix,
                "Doodstream " + (extractedQuality ?: (if (redirect) "mirror" else "")),
            ).joinToString(" - ")

            // Obtener el hash MD5
            val md5 = doodHost + passPath
            val token = md5.substringAfterLast("/")
            val randomString = createHashTable()
            val expiry = System.currentTimeMillis()

            // Obtener la URL del video
            val videoUrlStart = client.newCall(
                getRequest(
                    md5,
                    doodHeaders(doodHost).newBuilder().set("Referer", newUrl).set("X-Requested-With", "XMLHttpRequest").build(),
                ),
            ).execute().body.string()
            val videoUrl = "$videoUrlStart$randomString?token=$token&expiry=$expiry"
            StreamResult(videoUrl = videoUrl, videoTitle = newQuality, headers = doodHeaders(doodHost), subtitleTracks = externalSubs)
        }.getOrNull()
    }

    fun resolveStreams(
        url: String,
        quality: String? = null,
        redirect: Boolean = true,
    ): List<StreamResult> {
        val video = resolveStream(url, quality, redirect)
        return video?.let(::listOf) ?: emptyList()
    }

    // Método para generar una cadena aleatoria
    private fun createHashTable(length: Int = 10): String {
        val alphabet = ('A'..'Z') + ('a'..'z') + ('0'..'9')
        return buildString {
            repeat(length) {
                append(alphabet.random())
            }
        }
    }

    // Método para obtener la base de la URL
    private fun getBaseUrl(url: String): String = URI(url).let {
        "${it.scheme}://${it.host}"
    }

    // Método para obtener headers personalizados
    private fun doodHeaders(host: String) = Headers.Builder().apply {
        add("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
        add("Referer", "${host.trimEnd('/')}/")
    }.build()
}
