package com.moviro.lib.xhamsterextractor

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Offline session tests: mode cookie/path application, Set-Cookie handling,
 * redirect-aware URLs, cookie scoping and the fresh-source contract. All HTTP is
 * intercepted; nothing reaches the network.
 */
class XhamsterSessionTest {
    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    private val listingHtml = fixture("xhamster_listing.html")
    private val detailInitials = fixture("xhamster_detail_initials.json")
    private val now = 1_700_000_000_000L

    private val detailHtml = "<html><body><script>window.initials=$detailInitials;</script></body></html>"

    private class Recorder {
        val requests = CopyOnWriteArrayList<Request>()
        fun cookie(index: Int): String = requests[index].header("Cookie").orEmpty()
        fun referer(index: Int): String? = requests[index].header("Referer")
        fun path(index: Int): String = requests[index].url.encodedPath
    }

    private fun client(recorder: Recorder, handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                recorder.requests += request
                handler(request)
            }
            .build()

    private fun respond(
        request: Request,
        body: String,
        code: Int = 200,
        type: String = "text/html; charset=utf-8",
        setCookie: List<String> = emptyList(),
        finalUrl: String? = null,
    ): Response {
        val url = finalUrl ?: request.url.toString()
        val built = request.newBuilder().url(url).build()
        return Response.Builder()
            .request(built)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody(type.toMediaType()))
            .also { builder -> setCookie.forEach { builder.addHeader("Set-Cookie", it) } }
            .build()
    }

    @Test
    fun straightModeCookieAndPathAreAppliedBeforeTheFirstListing() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request -> respond(request, listingHtml) }
        val session = XhamsterSession(http, XhamsterMode.STRAIGHT, null, now = { now })

        val listing = session.listing(page = 1)
        assertEquals(2, listing.items.size)
        assertEquals("/newest", recorder.path(0))
        assertTrue(recorder.cookie(0).contains("${XhamsterSession.MODE_COOKIE}=straight"))
        assertTrue("consent cookie avoids the age wall", recorder.cookie(0).contains("cookie_accept_v2="))
        assertEquals("https://xhamster.com/", recorder.referer(0))
    }

    @Test
    fun gayAndTransgenderUseTheirOwnPathAndCookie() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request -> respond(request, listingHtml) }
        val session = XhamsterSession(http, XhamsterMode.STRAIGHT, null, now = { now })

        session.ensureMode(XhamsterMode.GAY)
        session.listing(page = 2)
        assertEquals("/gay/newest/2", recorder.path(0))
        assertTrue(recorder.cookie(0).contains("${XhamsterSession.MODE_COOKIE}=gay"))
        assertFalse(recorder.cookie(0).contains("=straight"))

        session.ensureMode(XhamsterMode.SHEMALE)
        session.listing()
        assertEquals("/shemale/newest", recorder.path(1))
        assertTrue(recorder.cookie(1).contains("${XhamsterSession.MODE_COOKIE}=shemale"))
    }

    @Test
    fun searchUsesModePathAndEncodesTheQuery() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request -> respond(request, listingHtml) }
        val session = XhamsterSession(http, XhamsterMode.SHEMALE, null, now = { now })

        session.search("two words & more")
        assertEquals("/shemale/search/two%20words%20%26%20more", recorder.path(0))
        assertEquals(
            "/shemale/search/two%20words%20%26%20more",
            recorder.requests[0].url.encodedPath,
        )
    }

    @Test
    fun searchRequestsDistinctPagesAndPreservesQueryModePreviewAndErrors() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request ->
            val page = request.url.queryParameter("page")?.toInt() ?: 1
            if (page == 5) respond(request, "failure", code = 503)
            else respond(request, fixture(if (page == 4) "xhamster_search_empty.html" else "xhamster_search_$page.html"))
        }
        val session = XhamsterSession(http, XhamsterMode.GAY, null, now = { now })
        val pages = (1..4).map { session.search("two words & more", it, XhamsterMode.GAY) }
        assertEquals(listOf(1, 2, 3, 4), pages.map { it.page })
        assertEquals(listOf(true, true, false, false), pages.map { it.hasNext })
        assertEquals(listOf("1", "2", "3"), pages.take(3).map { it.items.single().eid })
        assertTrue(pages[3].items.isEmpty())
        pages.take(3).forEachIndexed { index, result ->
            assertEquals("https://xhamster.com/preview/${index + 1}.webm?sig=a%2Fb%2Bc&expires=123",
                result.items.single().videoPreview)
        }
        assertNull(recorder.requests[0].url.queryParameter("page"))
        assertEquals("2", recorder.requests[1].url.queryParameter("page"))
        recorder.requests.forEach { request ->
            assertEquals("/gay/search/two%20words%20%26%20more", request.url.encodedPath)
            assertTrue(request.header("Cookie").orEmpty().contains("x_content_preference_index=gay"))
        }
        val failure = runCatching { session.search("two words & more", 5, XhamsterMode.GAY) }.exceptionOrNull()
        assertTrue("HTTP error must propagate rather than return a last page", failure is IOException)
    }

    @Test
    fun siteSetCookieIsKeptButCannotUndoTheRequestedMode() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request ->
            respond(
                request,
                listingHtml,
                setCookie = listOf(
                    "cookie_accept_v2=%7B%22e%22%3A1%7D; path=/; domain=.xhamster.com; Max-Age=31536000",
                    "_cfg=placeholder; expires=Mon, 11 Jan 2027 16:04:22 GMT; path=/; domain=.xhamster.com; secure; HttpOnly",
                    // A stale orientation reply must not flip the session back.
                    "x_content_preference_index=straight; path=/; domain=.xhamster.com",
                ),
            )
        }
        val session = XhamsterSession(http, XhamsterMode.GAY, null, now = { now })
        session.listing()

        assertEquals(XhamsterMode.GAY, session.mode)
        session.listing()
        assertTrue(recorder.cookie(1).contains("${XhamsterSession.MODE_COOKIE}=gay"))
        val exported = session.exportedCookies()
        assertTrue(exported.contains("_cfg"))
        assertTrue(exported.contains("gay"))
    }

    @Test
    fun cookiesNeverReachCdnHosts() {
        val jar = XhamsterCookieJar()
        jar.set(XhamsterSession.MODE_COOKIE, "gay", "xhamster.com")
        jar.absorb("session=private; path=/; domain=.xhamster.com", "https://xhamster.com/", now)
        assertTrue(jar.headerFor("https://xhamster.com/videos/x", now).contains("session=private"))
        assertEquals("", jar.headerFor("https://video-nss.xhcdn.com/signed/file.mp4", now))
        assertEquals("", jar.headerFor("https://xhamster.com.evil.example/x", now))
    }

    @Test
    fun videoReadsFreshSourcesAndResolvesPlaylistAfterRedirect() = runBlocking {
        val recorder = Recorder()
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=373449,BANDWIDTH=560174,RESOLUTION=1280x720,CODECS="mp4a.40.2,avc1.4d4015"
            720p.h264.mp4.m3u8
        """.trimIndent()
        val http = client(recorder) { request ->
            when {
                request.url.encodedPath == "/videos/xhNZ6AL" -> respond(
                    request,
                    detailHtml,
                    finalUrl = "https://xhamster.com/videos/xhNZ6AL",
                )
                request.url.host.endsWith("xhcdn.com") -> respond(
                    request,
                    master,
                    type = "application/vnd.apple.mpegurl",
                    // The CDN redirects the signed master URL to a different host.
                    finalUrl = "https://video-nss.xhcdn.com/redirected/_TPL_.h264.mp4.m3u8",
                )
                else -> throw IOException("unexpected request ${request.url}")
            }
        }
        val session = XhamsterSession(http, XhamsterMode.STRAIGHT, null, now = { now })
        val detail = session.video("https://xhamster.com/videos/xhNZ6AL")

        assertEquals("xhNZ6AL", detail.idHash)
        assertTrue("expected decoded streams, got ${detail.streams}", detail.streams.isNotEmpty())
        assertTrue(detail.related.isNotEmpty())
        assertEquals(1, detail.hlsVariants.size)
        assertEquals(720, detail.hlsVariants[0].height)
        // Relative variant resolved against the *final* playlist URL, not the requested one.
        assertEquals(
            "https://video-nss.xhcdn.com/redirected/720p.h264.mp4.m3u8",
            detail.hlsVariants[0].url,
        )
        // The playlist request carried the page referer and no CDN cookies.
        assertEquals("https://xhamster.com/videos/xhNZ6AL", recorder.referer(1))
        assertTrue("CDN request must not carry site cookies", recorder.cookie(1).isBlank())
    }

    @Test
    fun relatedFallsBackToPageRecommendationsWhenTheApiFails() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request ->
            when {
                request.url.encodedPath == "/videos/xhNZ6AL" -> respond(request, detailHtml)
                request.url.encodedPath.startsWith("/api/front/player/video-list/") ->
                    respond(request, """{"error":true}""", code = 404, type = "application/json")
                request.url.host.endsWith("xhcdn.com") -> respond(request, "#EXTM3U\n", type = "application/vnd.apple.mpegurl")
                else -> throw IOException("unexpected request ${request.url}")
            }
        }
        val session = XhamsterSession(http, XhamsterMode.STRAIGHT, null, now = { now })
        val detail = session.video("https://xhamster.com/videos/xhNZ6AL")
        val related = session.related(detail)
        assertEquals(detail.related, related)
        assertTrue(related.isNotEmpty())
    }

    @Test(expected = IOException::class)
    fun challengePagesAreReportedAsErrors(): Unit = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request ->
            respond(request, "<html><title>Just a moment...</title><body>cf-challenge</body></html>")
        }
        val session = XhamsterSession(http, XhamsterMode.STRAIGHT, null, now = { now })
        session.listing()
        Unit
    }

    @Test(expected = IOException::class)
    fun videoPageWithoutInitialsIsReportedAsError(): Unit = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request ->
            respond(request, "<html><body>age verification</body></html>")
        }
        val session = XhamsterSession(http, XhamsterMode.STRAIGHT, null, now = { now })
        session.video("https://xhamster.com/videos/xhNZ6AL")
        Unit
    }

    @Test
    fun storedCookiesAreRestoredForTheNextRun() {
        val jar = XhamsterCookieJar()
        jar.absorb(
            "stick_uid=placeholder; Max-Age=31536000; Path=/; HttpOnly",
            "https://xhamster.com/",
            now,
        )
        jar.set(XhamsterSession.MODE_COOKIE, "shemale", "xhamster.com")
        val restored = XhamsterCookieJar.parse(jar.serialize())
        assertEquals("placeholder", restored.get("stick_uid", now))
        assertEquals("shemale", restored.get(XhamsterSession.MODE_COOKIE, now))
        assertEquals("", restored.headerFor("https://video7.xhcdn.com/x.mp4", now))
    }

    @Test
    fun normalizeVideoUrlRejectsForeignHosts() {
        val session = XhamsterSession(OkHttpClient(), XhamsterMode.STRAIGHT, null, now = { now })
        assertEquals(
            "https://xhamster.com/videos/xhNZ6AL",
            session.normalizeVideoUrl("xhamster.com/videos/xhNZ6AL"),
        )
        assertNull(runCatching { session.normalizeVideoUrl("https://example.com/videos/x") }.getOrNull())
        assertNull(runCatching { session.normalizeVideoUrl("") }.getOrNull())
    }
}
