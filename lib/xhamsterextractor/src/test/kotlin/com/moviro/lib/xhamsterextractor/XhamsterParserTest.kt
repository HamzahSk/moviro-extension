package com.moviro.lib.xhamsterextractor

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offline parser tests against sanitized xhamster.com fixtures. Every parser
 * here is the one the provider calls at runtime (listing HTML + `window.initials`,
 * not a JavaScript replica).
 */
class XhamsterParserTest {
    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    private val listingHtml = fixture("xhamster_listing.html")
    private val newestHtml = fixture("xhamster_newest.html")
    private val detailInitials by lazy {
        ObjectMapper().readTree(fixture("xhamster_detail_initials.json"))!!
    }

    @Test
    fun listingParsesCardsPaginationAndIgnoresOffSiteDuplicates() {
        val listing = XhamsterParser.parseListing(listingHtml, "https://xhamster.com")

        assertEquals(2, listing.items.size)
        val first = listing.items[0]
        assertEquals("100001", first.eid)
        assertEquals("https://xhamster.com/videos/abcDE1", first.url)
        assertEquals("Fixture & sample video one", first.title)
        assertEquals(1103, first.durationSeconds)
        assertEquals(4_400_000L, first.views)
        // Masked uploader names (all asterisks) must not be shown.
        assertNull(first.uploader)
        assertEquals("https://ic-vt-nss.xhcdn.com/a/PLACEHOLDER/001/001/001/sfw/hq.1.webp", first.thumbnail)

        val second = listing.items[1]
        assertEquals("Fixture sample video two with <tags>", second.title)
        assertEquals(3723, second.durationSeconds)
        assertEquals(971_500L, second.views)

        assertEquals(1, listing.page)
        assertTrue("pagination.next declares a successor page", listing.hasNext)
        assertEquals("https://xhamster.com/search/fixture?page=2", listing.nextPageUrl)
    }

    @Test
    fun initialsDriveLazyLoadedListingsAndTheirPagination() {
        // Above-the-fold cards are skeleton placeholders in the HTML; the real
        // metadata lives in window.initials.layoutPage.videoListProps.
        val listing = XhamsterParser.parseListing(newestHtml, "https://xhamster.com")
        assertEquals(4, listing.items.size)
        assertEquals("https://xhamster.com/videos/xhr0uNW", listing.items[0].url)
        assertEquals("Fitness club shower. Closed session", listing.items[0].title)
        assertEquals(467, listing.items[0].durationSeconds)
        assertTrue(listing.items[0].thumbnail!!.startsWith("https://ic-vt-nss.xhcdn.com/"))
        assertEquals(1, listing.page)
        assertTrue(listing.hasNext)
        assertEquals("https://xhamster.com/newest/2", listing.nextPageUrl)
    }

    @Test
    fun detailPagePreloadIsUsedAsTheFirstHlsSource() {
        val page = """
            <html><head>
            <link rel="preload" href="https://video-nss.xhcdn.com/signed,1797105600/media=hls4/multi=1280x720:720p/025/774/202/sfw/_TPL_.h264.mp4.m3u8" as="fetch" crossorigin="true"/>
            <link rel="preload" href="https://ic-vt-nss.xhcdn.com/a/thumb.webp" as="image"/>
            </head><body></body></html>
        """.trimIndent()
        val preload = XhamsterParser.preloadHlsUrl(page)
        assertEquals(
            "https://video-nss.xhcdn.com/signed,1797105600/media=hls4/multi=1280x720:720p/025/774/202/sfw/_TPL_.h264.mp4.m3u8",
            preload,
        )
        // A page without such a preload must not invent one.
        assertNull(XhamsterParser.preloadHlsUrl("<html><head></head></html>"))

        val key = XhamsterSession.keyFromPage(detailInitials.path("xplayerRev").asText())
        val streams = XhamsterParser.collectStreams(detailInitials, key, XhamsterMode.STRAIGHT, preload)
        // Highest resolution first, then the auto-quality entries with the preload leading.
        val automatic = streams.filter { it.resolvedHeight == null }
        assertEquals("page:preload", automatic.first().source)
        assertEquals(XhamsterStreamType.HLS, automatic.first().type)
        assertEquals(preload, automatic.first().url)
        // Dedupe: the ciphered HLS entry with the same URL must not be repeated.
        assertEquals(streams.map { it.url }.distinct().size, streams.size)
    }

