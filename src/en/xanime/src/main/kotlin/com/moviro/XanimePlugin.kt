package com.moviro

import com.moviro.lib.xanime.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class XanimePlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(Xanime())
    }
}
