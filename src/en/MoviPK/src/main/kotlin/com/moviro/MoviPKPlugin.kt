package com.moviro

import com.moviro.lib.movipk.*
import com.moviro.lib.bdhosts.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class MoviPKPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(MoviPKProvider())
        registerExtractorAPI(BBUpload())
        registerExtractorAPI(BBUploadDownload())
    }
}
