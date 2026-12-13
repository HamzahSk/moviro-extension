package com.moviro.lib.xvideosextractor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Offline tests for the mode/session contract: default application before the
 * first request, switching, restart recovery, cookie scoping, failure retry and
 * quick successive choices. All HTTP is intercepted, so nothing hits the site.
 */
class XvideosSessionTest {
    private val html = "<html><body>no cards</body></html>"
    private val now = 1_700_000_000_000L

    private class Recorder {
        val requests = CopyOnWriteArrayList<Request>()

        fun path(index: Int): String = requests[index].url.encodedPath

        fun cookie(index: Int): String = requests[index].header("Cookie").orEmpty()

        fun switchTargets(): List<String> = requests
            .filter { it.url.encodedPath.startsWith("/switch-sexual-orientation/") }
            .map { it.url.encodedPath.substringAfter("/switch-sexual-orientation/") }
    }

    private fun client(
        recorder: Recorder,
        beforeRespond: (Request) -> Unit = {},
        respond: (Request) -> Response,
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            recorder.requests += request
            beforeRespond(request)
            respond(request)
        }
        .build()

    private fun response(
        request: Request,
        code: Int = 200,
        setCookie: String? = null,
        body: String = html,
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .apply { setCookie?.let { addHeader("Set-Cookie", it) } }
        .body(body.toResponseBody("text/html".toMediaType()))
        .build()

    private fun storedSession(token: String): String = XvideosCookieJar()
        .apply {
            absorb("session_token=$token; path=/; domain=.xvideos.com", "${XvideosUrls.SITE}/", now)
        }
        .serialize()

    @Test
    fun defaultStraightIsAppliedBeforeTheFirstListingAfterInstall() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request ->
            if (request.method == "POST") {
                response(request, 302, "session_token=straight-token; path=/; domain=.xvideos.com")
            } else {
                response(request)
            }
        }
        val session = XvideosSession(http, XvideosMode.STRAIGHT)

        session.ensureMode(XvideosMode.STRAIGHT)
        session.listing(XvideosListingKind.HOME, 1, XvideosMode.STRAIGHT)

