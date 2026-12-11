package com.moviro.lib.bdhosts

import com.lagradost.nicehttp.Requests
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink

class MultiCloudLinks(private val http: Requests = app) : ExtractorApi() {
    override val name: String = "MultiCloudLinks"
    override val mainUrl: String = "https://new3.multicloudlinks.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = http.get(url, allowRedirects = true, timeout = 30L).document
        val metaText = "${doc.title()} ${doc.select("div.meta-item, span.meta-val, h1, h2").text()}"
        val qualityInt = extractQualityInt(metaText)
        val qualityLabel = extractQualityLabel(metaText)
        val suffix = if (qualityLabel.isNotEmpty()) " [$qualityLabel]" else ""

        doc.select("a.premium-btn[href], a[href]").forEach { anchor ->
            val href = anchor.attr("href").trim()
            val text = anchor.text().trim()
            if (href.isEmpty() || text.contains("Watch Online", ignoreCase = true) || href.contains("/watch/")) return@forEach

            when {
                text.contains("Turbo Download", ignoreCase = true) || href.contains("multidownload") -> {
                    val direct = runCatching {
                        http.get(href, allowRedirects = false, timeout = 20L).headers["Location"]
                    }.getOrNull()?.takeIf { it.startsWith("http") }
                        ?: if (href.contains("action=download")) href else "$href&action=download"
                    callback.invoke(
                        newExtractorLink("MultiCloud", "MultiCloud [Turbo R2]$suffix", direct) {
                            this.quality = qualityInt
                        }
                    )
                }

                href.contains("gdflix", ignoreCase = true) -> {
                    GDFlix().getUrl(href, url, subtitleCallback, callback)
                }
            }
        }
    }
}

class GDxFiles(private val http: Requests = app) : ExtractorApi() {
    override val name: String = "GDxFiles"
    override val mainUrl: String = "https://gdxfiles.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = http.get(url, allowRedirects = true, timeout = 30L).document
        val qualityInt = extractQualityInt(doc.title())
        val qualityLabel = extractQualityLabel(doc.title())
        val suffix = if (qualityLabel.isNotEmpty()) " [$qualityLabel]" else ""

        val r2Href = doc.selectFirst("a[href*=/file/r2/]")?.attr("href")?.trim() ?: return
        val r2Html = runCatching { http.get(r2Href, allowRedirects = true, timeout = 20L).text }.getOrNull() ?: return
        val completionUrl = Regex("""completionUrl\s*=\s*"([^"]+)"""").find(r2Html)?.groupValues?.get(1) ?: return
        val statusUrl = "${r2Href.substringBefore("?")}/status"

        val statusJson = runCatching {
            http.get(
                statusUrl,
                headers = mapOf(
                    "X-Requested-With" to "XMLHttpRequest",
                    "Accept" to "application/json"
                ),
                timeout = 15L
            ).text
        }.getOrNull().orEmpty()

        if (statusJson.contains("\"completed\"") || statusJson.contains("\"active\"")) {
            callback.invoke(
                newExtractorLink("GDxFiles", "GDxFiles [R2]$suffix", completionUrl) {
                    this.quality = qualityInt
                }
            )
        }
    }
}
