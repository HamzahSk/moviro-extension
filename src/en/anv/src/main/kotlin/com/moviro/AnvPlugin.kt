package com.moviro

import com.moviro.lib.anv.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class AnvPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(Anv())
    }
}
