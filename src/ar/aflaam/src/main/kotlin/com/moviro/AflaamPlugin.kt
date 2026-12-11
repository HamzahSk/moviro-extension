package com.moviro

import com.moviro.lib.aflaam.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class AflaamPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(Aflaam())
    }
}
