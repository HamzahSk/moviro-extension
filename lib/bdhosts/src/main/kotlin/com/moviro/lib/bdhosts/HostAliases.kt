package com.moviro.lib.bdhosts

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink

open class HostAlias(override val mainUrl: String, private val delegate: ExtractorApi) : ExtractorApi() {
    override val name get() = delegate.name
    override val requiresReferer get() = delegate.requiresReferer
    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) =
        delegate.getUrl(url, referer, subtitleCallback, callback)
}
class StreamTapeSite : HostAlias("https://streamtape.site", com.moviro.lib.streamtapeextractor.StreamTapeExtractor())
class StreamTapeTo : HostAlias("https://streamtape.net", com.moviro.lib.streamtapeextractor.StreamTapeExtractor())
class StreamTapeToTld : HostAlias("https://streamtape.to", com.moviro.lib.streamtapeextractor.StreamTapeExtractor())
class DoodLi : HostAlias("https://dood.li", com.moviro.lib.doodextractor.DoodExtractor())
class Do7go : HostAlias("https://do7go.com", com.moviro.lib.doodextractor.DoodExtractor())
class Doply : HostAlias("https://doply.net", com.moviro.lib.doodextractor.DoodExtractor())
class Miiiixdrop : HostAlias("https://miiiixdrop.net", com.moviro.lib.mixdropextractor.MixDropExtractor())

// These aliases inherit CloudStream's VidHidePro API, which differs from the packed-only VidHide library.
class Movearnpre : com.lagradost.cloudstream3.extractors.VidHidePro() { override val mainUrl = "https://movearnpre.com" }
class Morencius : com.lagradost.cloudstream3.extractors.VidHidePro() { override val mainUrl = "https://morencius.com" }
