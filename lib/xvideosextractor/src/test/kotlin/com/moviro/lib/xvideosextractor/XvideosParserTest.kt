package com.moviro.lib.xvideosextractor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XvideosParserTest {
    private val listingHtml = """
        <div id="video_abc12345" data-id="92758333" data-eid="abc12345" class="frame-block thumb-block">
          <a href="/video.abc12345/some_slug" title="First &amp; Best">
            <img data-src="https://thumb-cdn77.xvideos-cdn.com/a/xv_1_t.jpg">
          </a>
          <span class="duration">11 min</span>
          <p class="metadata">1.2M Views</p>
          <a class="name" href="/pro_channel">Studio One</a>
        </div>
        <div id="video_thumb_def67890" data-id="123456" data-eid="def67890" class="thumb-block">
          <a href="/video.def67890/legacy"><span class="title">Legacy &lt;title&gt;</span></a>
          <span class="duration">1 h 5 min</span>
        </div>
        <div id="video_ad_99999999" class="thumb-block">
          <a href="/video.ad999999/ad"><span class="title">Advertisement</span></a>
        </div>
        <div id="video_abc12345" data-id="92758333" data-eid="abc12345" class="thumb-block">
          <a href="/video.abc12345/some_slug" title="Duplicate"><span class="title">Duplicate</span></a>
        </div>
        <div id="video_ext11111" data-eid="ext11111" class="thumb-block">
          <a href="https://other.example/video.ext11111/x" title="Off site">
            <span class="title">Off site</span>
          </a>
        </div>
        <div class="pagination ">
          <ul>
            <li><a class="active" href="">1</a></li>
            <li><a href="/new/1">2</a></li>
            <li><a href="/new/1" class="no-page next-page">Next</a></li>
          </ul>
        </div>
    """.trimIndent()

    @Test
    fun parsesModernAndLegacyCardsWithoutAdsOrDuplicates() {
        val listing = XvideosParser.parseListing(listingHtml)
        assertEquals(2, listing.items.size)
        assertEquals(listOf("abc12345", "def67890"), listing.items.map { it.eid })

        val first = listing.items[0]
        assertEquals("First & Best", first.title)
        assertEquals("https://www.xvideos.com/video.abc12345/some_slug", first.url)
        assertEquals("https://thumb-cdn77.xvideos-cdn.com/a/xv_1_t.jpg", first.thumbnail)
        assertEquals("11 min", first.duration)
        assertEquals(660, first.durationSeconds)
        assertEquals(1_200_000L, first.views)
        assertEquals("Studio One", first.uploader)
        assertEquals(92758333L, first.numericId)

        val legacy = listing.items[1]
        assertEquals("Legacy <title>", legacy.title)
        assertEquals(3900, legacy.durationSeconds)
    }

    @Test
    fun followsNextPageAndStopsWhenThereIsNoNextLink() {
        val first = XvideosParser.parsePagination(listingHtml)
        assertEquals(1, first.page)
        assertTrue(first.hasNext)
        assertEquals("https://www.xvideos.com/new/1", first.nextPageUrl)

        val last = XvideosParser.parsePagination(
            """
            <div class="pagination"><ul>
              <li><a href="/new/147">148</a></li>
              <li><a class="active" href="/new/148">149</a></li>
              <li><a href="/new/148" class="last-page">149</a></li>
            </ul></div>
            """.trimIndent(),
        )
        assertEquals(149, last.page)
        assertEquals(149, last.totalPages)
        assertFalse(last.hasNext)
    }

    @Test
    fun searchPaginationUsesTheZeroBasedPParameter() {
        val html = """
            <div class="pagination"><ul>
              <li><a class="active" href="">1</a></li>
              <li><a href="/?k=test&amp;p=1">2</a></li>
              <li><a href="/?k=test&amp;p=1" class="no-page next-page">Next</a></li>
            </ul></div>
        """.trimIndent()
        val pagination = XvideosParser.parsePagination(html)
        assertEquals("https://www.xvideos.com/?k=test&p=1", pagination.nextPageUrl)
        assertEquals(
            "https://www.xvideos.com/?k=big%20ass&p=2",
            XvideosUrls.listingUrl(XvideosListingKind.SEARCH, page = 3, query = "big ass"),
        )
    }

    @Test
    fun parsesVideoMetadataTagsAndPlayerUrls() {
        val html = """
            <html><head>
              <title>Title Here - XVIDEOS.COM</title>
              <meta name="description" content="Desc &amp; more">
              <link rel="canonical" href="https://www.xvideos.com/video.abc12345/slug">
              <meta property="og:duration" content="674">
            </head><body>
              <h2 class="page-title">Title Here <span class="duration">11 min</span><span class="video-hd-mark">HD</span></h2>
              <a class="is-keyword btn btn-default" href="/tags/anal">anal</a>
              <a class="is-keyword btn btn-default" href="/tags/blonde">blonde</a>
              <script>
                setVideoTitle('Title Here');
                setUploaderName('Studio &amp; Co');
                setEncodedIdVideo('abc12345');
                setVideoUrlHigh('https://mp4-cdn77.xvideos-cdn.com/a/6/mp4_sd.mp4?secure=PLGH,1796985181');
                setVideoUrlLow('https://mp4-cdn77.xvideos-cdn.com/a/6/mp4_240p.mp4?secure=LOW,1796985181');
                setVideoHLS('https://hls-cdn77.xvideos-cdn.com/j9==,1796985181/a/6/hls.m3u8');
                HTML5Player('html5video', '92758333', {});
              </script>
              <script>
                var video_related=[{"id":1,"eid":"zzz12345","u":"\/video.zzz12345\/other","t":"Short","tf":"Full \/ title","i":"https:\/\/thumb-cdn77.xvideos-cdn.com\/a.jpg","d":"12 min","n":"11.7k","pn":"Chan"}];
              </script>
            </body></html>
        """.trimIndent()

        val detail = XvideosParser.parseVideo(html, "https://www.xvideos.com/video.abc12345/slug")
        assertEquals("Title Here", detail.title)
        assertEquals("Desc & more", detail.description)
        assertEquals(674, detail.durationSeconds)
        assertEquals("Studio & Co", detail.uploader)
        assertEquals(listOf("anal", "blonde"), detail.tags)
        assertEquals("abc12345", detail.eid)
        assertEquals(92758333L, detail.numericId)
        assertEquals(
            "https://mp4-cdn77.xvideos-cdn.com/a/6/mp4_sd.mp4?secure=PLGH,1796985181",
            detail.streams.mp4High,
        )
        assertEquals(
            "https://hls-cdn77.xvideos-cdn.com/j9==,1796985181/a/6/hls.m3u8",
            detail.streams.hlsUrl,
        )
        assertEquals(1, detail.related.size)
        assertEquals("Full / title", detail.related[0].title)
        assertEquals(11_700L, detail.related[0].views)
        assertEquals("https://www.xvideos.com/video.zzz12345/other", detail.related[0].url)
        assertEquals(720, detail.related[0].durationSeconds)
    }

    @Test
    fun parsesHlsMasterWithRelativeSignedVariants() {
        val playlist = """
            #EXTM3U
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=815104,RESOLUTION=854x480,NAME="480p"
            hls-480p-46850.m3u8
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=3375104,RESOLUTION=1920x1080,NAME="1080p"
            hls-1080p-feece.m3u8?token=a%2Fb
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=475136,RESOLUTION=640x360
            hls-360p-2a5d8.m3u8
        """.trimIndent()
        val variants = XvideosParser.parseHls(
            playlist,
            "https://hls-cdn77.xvideos-cdn.com/j9==,1796985181/a/6/hls.m3u8",
        )
        assertEquals(3, variants.size)
        assertEquals("1080p", variants[0].quality)
        assertEquals(1080, variants[0].height)
        assertEquals(
            "https://hls-cdn77.xvideos-cdn.com/j9==,1796985181/a/6/hls-1080p-feece.m3u8?token=a%2Fb",
            variants[0].url,
        )
        assertEquals("480p", variants[1].quality)
        assertEquals("360p", variants[2].quality)
    }

    @Test
    fun normalizesVideoTargetsAndRejectsForeignHosts() {
        assertEquals(
            "https://www.xvideos.com/video.abc12345",
            XvideosParser.normalizeVideoUrl("abc12345"),
        )
        assertEquals(
            "https://www.xvideos.com/video.92758333",
            XvideosParser.normalizeVideoUrl("92758333"),
        )
        assertEquals(
            "https://www.xvideos.com/video.abc12345/slug",
            XvideosParser.normalizeVideoUrl("https://www.xvideos.com/video.abc12345/slug?utm=1".substringBefore('?')),
        )
        assertEquals(
            "https://www.xvideos.com/video.abc12345/slug",
            XvideosParser.normalizeVideoUrl("/video.abc12345/slug"),
        )
        assertNull(
            runCatching { XvideosParser.normalizeVideoUrl("https://not-xvideos.example/video.abc12345") }.getOrNull(),
        )
    }

    @Test
    fun modePagePathsFollowTheSiteIndexes() {
        assertEquals("https://www.xvideos.com/", XvideosUrls.listingUrl(XvideosListingKind.HOME, XvideosMode.STRAIGHT, 1))
        assertEquals("https://www.xvideos.com/new/4", XvideosUrls.listingUrl(XvideosListingKind.HOME, XvideosMode.STRAIGHT, 5))
        assertEquals("https://www.xvideos.com/gay", XvideosUrls.listingUrl(XvideosListingKind.HOME, XvideosMode.GAY, 1))
        assertEquals("https://www.xvideos.com/gay/1", XvideosUrls.listingUrl(XvideosListingKind.HOME, XvideosMode.GAY, 2))
        assertEquals("https://www.xvideos.com/tags/lesbian", XvideosUrls.listingUrl(XvideosListingKind.HOME, XvideosMode.LESBIAN, 1))
        assertEquals("https://www.xvideos.com/tags/lesbian/2", XvideosUrls.listingUrl(XvideosListingKind.HOME, XvideosMode.LESBIAN, 3))
        assertEquals("https://www.xvideos.com/trans/2", XvideosUrls.listingUrl(XvideosListingKind.HOME, XvideosMode.TRANS, 3))
        assertEquals("https://www.xvideos.com/best/2026-12/1", XvideosUrls.listingUrl(XvideosListingKind.BEST, period = "2026-12", page = 2))
        assertEquals("https://www.xvideos.com/tags/big-ass", XvideosUrls.listingUrl(XvideosListingKind.TAG, tag = "/tags/Big Ass"))
        assertEquals(
            "https://www.xvideos.com/switch-sexual-orientation/trans/gay",
            XvideosUrls.switchUrl(XvideosMode.TRANS, XvideosMode.GAY),
        )
    }
}
