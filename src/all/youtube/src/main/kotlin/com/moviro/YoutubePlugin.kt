package com.moviro

import com.moviro.lib.youtube.*

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatActivity
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class YoutubePlugin: Plugin() {
    override fun load(context: Context) {
        val sharedPref = context.getSharedPreferences("YouTube", Context.MODE_PRIVATE)
        registerMainAPI(com.moviro.YoutubeProvider(sharedPref))
        openSettings = { ctx ->
            val activity = ctx as? AppCompatActivity

            if (activity != null) {
                YoutubeSettingsBottomSheet.show(activity.supportFragmentManager, sharedPref)
            }
        }
    }
}
