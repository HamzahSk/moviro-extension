package com.moviro

import com.moviro.lib.animephoenix.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class AnimePhoenixPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(AnimePhoenixProvider())
    }
}
