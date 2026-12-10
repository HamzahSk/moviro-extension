package com.moviro

import android.content.Context

import com.moviro.lib.reanime.*

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class ReAnimePlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(ReAnimeProvider())
    }
}
