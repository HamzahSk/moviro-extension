package com.moviro

import com.moviro.lib.cinedoze.*
import com.moviro.lib.bdhosts.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class CineDozePlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(CineDozeProvider())
        registerExtractorAPI(GDFlix())
        registerExtractorAPI(GDFlixCfd4())
        registerExtractorAPI(GDFlix1())
        registerExtractorAPI(GDFlix2())
        registerExtractorAPI(GDFlixVip())
        registerExtractorAPI(GDFlixIo())
        registerExtractorAPI(MultiCloudLinks())
        registerExtractorAPI(GDxFiles())
    }
}
