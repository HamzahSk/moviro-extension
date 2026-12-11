package com.moviro.lib.mixdropextractor

import org.junit.Assert.*
import org.junit.Test

class MixDropPageTest {
    @Test fun sourceQuotesAndSignedRelativeUrls() {
        assertEquals("https://cdn/file.mp4?sig=a%2Fb+z", MixDropPage.videoUrl("MDCore.wurl = '//cdn/file.mp4?sig=a%2Fb+z'", "https://mixdrop.ag/e/id"))
        assertEquals("https://mixdrop.ag/v.mp4", MixDropPage.videoUrl("MDCore.wurl=\"/v.mp4\"", "https://mixdrop.ag/e/id"))
        assertNull(MixDropPage.videoUrl("no source", "https://mixdrop.ag/e/id"))
    }
}
