package com.moviro

import com.moviro.lib.topcinema.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class TopcimaPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(TopcimaProvider(TopCinemaProvider(), Topcima()))
    }
}
