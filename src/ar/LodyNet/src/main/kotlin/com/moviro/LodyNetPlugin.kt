package com.moviro

import com.moviro.lib.lodynet.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import com.moviro.LodyNet

@CloudstreamPlugin
class LodyNetPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(LodyNet())
    }
}
