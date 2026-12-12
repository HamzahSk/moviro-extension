package com.moviro

import com.moviro.lib.animeth.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class AnimeTHPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(AnimeTHProvider())
    }
}
