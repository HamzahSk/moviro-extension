package com.moviro

import com.moviro.lib.bristege.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import com.moviro.BrstejProvider

@CloudstreamPlugin
class BristegePlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(BrstejProvider())
    }
}
