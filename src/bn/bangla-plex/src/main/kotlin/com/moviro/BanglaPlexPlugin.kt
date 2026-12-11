package com.moviro

import com.moviro.lib.banglaplex.*
import com.moviro.lib.bdhosts.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class BanglaPlexPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(BanglaPlexProvider())
        registerExtractorAPI(PasteUrlExtractor())
        registerExtractorAPI(PasteTotExtractor())
        registerExtractorAPI(StreamHG())
        registerExtractorAPI(StreamHGCom())
        registerExtractorAPI(StreamHGTo())
        registerExtractorAPI(Vibuxer())
        registerExtractorAPI(BanglaGDFlix())
        registerExtractorAPI(BanglaGDFlixVip())
        registerExtractorAPI(BanglaGDFlixNew1())
        registerExtractorAPI(BanglaGDFlixNew2())
        registerExtractorAPI(BanglaGDFlixNew3())
        registerExtractorAPI(BanglaGDFlixNew4())
        registerExtractorAPI(BanglaGDFlixNew10())
        registerExtractorAPI(BanglaGDFlixDev())
        registerExtractorAPI(BanglaGDFlixCfd())
    }
}
