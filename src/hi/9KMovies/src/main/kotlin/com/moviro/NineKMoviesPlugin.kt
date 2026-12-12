package com.moviro

import com.moviro.lib.ninekmovies.*
import com.moviro.lib.bdhosts.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class NineKMoviesPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(NineKMoviesProvider())
        registerMainAPI(NineKMoviesOrgProvider())
        registerExtractorAPI(UploadFlix())
        registerExtractorAPI(UploadFlixNet())
        registerExtractorAPI(WatchOnlineMom())
        registerExtractorAPI(SeekableHubCloud())
        registerExtractorAPI(HubCloudFoo(true))
        registerExtractorAPI(SeekableGDFlix())
        registerExtractorAPI(GDFlixNew10(true))
        registerExtractorAPI(GDFlixVip(true))
        registerExtractorAPI(GDFlixCfd2(true))
        registerExtractorAPI(GDFlixCfd3(true))
        registerExtractorAPI(GDFlixCfd4(true))
        registerExtractorAPI(StreamTapeSite())
        registerExtractorAPI(StreamTapeTo())
        registerExtractorAPI(StreamTapeToTld())
        registerExtractorAPI(DoodLi())
    }
}
