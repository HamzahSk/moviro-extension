package com.moviro

import com.moviro.lib.elif.*

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class ElifPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(ElifNewsProvider())
    }
}
