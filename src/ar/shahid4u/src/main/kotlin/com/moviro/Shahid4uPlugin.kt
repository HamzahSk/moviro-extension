package com.moviro

import com.moviro.lib.earnvids.ExternalEarnVidsExtractor
import com.moviro.lib.earnvids.ExternalFastVedExtractor

import com.moviro.lib.arabichosts.*

import com.moviro.lib.shahid4uplayback.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Shahid4uPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(Shahid4u())
        registerExtractorAPI(ExternalEarnVidsExtractor())
        registerExtractorAPI(ExternalFastVedExtractor())

    }
}
