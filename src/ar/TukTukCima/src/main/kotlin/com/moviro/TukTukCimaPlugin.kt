package com.moviro

import com.moviro.lib.tuktukcima.*

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class TukTukCimaPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(TukTukHd())
        registerExtractorAPI(VideolandExtractor())
    }
}