    @Test
    fun listingWithoutPaginationDoesNotInventASuccessor() {
        // Real card chunks carry exactly one data-video-id, so the full-page heuristic
        // is exercised with one card per block.
        val repeated = (1..40).joinToString("") { index ->
            """<div class="thumb"><div data-video-id="${200000 + index}">""" +
                """<a href="https://xhamster.com/videos/v$index">""" +
                """<img alt="Video $index" src="https://ic-vt-nss.xhcdn.com/t/$index.webp"/></a>""" +
                """<a href="https://xhamster.com/videos/v$index">more</a></div></div>"""
        }
        val listing = XhamsterParser.parseListing(repeated, "https://xhamster.com")
        assertEquals(40, listing.items.size)
        assertFalse(listing.hasNext)
        assertNull(listing.nextPageUrl)

        val short = XhamsterParser.parseListing(
            """<div data-video-id="1"><a href="https://xhamster.com/videos/x">""" +
                """<img alt="Only one" src="https://ic-vt-nss.xhcdn.com/one.webp"/></a></div>""",
            "https://xhamster.com",
        )
        assertEquals(1, short.items.size)
        assertFalse(short.hasNext)
    }

    @Test
    fun initialsParserHandlesBracesAndEscapedQuotesInsideStrings() {
        val html = """
            <script>window.initials = {"videoModel":{"title":"A } { brace \"quoted\" \\ slash","id":7},
            "nested":{"arr":[1,{"x":"y"}],"z":"}"} };</script>
        """.trimIndent()
        val initials = XhamsterParser.parseInitials(html)
        assertNotNull(initials)
        assertEquals(7, initials!!.path("videoModel").path("id").asInt())
        assertEquals("A } { brace \"quoted\" \\ slash", initials.path("videoModel").path("title").asText())
        assertEquals("}", initials.path("nested").path("z").asText())
        assertEquals("y", initials.path("nested").path("arr").get(1).path("x").asText())

        assertNull(XhamsterParser.parseInitials("<html>no initials here</html>"))
        // Truncated payloads must not throw or return a partial object.
        assertNull(XhamsterParser.parseInitials("window.initials={\"a\":{\"b\":1}"))
    }

    @Test
    fun videoDetailReadsMetadataTagsAndRecommendations() {
        val detail = XhamsterParser.parseVideo(
            detailInitials,
            "https://xhamster.com/videos/xhNZ6AL",
            XhamsterMode.STRAIGHT,
        )
        assertNotNull(detail)
        detail!!
        assertEquals("xhNZ6AL", detail.idHash)
        assertEquals("25774202", detail.numericId)
        assertEquals(1103, detail.durationSeconds)
        assertEquals(7_317_429L, detail.views)
        assertEquals("straight", detail.orientation)
        assertTrue(detail.title.contains("Stepson shares bed"))
        assertTrue(detail.description!!.contains("Big ass and natural tits"))
        assertTrue(detail.thumbnail!!.startsWith("https://ic-vt-nss.xhcdn.com/"))
        assertTrue(detail.pornstars.contains("thepaug"))
        assertTrue(detail.tags.contains("Stepmom"))
        assertTrue(detail.categories.contains("Colombian"))
        assertEquals("thepaug", detail.uploader)
        assertEquals("https://xhamster.com/users/thepaug", detail.uploaderUrl)
        assertEquals("https://xhamster.com/movies/xhNZ6AL/download/720p", detail.downloadUrl)

        assertEquals(3, detail.related.size)
        assertEquals("https://xhamster.com/videos/xhHz1tl", detail.related[0].url)
        assertEquals(963, detail.related[0].durationSeconds)
        assertTrue(detail.related.all { it.thumbnail != null })
    }

    @Test
    fun videoDetailWithoutModelIsRejected() {
        val empty = ObjectMapper().readTree("""{"relatedVideosComponent":{}}""")!!
        assertNull(XhamsterParser.parseVideo(empty, "https://xhamster.com/videos/x", XhamsterMode.STRAIGHT))
    }

    @Test
    fun streamsComeFromDecodedXplayerSources() {
        val key = XhamsterSession.keyFromPage(detailInitials.path("xplayerRev").asText())
        assertNotNull("embedded player key must parse", key)
        val streams = XhamsterParser.collectStreams(detailInitials, key, XhamsterMode.STRAIGHT)

        assertTrue("expected at least the HLS sources, got $streams", streams.size >= 2)
        assertTrue(streams.all { it.url.startsWith("https://") })
        assertTrue(streams.all { it.url.contains("xhcdn.com") })
        assertTrue("trailer/preview must not be emitted", streams.none { it.url.contains(".webm") })
        assertTrue(streams.none { it.quality == "trailer" })
        assertTrue(streams.none { it.source.startsWith("download") })

        val auto = streams.first { it.resolvedHeight == null }
        assertEquals(XhamsterStreamType.HLS, auto.type)
        // The signed path (including comma separated expiry) must survive untouched.
        assertTrue(auto.url.contains("/media=hls4/multi="))
        assertTrue(auto.url.contains("_TPL_.h264.mp4.m3u8"))

        val top = streams.first { it.resolvedHeight == 720 }
        assertEquals("720p", top.quality)
        assertTrue(top.url.endsWith("720p.h264.mp4.m3u8"))
    }

