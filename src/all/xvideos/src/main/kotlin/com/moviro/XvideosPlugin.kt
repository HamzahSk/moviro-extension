package com.moviro

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class XvideosPlugin : Plugin() {
    override fun load(context: Context) {
        val preferences = XvideosPreferences(context)
        val api = Xvideos(preferences)
        registerMainAPI(api)
        openSettings = { ctx ->
            runCatching { preferences.show(ctx, api::session) }
                .onFailure { Log.d("XVideos", "settings failed to open: ${it.message}") }
        }
    }
}
