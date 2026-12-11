package com.moviro

import com.moviro.lib.arabichosts.*

import com.moviro.lib.mycima.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class MyCimaPlugin: Plugin() {
    override fun load(context: Context) {

        registerMainAPI(MyCimaProvider())
    }
}
