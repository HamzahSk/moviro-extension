package com.moviro

import com.moviro.lib.kwikextractor.KwikExtractor
import com.moviro.lib.anisuge.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class AniSugePlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(AniSugeProvider())
        registerExtractorAPI(KwikExtractor())
    }
}