        assertEquals(listOf("straight/straight"), recorder.switchTargets())
        assertEquals("POST", recorder.requests[0].method)
        assertEquals("/", recorder.path(1))
        assertTrue(recorder.cookie(1).contains("session_token=straight-token"))
        assertEquals(XvideosMode.STRAIGHT, session.orientationMode)
    }

    @Test
    fun switchingPostsFromTheCurrentOrientationAndRequestsUseTheNewCookie() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request ->
            if (request.method == "POST") {
                response(request, 302, "session_token=gay-token; path=/; domain=.xvideos.com")
            } else {
                response(request)
            }
        }
        val session = XvideosSession(
            http,
            XvideosMode.STRAIGHT,
            storedSession("straight-token"),
            XvideosMode.STRAIGHT,
        )

        session.ensureMode(XvideosMode.GAY)
        assertEquals(listOf("gay/straight"), recorder.switchTargets())
        assertEquals("session_token=straight-token", recorder.cookie(0))
        assertEquals(XvideosMode.GAY, session.orientationMode)

        session.listing(XvideosListingKind.HOME, 1, XvideosMode.GAY)
        assertEquals("/gay", recorder.path(1))
        assertTrue(recorder.cookie(1).contains("session_token=gay-token"))
        assertTrue(session.exportedCookies().contains("gay-token"))
        assertFalse(session.exportedCookies().contains("straight-token"))
    }

    @Test
    fun restoredSessionSkipsSwitchButRebuildsWhenTheTokenIsGone() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request ->
            response(request, 302, "session_token=fresh; path=/; domain=.xvideos.com")
        }

        val restored = XvideosSession(
            http,
            XvideosMode.GAY,
            storedSession("gay-token"),
            XvideosMode.GAY,
        )
        restored.ensureMode(XvideosMode.GAY)
        assertTrue(recorder.requests.isEmpty())
        assertEquals(XvideosMode.GAY, restored.mode)

        val expired = XvideosSession(http, XvideosMode.GAY, "", XvideosMode.GAY)
        expired.ensureMode(XvideosMode.GAY)
        assertEquals(listOf("gay/gay"), recorder.switchTargets())
        assertEquals(XvideosMode.GAY, expired.mode)
    }

    @Test
    fun restoredSessionWithADifferentPreferenceSwitchesAgain() = runBlocking {
        // The user picked Gay while a previous switch failed; the stored cookie is
        // still Straight. Restart must not trust the token alone.
        val recorder = Recorder()
        val http = client(recorder) { request ->
            response(request, 302, "session_token=gay-token; path=/; domain=.xvideos.com")
        }
        val session = XvideosSession(
            http,
            XvideosMode.GAY,
            storedSession("straight-token"),
            XvideosMode.STRAIGHT,
        )

        session.ensureMode(XvideosMode.GAY)

        assertEquals(listOf("gay/straight"), recorder.switchTargets())
        assertEquals(XvideosMode.GAY, session.orientationMode)
        assertTrue(session.exportedCookies().contains("gay-token"))
    }

    @Test
    fun failedSwitchKeepsTheSavedPreferenceForTheNextRequest() = runBlocking {
        val recorder = Recorder()
        var failing = true
        val http = client(recorder) { request ->
            if (request.method == "POST" && failing) {
                response(request, 500)
            } else if (request.method == "POST") {
                response(request, 302, "session_token=gay-token; path=/; domain=.xvideos.com")
            } else {
                response(request)
            }
        }
        val session = XvideosSession(http, XvideosMode.STRAIGHT)

        val failure = runCatching { session.ensureMode(XvideosMode.GAY) }
        assertTrue(failure.isFailure)
        assertEquals(XvideosMode.STRAIGHT, session.mode)
        assertEquals(XvideosMode.STRAIGHT, session.orientationMode)

        failing = false
        session.ensureMode(XvideosMode.GAY)
        assertEquals(listOf("gay/straight", "gay/straight"), recorder.switchTargets())
        assertEquals(XvideosMode.GAY, session.mode)
        assertTrue(session.exportedCookies().contains("gay-token"))
    }

    @Test
    fun lesbianUsesTheTagListingWithoutPostingAnOrientation() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request -> response(request) }
        val session = XvideosSession(http, XvideosMode.LESBIAN, storedSession("straight-token"))

        session.ensureMode(XvideosMode.LESBIAN)
        assertTrue(recorder.requests.isEmpty())
        assertEquals(XvideosMode.LESBIAN, session.mode)
        // The stored cookie orientation stays the base for a later orientation switch.
        assertEquals(XvideosMode.STRAIGHT, session.orientationMode)

        session.listing(XvideosListingKind.HOME, 2, XvideosMode.LESBIAN)
        assertEquals("/tags/lesbian/1", recorder.path(0))
        assertTrue(recorder.cookie(0).contains("session_token=straight-token"))
    }

    @Test
    fun quickSuccessiveChoicesSerializeAndKeepOnlyTheLatestCookie() = runBlocking {
        val recorder = Recorder()
        val gayStarted = CountDownLatch(1)
        val releaseGay = CountDownLatch(1)
        val http = client(
            recorder,
            beforeRespond = { request ->
                if (request.url.encodedPath.contains("/gay/")) {
                    gayStarted.countDown()
                    releaseGay.await(5, TimeUnit.SECONDS)
                }
            },
        ) { request ->
            val target = request.url.encodedPath
                .removePrefix("/switch-sexual-orientation/")
                .substringBefore("/")
            response(request, 302, "session_token=$target-token; path=/; domain=.xvideos.com")
        }
        val session = XvideosSession(http, XvideosMode.STRAIGHT)

        CoroutineScope(Dispatchers.IO).run {
            val gay = async { session.ensureMode(XvideosMode.GAY) }
            assertTrue(gayStarted.await(5, TimeUnit.SECONDS))
            val trans = async { session.ensureMode(XvideosMode.TRANS) }
            delay(100)
            assertFalse(trans.isCompleted)
            releaseGay.countDown()
            gay.await()
            trans.await()
        }

        assertEquals(listOf("gay/straight", "trans/gay"), recorder.switchTargets())
        assertEquals(XvideosMode.TRANS, session.mode)
        assertEquals(XvideosMode.TRANS, session.orientationMode)
        assertTrue(session.exportedCookies().contains("trans-token"))
        assertFalse(session.exportedCookies().contains("gay-token"))
    }
    @Test
    fun searchFetchesOnlyTheRequestedPageWithQueryModeCookiesAndExplicitHasNext() = runBlocking {
        for (mode in XvideosMode.entries) {
            val recorder = Recorder()
            val http = client(recorder) { request ->
                val fixture = if (request.url.queryParameter("p") == null) "search-next.html" else "search-terminal.html"
                response(request, body = javaClass.getResource("/xvideos/$fixture")!!.readText())
            }
            val session = XvideosSession(http, mode, storedSession("fixture-token"), mode.takeIf { it.switchesOrientation })
            val query = "fixture + & / café"
            val first = session.listing(XvideosListingKind.SEARCH, 1, mode, query)
            val second = session.listing(XvideosListingKind.SEARCH, 2, mode, query)
            assertEquals(2, recorder.requests.size)
            assertEquals(query, recorder.requests[0].url.queryParameter("k"))
            assertEquals(query, recorder.requests[1].url.queryParameter("k"))
            assertEquals(null, recorder.requests[0].url.queryParameter("p"))
            assertEquals("1", recorder.requests[1].url.queryParameter("p"))
            assertEquals("/", recorder.path(0))
            assertEquals("/", recorder.path(1))
            assertEquals("https://www.xvideos.com/?k=fixture%20%2B%20%26%20%2F%20caf%C3%A9&p=1", recorder.requests[1].url.toString())
            assertTrue(recorder.requests.all { it.method == "GET" && it.header("Cookie") == "session_token=fixture-token" })
            assertTrue(first.hasNext)
            assertFalse(second.hasNext)
            assertEquals(listOf("aaaa1111"), first.items.map { it.eid })
            assertEquals(listOf("bbbb2222"), second.items.map { it.eid })
            assertEquals(2, second.page)
            assertEquals(mode, session.mode)
            assertTrue(recorder.switchTargets().isEmpty())
        }
    }

    @Test
    fun paginationFailuresPropagateWithoutChangingModeOrCookies() = runBlocking {
        for (body in listOf("failure", "<title>Just a moment...</title>", "")) {
            val recorder = Recorder()
            val http = client(recorder) { request -> response(request, code = if (body == "failure") 503 else 200, body = body) }
            val session = XvideosSession(http, XvideosMode.GAY, storedSession("fixture-token"), XvideosMode.GAY)
            assertTrue(runCatching { session.listing(XvideosListingKind.SEARCH, 2, XvideosMode.GAY, "fixture") }.isFailure)
            assertEquals(1, recorder.requests.size)
            assertEquals(XvideosMode.GAY, session.mode)
            assertTrue(session.exportedCookies().contains("fixture-token"))
        }
    }

    @Test
    fun homeAndSectionPaginationPreservePreferenceAndSession() = runBlocking {
        val recorder = Recorder()
        val http = client(recorder) { request -> response(request, body = javaClass.getResource("/xvideos/search-terminal.html")!!.readText()) }
        val session = XvideosSession(http, XvideosMode.GAY, storedSession("fixture-token"), XvideosMode.GAY)
        for (mode in XvideosMode.entries) {
            session.listing(XvideosListingKind.HOME, 1, mode)
            val terminal = session.listing(XvideosListingKind.HOME, 2, mode)
            assertFalse(terminal.hasNext)
        }
        session.listing(XvideosListingKind.TAG, 2, tag = "fixture tag")
        session.listing(XvideosListingKind.BEST, 2, period = "2026-12")
        assertEquals(listOf("/", "/new/1", "/gay", "/gay/1", "/tags/lesbian", "/tags/lesbian/1", "/trans", "/trans/1", "/tags/fixture-tag/1", "/best/2026-12/1"), recorder.requests.map { it.url.encodedPath })
        assertTrue(recorder.requests.all { it.method == "GET" && it.header("Cookie") == "session_token=fixture-token" })
        assertEquals(XvideosMode.GAY, session.mode)
        assertEquals(XvideosMode.GAY, session.orientationMode)
    }

}
