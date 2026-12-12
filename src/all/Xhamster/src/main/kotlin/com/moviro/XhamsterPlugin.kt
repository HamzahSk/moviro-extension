package com.moviro

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class XhamsterPlugin : Plugin() {
    override fun load(context: Context) {
        val preferences = XhamsterPreferences(context)
        val api = Xhamster(preferences)
        registerMainAPI(api)
        openSettings = { ctx ->
            val appContext = ctx.applicationContext
            val opened = runCatching { preferences.show(ctx, api::session) }
                .onFailure { Log.e("Xhamster", "settings failed to open", it) }
                .getOrDefault(false)
            if (!opened) {
                runCatching {
                    Toast.makeText(
                        appContext,
                        "Pengaturan Xhamster tidak dapat dibuka dari layar ini",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }
}
