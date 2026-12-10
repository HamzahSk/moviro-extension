package com.moviro.lib.bloggerextractor

import okhttp3.Headers
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class BloggerExtractorTest {
    @Test fun parsesEscapedGooglevideoUrlsAndDeduplicatesItags() {
        val html = """&quot;https://a.googlevideo.com/videoplayback?itag=22&amp;sig=a%2Bb&quot;
            "https://b.googlevideo.com/videoplayback?itag=22\u0026sig=duplicate"
            "https://a.googlevideo.com/videoplayback?itag=18\u0026sig=low"
        """.trimIndent()
        val headers = Headers.headersOf("User-Agent", "fixture-browser")
        val streams = BloggerExtractor(OkHttpClient()).getEscapedVideos(html, headers)
        assertEquals(2, streams.size)
        assertEquals("https://a.googlevideo.com/videoplayback?itag=22&sig=a%2Bb", streams.first().videoUrl)
        assertEquals("Blogger 720p", streams.first().videoTitle)
        assertEquals("fixture-browser", streams.first().headers!!["User-Agent"])
    }
}
