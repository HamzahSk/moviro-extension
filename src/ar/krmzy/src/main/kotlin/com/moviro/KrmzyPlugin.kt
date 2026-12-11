package com.moviro

import com.moviro.lib.krmzy.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class KrmzyPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(krmzyProvider())

    }
}
