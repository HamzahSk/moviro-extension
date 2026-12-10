package com.moviro

import com.moviro.lib.kwikextractor.KwikExtractor
import com.moviro.lib.animehosts.*
import com.moviro.lib.raghavanime.*

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class RaghavAnimePlugin : Plugin() {
    override fun load(context: Context) {

        Miruro.context = context
        MiruroPlayback.context = context

        initAnidapCFBypass(context)

        initSenshiCFBypass(context)
        RaghavSenshiVhost.init(context)

        RaghavAniChanWeb.init(context)

        registerMainAPI(RaghavAnime())
        registerMainAPI(RaghavAnimeKitsu())

        registerExtractorAPI(MiruroMegaPlay())
        registerExtractorAPI(MiruroVidWish())
        registerExtractorAPI(VidTubeExtractor())

        registerExtractorAPI(AniWavesEchoVideo())
        registerExtractorAPI(AniWavesFilemoon())
        registerExtractorAPI(AniWavesMyVidPlay())

        registerExtractorAPI(KwikExtractor())

        this.openSettings = { ctx ->
            try {
                RaghavAnimeSettings.show(ctx)
            } catch (_: Exception) {}
        }
    }
}
