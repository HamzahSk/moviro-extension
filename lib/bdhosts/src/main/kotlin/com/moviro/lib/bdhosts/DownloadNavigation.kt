package com.moviro.lib.bdhosts

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.nicehttp.Requests
import com.lagradost.cloudstream3.utils.AppUtils
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.loadExtractor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

object DownloadNavigation {
    suspend fun saveLinks(link: String, headers: Map<String, String>, http: Requests = app): List<String> {
        val html = http.get(
            link,
            cacheTime = 60,
            timeout = 30,
            headers = headers
        )
        val doc = html.document
        val directLinks = doc.select("ul li a[href], li.py-2 > a[href]")
            .map { it.attr("href").trim() }
            .filter { it.startsWith("http") && !it.contains("savelinks.me/") }
            .distinct()
        if (directLinks.isNotEmpty()) return directLinks

        val input = doc.selectFirst("form.flex > input:nth-child(2)") ?: return emptyList()
        val mediaType = "text/plain".toMediaType()
        val body = "${input.attr("name")}=${input.attr("value")}".toRequestBody(mediaType)
        val cookieHeaderValue = html.cookies.entries.joinToString("; ") { (name, value) -> "$name=$value" }
        val unlockDoc = http.post(
            "${link.replace("/view", "")}unlock",
            requestBody = body,
            allowRedirects = true,
            cacheTime = 60,
            timeout = 30,
            headers = mapOf("Cookie" to cookieHeaderValue, "Host" to "savelinks.me")
        ).document
        return unlockDoc.select("li.py-2 > a[href]")
            .map { it.attr("href").trim() }
            .filter { it.startsWith("http") }
            .distinct()
    }
    suspend fun filePress(
        url: String, subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val json = app.get(
            url.replace("/file/", "/api/file/"),
            cacheTime = 60,
            timeout = 30,
            headers = mapOf("Referer" to url)
        ).text
        if (!json.trimStart().startsWith("{")) return
        AppUtils.parseJson<EmbedUrl>(json).data.alternativeSource.forEach {
            if (it.url.contains("embed")) {
                val streamWishUrl = app.get(
                    it.url,
                    cacheTime = 60,
                    timeout = 30
                ).document.select("iframe").attr("src")
                if (streamWishUrl.isNotEmpty()) {
                    loadExtractor(streamWishUrl, subtitleCallback, callback)
                }
            }
        }
    }
    data class EmbedUrl(
        val `data`: Data = Data()
    )
    data class Data(
        val alternativeSource: List<AlternativeSource> = listOf()
    )
    data class AlternativeSource(
        val url: String = "" // https://v1.sdsp.xyz/embed/movie/811941
    )
}
