package com.moviro.lib.earnvids

/** Direct adapter for catalogues whose payload stores one resolved video URL. */
object EarnVidsResolver {
    suspend fun extract(pageUrl: String, mainReferer: String): String? {
        var result: String? = null
        ExternalEarnVidsExtractor().getUrl(pageUrl, mainReferer, {}, { link ->
            if (result == null) result = link.url
        })
        return result
    }
}
