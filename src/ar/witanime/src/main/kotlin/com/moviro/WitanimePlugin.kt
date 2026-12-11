package com.moviro

import com.moviro.lib.arabichosts.*

import com.moviro.lib.arabicmega.ArabicMegaNzExtractor

import com.moviro.lib.arabichosts.MailruExtractor
import com.moviro.lib.arabichosts.ArabicVideaExtractor as VideaExtractor

import com.moviro.lib.witanime.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class WitanimePlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(WitAnime())

        registerExtractorAPI(ArabicMegaNzExtractor())
        registerExtractorAPI(GoFileExtractor())
        registerExtractorAPI(VideaExtractor())
        registerExtractorAPI(VideasExtractor())
        registerExtractorAPI(MailruExtractor())
        registerExtractorAPI(FourSharedExtractor())
        registerExtractorAPI(YonaPlayExtractor())
        registerExtractorAPI(GoogleDriveExtractor())
    }
}
