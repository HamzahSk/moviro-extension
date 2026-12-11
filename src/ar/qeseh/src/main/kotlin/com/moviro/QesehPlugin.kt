package com.moviro

import com.moviro.lib.qeseh.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class QesehPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(GessehProvider())

    }
}
