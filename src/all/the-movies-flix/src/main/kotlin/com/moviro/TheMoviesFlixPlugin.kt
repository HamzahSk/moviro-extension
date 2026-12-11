package com.moviro

import android.content.Context

import com.moviro.lib.themoviesflix.*

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class TheMoviesFlixPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(TheMoviesFlix())
        registerMainAPI(TheMoviesFlixHindi())
        registerExtractorAPI(com.moviro.lib.bdhosts.GDFlix())
        registerExtractorAPI(com.moviro.lib.bdhosts.GDFlixCfd4())
        registerExtractorAPI(com.moviro.lib.bdhosts.GDFlix1())
        registerExtractorAPI(com.moviro.lib.bdhosts.GDFlix2())
        registerExtractorAPI(com.moviro.lib.bdhosts.HubCloud())
        registerExtractorAPI(FastDlExtractor())
        registerExtractorAPI(VCloudExtractor())
        registerExtractorAPI(VegaDriveExtractor())
        registerExtractorAPI(FilePressExtractor())
    }
}
