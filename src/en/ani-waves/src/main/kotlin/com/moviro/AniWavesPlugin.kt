package com.moviro

import com.moviro.lib.animehosts.*
import com.moviro.lib.aniwaves.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class AniWavesPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(AniWaves())
        registerExtractorAPI(AniWavesEchoVideo())
        registerExtractorAPI(AniWavesFilemoon())
        registerExtractorAPI(AniWavesMyVidPlay())
    }
}
