package com.moviro

import com.moviro.lib.tuniflix.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class TuniflixPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(Tuniflix())
    }
}
