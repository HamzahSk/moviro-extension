package com.moviro

import com.moviro.lib.anilight.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class AniLightPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(AniLightProvider())
    }
}
