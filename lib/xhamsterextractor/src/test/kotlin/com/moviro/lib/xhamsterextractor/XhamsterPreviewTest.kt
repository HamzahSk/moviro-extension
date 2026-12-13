package com.moviro.lib.xhamsterextractor

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.Assert.*
import org.junit.Test

class XhamsterPreviewTest {
    private fun fixture(name: String) = javaClass.classLoader!!
        .getResource("fixtures/$name")!!.readText()

    @Test
    fun sharedThumbnailPropsKeepPreviewAcrossHomeSearchAndRecommendations() {
        // Sanitized shape from the existing captures, not a live-media fixture.
        val cards = ObjectMapper().readTree(fixture("xhamster_preview_cards.json"))
        val home = XhamsterParser.parseListing(
            "<script>window.initials={\"layoutPage\":{\"videoListProps\":{\"videoThumbProps\":$cards}}};</script>")
        val search = XhamsterParser.parseListing(
            "<script>window.initials={\"searchResult\":{\"videoThumbProps\":$cards}};</script>")
        val detail = ObjectMapper().readTree(
            """{"relatedVideosComponent":{"videoTabInitialData":{"videoListProps":{"videoThumbProps":$cards}}}}""")
        val recommendations = XhamsterParser.parseRelated(detail)
        assertEquals(home.items, search.items)
        assertEquals(home.items, recommendations)
        assertEquals(recommendations, XhamsterParser.parseThumbList(cards)) // API path
        assertEquals(listOf("https://media.example/preview.webm?fixture=a%2Fb%2Bc",
            null, null, "https://xhamster.com/preview/fixture.mp4?fixture=%2F", null),
            home.items.map { it.videoPreview })
        assertEquals("https://images.example/one.webp", home.items.first().thumbnail)
        assertEquals("https://xhamster.com/videos/fixture-one", home.items.first().url)
    }

    @Test
    fun listingAndSearchMergeHtmlPreviewWithoutReplacingJsonMetadata() {
        val listing = XhamsterParser.parseListing(fixture("xhamster_previews.html"),
            "https://xhamster.com/search/fixture")
        assertEquals(7, listing.items.size)
        val first = listing.items.first()
        assertEquals("JSON title", first.title)
        assertEquals("https://images.example/one.webp", first.thumbnail)
        assertEquals("https://xhamster.com/videos/one", first.url)
        assertEquals("https://xhamster.com/preview/one.webm?sig=a%2Fb%2Bc&expires=123", first.videoPreview)
        assertEquals("https://media.example/two.mp4?sig=x%2Fy", listing.items[1].videoPreview)
        assertTrue(listing.items.drop(2).all { it.videoPreview == null })
        assertTrue(XhamsterParser.parseListing(fixture("xhamster_newest.html"))
            .items.all { it.videoPreview == null }) // previewThumbURL is WebP
    }

    @Test
    fun recommendationsUseVideoTrailerAndRejectPreviewSprites() {
        val json = ObjectMapper().readTree(fixture("xhamster_detail_initials.json"))
        val related = XhamsterParser.parseRelated(json)
        assertTrue(related.isNotEmpty())
        assertTrue(related.all { it.videoPreview?.contains(".webm") == true })
        assertTrue(related.all { it.thumbnail?.contains(".webp") == true })
        // The API-related endpoint calls exactly the same parser.
        val props = json.path("relatedVideosComponent").path("videoTabInitialData")
            .path("videoListProps").path("videoThumbProps")
        assertEquals(related, XhamsterParser.parseThumbList(props))
        val absent = ObjectMapper().readTree("""[
          {"id":1,"title":"Image","pageURL":"/videos/one","previewThumbURL":"/sprite.webp"},
          {"id":2,"title":"Bad","pageURL":"/videos/two","trailerURL":"data:video/mp4,bad"},
          {"id":3,"title":"Video","pageURL":"/videos/three","previewThumbURL":"//cdn.example/clip.webm?sig=%2F"}
        ]""")
        val items = XhamsterParser.parseThumbList(absent)
        assertNull(items[0].videoPreview)
        assertNull(items[1].videoPreview)
        assertEquals("https://cdn.example/clip.webm?sig=%2F", items[2].videoPreview)
    }

    @Test
    fun explicitLastPageWinsOverFortyCardsAndHtmlNextIsResolved() {
        val many = fixture("xhamster_search_3.html").replace("</body>",
            (10..49).joinToString("") { """<div data-video-id="$it"><a href="/videos/v$it"><img alt="Video $it"></a></div>""" } + "</body>")
        val last = XhamsterParser.parseListing(many)
        assertEquals(41, last.items.size)
        assertFalse(last.hasNext)
        assertEquals(3, last.page)
        val html = """<a data-page="next" href="?page=2&amp;q=a%2Fb">Next</a>"""
        assertEquals("https://xhamster.com/search/fixture?page=2&q=a%2Fb",
            XhamsterParser.parseListing(html, "https://xhamster.com/search/fixture").nextPageUrl)
        assertFalse(XhamsterParser.parseListing("""<a data-page="next" href="">Next</a>""").hasNext)
    }
}
