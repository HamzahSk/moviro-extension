package com.moviro.lib.xhamsterextractor

import com.lagradost.cloudstream3.SearchResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class XhamsterPreviewSearchResponseTest {
    @Test
    fun previewGetterSurvivesSearchResponseBoundaryAndDelegatesCardMetadata() {
        val values = mutableMapOf<String, Any?>(
            "Name" to "Example",
            "Url" to "https://example.com/video/123",
            "PosterUrl" to "https://example.com/poster.jpg",
            "PosterHeaders" to mapOf("Referer" to "https://example.com/"),
        )
        val original = Proxy.newProxyInstance(
            SearchResponse::class.java.classLoader, arrayOf(SearchResponse::class.java),
        ) { _, method, args ->
            if (method.name.startsWith("set")) {
                values[method.name.removePrefix("set")] = args?.firstOrNull()
                null
            } else values[method.name.removePrefix("get")]
        } as SearchResponse
        val preview = "https://example.com/trailer.webm?token=fixture%2Bvalue"
        val headers = mapOf("Referer" to "https://example.com/preview/", "User-Agent" to "Fixture")
        val card: SearchResponse = XhamsterPreviewSearchResponse(original, preview, headers)

        assertEquals(preview, card.javaClass.getMethod("getVideoPreview").invoke(card))
        assertEquals(headers, card.javaClass.getMethod("getVideoPreviewHeaders").invoke(card))
        assertEquals(original.name, card.name)
        assertEquals(original.url, card.url)
        assertEquals(original.posterUrl, card.posterUrl)
        assertEquals(original.posterHeaders, card.posterHeaders)
        assertNull(card.quality)
        card.posterUrl = "https://example.com/updated.jpg"
        assertEquals(card.posterUrl, original.posterUrl)
    }
}
