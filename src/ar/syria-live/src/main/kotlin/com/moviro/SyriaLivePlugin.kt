package com.moviro

import com.moviro.lib.syrialive.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import com.moviro.SyriaLiveProvider

@CloudstreamPlugin
class SyriaLivePlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(SyriaLiveProvider())
    }
}
