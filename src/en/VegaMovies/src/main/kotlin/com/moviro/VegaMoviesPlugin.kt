package com.moviro

import android.content.Context

import com.moviro.lib.vegamovies.*

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class VegaMoviesPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(VegaMovies())
    }
}
