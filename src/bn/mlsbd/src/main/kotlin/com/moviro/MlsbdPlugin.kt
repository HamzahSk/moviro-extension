package com.moviro

import com.moviro.lib.mlsbd.*
import com.moviro.lib.bdhosts.*

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class MlsbdPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(MlsbdProvider())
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
