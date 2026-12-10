package com.moviro

import com.moviro.lib.nekopoi.Playmogo
import com.moviro.lib.nekopoi.Streampoi
import com.moviro.lib.nekopoi.Vidara

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class NekopoiPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(Nekopoi())
        registerExtractorAPI(Playmogo())
        registerExtractorAPI(Streampoi())
        registerExtractorAPI(Vidara())
    }
}
