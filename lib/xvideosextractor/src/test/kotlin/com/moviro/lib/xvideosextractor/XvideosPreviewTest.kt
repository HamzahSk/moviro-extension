package com.moviro.lib.xvideosextractor

import org.junit.Assert.*
import org.junit.Test

class XvideosPreviewTest {
    private fun fixture(name: String) = javaClass.getResource("/xvideos/$name")!!.readText()

    @Test fun listingAndSearchKeepPreviewSeparateFromPosterAndDetail() {
        for (base in listOf("https://www.xvideos.com/", "https://www.xvideos.com/?k=fixture&p=1")) {
            val items = XvideosParser.parseListing(fixture("preview-listing.html"), base).items
            assertEquals(6, items.size)
            assertEquals("https://media.example/preview.mp4?token=fixture%2Bvalue&x=1", items[0].videoPreview)
            assertEquals("https://www.xvideos.com/poster.jpg", items[0].thumbnail)
            assertEquals("https://www.xvideos.com/video.aaaa1111/example", items[0].url)
            assertEquals("https://www.xvideos.com/preview.webm?q=fixture%2Fvalue", items[1].videoPreview)
            assertNull(items[2].videoPreview)
            assertNull(items[3].videoPreview)
            assertEquals("https://www.xvideos.com/fallback.mp4", items[4].videoPreview)
            assertNull(items[5].videoPreview)
        }
    }

    @Test fun recommendationsUseIpuOnlyAndPreserveSignedQueryEncoding() {
        val items = XvideosParser.parseRelated(fixture("preview-related.html"))
        assertEquals("https://media.example/preview.mp4?token=fixture%2Bvalue", items[0].videoPreview)
        assertEquals("https://www.xvideos.com/poster.jpg", items[0].thumbnail)
        assertNull(items[1].videoPreview)
        assertNull(items[2].videoPreview)
        assertEquals("https://www.xvideos.com/preview.webm", items[3].videoPreview)
    }

    @Test fun unverifiedSchemesAndFormatsRemainAbsent() {
        for (url in listOf("javascript:preview.mp4", "data:video/mp4;base64,abc", "ftp://media.example/preview.mp4", "/sprite.jpg", "/animated.gif", "/stream?file=preview.mp4", "")) {
            assertNull(url, XvideosParser.videoPreview(url))
        }
    }

    @Test fun previewsRejectCredentialsAndPaginationRejectsOffSiteNextLinks() {
        assertNull(XvideosParser.videoPreview("https://user:secret@media.example/clip.mp4"))
        val external = XvideosParser.parsePagination(
            """<div class="pagination"><a class="active" href="/">1</a><a class="next-page" href="https://outside.example/?k=x&amp;p=1">Next</a></div>""",
        )
        assertFalse(external.hasNext)
        assertNull(external.nextPageUrl)
    }

    @Test fun explicitDataPagePaginationNeedsAnActivePageAndAnAdjacentSuccessor() {
        val html = """<div class="pagination"><a class="current" data-page="1" href="/?k=fixture&p=1">Current</a><a data-page="2" href="/?k=fixture&amp;p=2">More</a></div>"""
        val next = XvideosParser.parsePagination(html)
        assertEquals(2, next.page)
        assertEquals("https://www.xvideos.com/?k=fixture&p=2", next.nextPageUrl)
        assertFalse(XvideosParser.parsePagination(html.replace("data-page=\"2\"", "data-page=\"3\"")).hasNext)
        assertFalse(XvideosParser.parsePagination(html.replace("current", "disabled")).hasNext)
        assertFalse(XvideosParser.parsePagination("<div class=\"pagination\"><a class=\"next-page\" href=\"#\">Next</a></div>").hasNext)
    }
}
