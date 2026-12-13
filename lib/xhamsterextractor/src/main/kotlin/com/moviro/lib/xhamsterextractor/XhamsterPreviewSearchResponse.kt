package com.moviro.lib.xhamsterextractor

import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.MovieSearchResponse

/**
 * Carries optional preview metadata across the plugin boundary without changing
 * the shared API. Consumers can read the public getVideoPreview() getter.
 * Apps must preserve this property when mapping or caching catalogue cards.
 */
class XhamsterPreviewSearchResponse(
    private val card: SearchResponse,
    val videoPreview: String,
    val videoPreviewHeaders: Map<String, String> = emptyMap(),
) : SearchResponse by card {
    // Year belongs to concrete response classes, not the shared interface.
    val year: Int? get() = (card as? MovieSearchResponse)?.year
}
