package com.moviro

import com.moviro.lib.filehosts.KrakenFiles
import com.moviro.lib.filehosts.Filedon

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class OtakudesuPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(Otakudesu())
        registerExtractorAPI(KrakenFiles())
        registerExtractorAPI(Filedon())
    }
}