    @Test
    fun plainUrlsAreNotTreatedAsCiphertext() {
        val key = XhamsterSession.keyFromPage(detailInitials.path("xplayerRev").asText())!!
        assertNull(XhamsterCipher.decode("https://video-nss.xhcdn.com/plain/file.mp4", key))
        // A base64url blob that fails the checksum must not become a URL either.
        assertNull(XhamsterCipher.decode("TdeWniyxGy4HBL0qxltZmQLVgx4Ysd5EAllE2OkNpDwe5l_l1ja37hYJJD2txLieUcs", key))
    }

    @Test
    fun m3u8MasterResolvesVariantsAgainstFinalPlaylistUrl() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:PROGRAM-ID=1,AVERAGE-BANDWIDTH=373449,BANDWIDTH=560174,RESOLUTION=1280x720,CODECS="mp4a.40.2,avc1.4d4015"
            720p.h264.mp4.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=1920x1080,CODECS="avc1.640028"
            https://video-nss.xhcdn.com/a/1080p.h264.mp4.m3u8?token=placeholder
        """.trimIndent()
        val variants = XhamsterParser.parseM3u8Master(
            master,
            "https://video-nss-h.xhcdn.com/token/025/774/202/sfw/_TPL_.h264.mp4.m3u8",
        )
        assertEquals(2, variants.size)
        assertEquals(1080, variants[0].height)
        assertEquals("1080p", variants[0].quality)
        assertEquals(720, variants[1].height)
        assertEquals(
            "https://video-nss-h.xhcdn.com/token/025/774/202/sfw/720p.h264.mp4.m3u8",
            variants[1].url,
        )
        assertTrue(variants[1].codecs!!.contains("avc1"))
    }

    @Test
    fun mediaPlaylistSegmentsKeepQueryAndResolveRelativePaths() {
        val playlist =
            "https://video-nss.xhcdn.com/signed/path/720p.h264.mp4.m3u8?token=placeholder"
        val body = """
            #EXTM3U
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.000,
            720p.h264.mp4/seg-1-v1.ts?token=placeholder
            #EXTINF:4.000,
            https://video-nss.xhcdn.com/absolute/seg-2.ts
        """.trimIndent()
        val urls = XhamsterParser.parseM3u8MediaUrls(body, playlist)
        assertEquals(2, urls.size)
        assertEquals(
            "https://video-nss.xhcdn.com/signed/path/720p.h264.mp4/seg-1-v1.ts?token=placeholder",
            urls[0],
        )
        assertEquals("https://video-nss.xhcdn.com/absolute/seg-2.ts", urls[1])
    }

    @Test
    fun durationAndCountParsing() {
        assertEquals(1103, XhamsterParser.parseDuration("18:23"))
        assertEquals(3723, XhamsterParser.parseDuration("1:02:03"))
        assertEquals(42, XhamsterParser.parseDuration("42"))
        assertNull(XhamsterParser.parseDuration("no duration"))
        assertEquals(4_400_000L, XhamsterParser.parseCount("4.4M views"))
        assertEquals(971_500L, XhamsterParser.parseCount("971.5K"))
        assertEquals(1234L, XhamsterParser.parseCount("1,234"))
        assertNull(XhamsterParser.parseCount(""))
    }

    @Test
    fun urlsFollowModeAndEncodeQueries() {
        assertEquals(
            "https://xhamster.com/gay/search/two%20words%20%26%20more",
            XhamsterUrls.searchUrl(XhamsterMode.GAY, "two words & more"),
        )
        assertEquals(
            "https://xhamster.com/shemale/search/query?page=3",
            XhamsterUrls.searchUrl(XhamsterMode.SHEMALE, "query", 3),
        )
        assertEquals("https://xhamster.com/newest", XhamsterUrls.listingUrl(XhamsterMode.STRAIGHT, 1))
        // Listings paginate by path suffix; `?page=N` is ignored by the server.
        assertEquals("https://xhamster.com/gay/newest/2", XhamsterUrls.listingUrl(XhamsterMode.GAY, 2))
        assertEquals("https://xhamster.com/gay", XhamsterMode.GAY.baseUrl)
        assertEquals(XhamsterMode.SHEMALE, XhamsterMode.fromId("transgender"))
        assertEquals(XhamsterMode.SHEMALE, XhamsterMode.fromId("shemale"))
        assertEquals(XhamsterMode.GAY, XhamsterMode.inferFromUrl("https://xhamster.com/gay/videos/xh1"))
        assertEquals(XhamsterMode.STRAIGHT, XhamsterMode.inferFromUrl("https://xhamster.com/videos/xh1"))
    }
}
