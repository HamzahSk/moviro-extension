package com.moviro.lib.mp4uploadextractor

import org.junit.Assert.*
import org.junit.Test

class Mp4UploadPageTest {
    @Test fun playerAndDirectSourceKeepSignatures() {
        assertEquals("https://cdn/a.mp4?x=a%2Fb+z", Mp4UploadPage.videoUrl("player.src({type:'video/mp4',src:'https://cdn/a.mp4?x=a%2Fb+z'})", "https://mp4upload.com/embed-1234567890.html"))
        assertEquals("https://s1.mp4upload.com:123/a.mp4", Mp4UploadPage.videoUrl("var u='https://s1.mp4upload.com:123/a.mp4';", "https://mp4upload.com"))
        assertNull(Mp4UploadPage.videoUrl("player.src({})", "https://mp4upload.com"))
    }
}
