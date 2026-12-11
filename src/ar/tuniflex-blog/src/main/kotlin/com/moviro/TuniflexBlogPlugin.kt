package com.moviro

import com.moviro.lib.tuniflexblog.*

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class TuniflexBlogPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(tunProvider())
    }
}
