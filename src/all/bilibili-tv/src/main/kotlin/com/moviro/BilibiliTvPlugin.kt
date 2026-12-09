package com.moviro

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class BilibiliTvPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(BilibiliTv())
    }
}
