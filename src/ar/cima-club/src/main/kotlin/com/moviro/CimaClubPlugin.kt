package com.moviro

import com.moviro.lib.cimaclub.*
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import com.moviro.CimaClub

@CloudstreamPlugin
class CimaClubPlugin: Plugin() {
    override fun load(context: Context) {
        registerMainAPI(CimaClub())
    }
}
