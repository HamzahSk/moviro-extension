package com.moviro

import com.moviro.lib.anidap.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class AnidapPlugin : Plugin() {
    override fun load(context: Context) {
        initAnidapCFBypass(context)
        registerMainAPI(AnidapProvider())
    }
}
