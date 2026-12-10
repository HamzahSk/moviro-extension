package com.moviro.lib.pixeldrainextractor

import com.moviro.lib.core.StreamResult

class PixelDrainExtractor : com.moviro.lib.core.StreamExtractor() {
    override val name = "PixelDrain"
    override val mainUrl = "https://pixeldrain.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        resolveStreams(url)

    companion object {
        private val mIdRegex by lazy { Regex("""/u/(.*)""") }
    }

    fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val mId = mIdRegex.find(url)?.groupValues?.getOrNull(1)
        return if (mId.isNullOrEmpty()) {
            listOf(StreamResult(videoUrl = url, videoTitle = "${prefix}PixelDrain"))
        } else {
            listOf(StreamResult(videoUrl = "https://pixeldrain.com/api/file/$mId?download", videoTitle = "${prefix}PixelDrain"))
        }
    }
}
