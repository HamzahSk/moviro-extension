package com.moviro

import android.content.Context

import com.moviro.lib.themoviesflix.*

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class TheMoviesFlixPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(TheMoviesFlix())
        registerExtractorAPI(FastDlExtractor())
        registerExtractorAPI(VCloudExtractor())
        registerExtractorAPI(VegaDriveExtractor())
        registerExtractorAPI(FilePressExtractor())
    }
}
