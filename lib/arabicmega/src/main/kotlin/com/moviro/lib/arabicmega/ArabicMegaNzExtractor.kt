package com.moviro.lib.arabicmega

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.moviro.lib.megaextractor.MegaExtractor

/** Uses the tested seekable Range/CTR server shared by Moviro providers. */
class ArabicMegaNzExtractor : ExtractorApi() {
    override val name = "Mega"
    override val mainUrl = "https://mega.nz"
    override val requiresReferer = false

    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
        val canonical = MegaPublicLink.normalize(url) ?: return
        MegaExtractor().getUrl(canonical, referer, subtitleCallback, callback)
    }
}
