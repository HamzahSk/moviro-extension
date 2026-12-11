package com.moviro.lib.alooytv

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll

class AlooyTvProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
 var actualDomain: String? = null

 suspend fun getActualDomain(): String {
    actualDomain?.let { return it }

    return try {
        val doc = app.get(mainUrl).document
        val targetLink = doc.select("a").firstOrNull {
            it.text().contains("أحدث الحلقات") || it.attr("href").contains("alooy")
        }?.attr("abs:href")

        if (!targetLink.isNullOrBlank()) {
            val uri = java.net.URI(targetLink)
            val domain = "${uri.scheme}://${uri.host}"
            actualDomain = domain
            domain
        } else {
            "https://bh.alooy-tv.xyz" // تم تحديث الرابط الاحتياطي أيضاً
        }
    } catch (e: Exception) {
        "https://bh.alooy-tv.xyz"
    }
}

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val domain = getActualDomain()
        val document = app.get(data).document

        document.select("video source").forEach { source ->
            val videoUrl = source.attr("abs:src").ifBlank { source.attr("src") }
            if (videoUrl.isNotBlank()) {
                callback.invoke(
                    newExtractorLink(this.name, "AlooyTv Server", videoUrl) {
                        referer = "$domain/"
                        quality = Qualities.Unknown.value
                    }
                )
            }
        }
        return true
    }
}
