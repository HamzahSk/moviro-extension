package com.moviro

import com.moviro.lib.twodhive.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class TwoDHivePlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(TwoDHiveProvider())
    }
}
