package com.moviro.lib.tuktukcima

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.moviro.lib.arabichosts.VideolandExtractor as SharedVideoland

class VideolandExtractor : ExtractorApi() {
    override val name = "Videoland"
    override val mainUrl = "https://videoland.sbs"
    override val requiresReferer = true

    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
        SharedVideoland().getUrl(url, referer, subtitleCallback) { link ->
            link.headers = link.headers + mapOf(
                "sec-ch-ua-platform" to "\"Android\"",
                "sec-ch-ua" to "\"Chromium\";v=\"148\", \"Google Chrome\";v=\"148\", \"Not/A)Brand\";v=\"99\"",
                "sec-ch-ua-mobile" to "?1", "accept" to "*/*",
                "origin" to mainUrl, "sec-fetch-site" to "cross-site",
                "sec-fetch-mode" to "cors", "sec-fetch-dest" to "empty"
            )
            callback(link)
        }
    }
}
