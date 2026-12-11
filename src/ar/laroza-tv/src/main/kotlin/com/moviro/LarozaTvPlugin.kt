package com.moviro

import com.moviro.lib.arabichosts.*

import com.moviro.lib.larozatv.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class LarozaTvPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(LarozaTvProvider())
    }
}
