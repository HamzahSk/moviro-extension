package com.moviro.lib.xvideosextractor

import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.MovieSearchResponse

/** Optional generic getters consumed by Moviro card mappers; independent of poster/playback. */
class XvideosPreviewSearchResponse(
    private val card: SearchResponse,
    val videoPreview: String,
    val videoPreviewHeaders: Map<String, String> = emptyMap(),
) : SearchResponse by card {
    val year: Int? get() = (card as? MovieSearchResponse)?.year
}
