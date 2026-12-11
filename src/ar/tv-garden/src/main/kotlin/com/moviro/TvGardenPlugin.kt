package com.moviro

import com.moviro.lib.tvgarden.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class TvGardenPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(FamelackProvider())
    }
}
