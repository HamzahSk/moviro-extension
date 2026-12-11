package com.moviro

import com.moviro.lib.egywatch.*

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class EgyWatchPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(EgyWatchProvider())
    }
}
