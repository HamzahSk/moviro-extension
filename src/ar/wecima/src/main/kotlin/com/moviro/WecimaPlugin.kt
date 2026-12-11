package com.moviro

import com.moviro.lib.arabichosts.*

import com.moviro.lib.wecima.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import com.moviro.WecimaProvider

@CloudstreamPlugin
class WecimaPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(WecimaProvider())
    }
}
