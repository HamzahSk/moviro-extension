package com.moviro

import com.moviro.lib.viu.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class ViuPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(Viu())
    }
}
