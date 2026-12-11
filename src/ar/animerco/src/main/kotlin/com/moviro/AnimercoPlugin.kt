package com.moviro

import com.moviro.lib.arabichosts.MailruExtractor
import com.moviro.lib.arabichosts.ArabicVideaExtractor as VideaExtractor

import com.moviro.lib.animerco.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class AnimercoPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(animerco())
        registerExtractorAPI(VideaExtractor())
        registerExtractorAPI(MailruExtractor())
    }
}
