package com.moviro

import com.moviro.lib.alooytv.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class AlooyTvPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(AlooyTvProvider())
    }
}
