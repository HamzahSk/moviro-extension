package com.moviro

import com.moviro.lib.arabichosts.*

import com.moviro.lib.egydead.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import com.moviro.EgyDead
@CloudstreamPlugin
class EgydeadPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(EgyDead(context))
    }
}
