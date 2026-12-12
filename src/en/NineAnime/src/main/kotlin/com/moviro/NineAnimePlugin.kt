package com.moviro

import com.moviro.lib.nineanime.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class NineAnimePlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(NineAnime())
        registerExtractorAPI(NineAnimeMegaPlay())
        registerExtractorAPI(NineAnimeVidmoly())
        registerExtractorAPI(NineAnimeMoon())
    }
}
