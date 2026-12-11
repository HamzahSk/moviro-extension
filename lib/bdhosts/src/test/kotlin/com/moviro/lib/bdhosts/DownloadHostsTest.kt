package com.moviro.lib.bdhosts

import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.nicehttp.Requests
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class DownloadHostsTest {
    private fun http(reply: (Request) -> Response) = Requests(OkHttpClient.Builder().addInterceptor { runCatching { reply(it.request()) }.getOrElse { it.printStackTrace(); throw java.io.IOException(it) } }.build())
    private fun response(req: Request, html: String, code: Int = 200, headers: Map<String, String> = emptyMap()) =
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .body(html.toResponseBody()).apply { headers.forEach { (k, v) -> header(k, v) } }.build()

    @Test(timeout = 15000) fun sharedGdflixKeepsR2WorkersPixelAndQuality() = runBlocking {
        val calls = mutableListOf<Request>()
        val client = http { req ->
            calls.add(req)
            if (req.url.host == "mirror.workers.dev") response(req, "", 302, mapOf("Location" to "https://cdn.example/v.mp4?sig=a%2Fb"))
            else response(req, """<title>Film 1080p</title><a href="https://cdn.r2.dev/movie.mp4?sig=x%2By">CLOUD DOWNLOAD</a><a href="https://mirror.workers.dev/get">Cloud</a><a href="https://pixeldrain.dev/u/testID">Pixel</a><a href="https://multiup.workers.dev/">GoFile</a>""")
        }
        val links = mutableListOf<ExtractorLink>()
        GDFlix(http = client).getUrl("https://new4.gdflix.cfd/file/1", "https://catalog.example/", {}, links::add)
        assertEquals(setOf("https://cdn.r2.dev/movie.mp4?sig=x%2By", "https://cdn.example/v.mp4?sig=a%2Fb", "https://pixeldrain.dev/api/file/testID"), links.map { it.url }.toSet())
        assertTrue(links.all { it.quality == 1080 && it.type == ExtractorLinkType.VIDEO })
        assertEquals(2, calls.size)
        assertTrue(calls.first().header("User-Agent").orEmpty().contains("Chrome"))
    }

    @Test(timeout = 15000) fun gdflixDrivebotRetainsCookieTokenPostAndSignedUrl() = runBlocking {
        val calls = mutableListOf<Request>()
        val client = http { req ->
            calls.add(req)
            when {
                req.url.host.contains("gdflix") -> response(req, """<title>720p</title><a href="https://drivebot.example/?id=id1&amp;do=do1==">DRIVEBOT LINK</a>""")
                req.method == "GET" -> response(req, """<script>formData.append('token', 'abcdef'); fetch('/download?id=postID')</script>""", headers = mapOf("Set-Cookie" to "PHPSESSID=fixture; Path=/"))
                else -> {
                    assertEquals("PHPSESSID=fixture", req.header("Cookie")?.trimEnd(';', ' '))
                    assertEquals("https://indexbot.lol/download?id=id1&do=do1", req.header("Referer"))
                    val buffer = Buffer(); req.body!!.writeTo(buffer)
                    assertEquals("token=abcdef", buffer.readUtf8())
                    response(req, """{"url":"https:\/\/cdn.example\/film.mp4?sig=a%2Fb"}""")
                }
            }
        }
        val links = mutableListOf<ExtractorLink>()
        GDFlix(http = client).getUrl("https://gdflix.io/file/1", null, {}, links::add)
        assertEquals("https://cdn.example/film.mp4?sig=a%2Fb", links.single().url)
        assertEquals(720, links.single().quality)
        assertEquals(listOf("GET", "GET", "POST"), calls.map { it.method })
    }

    @Test(timeout = 15000) fun seekableProbeRejects200AndHtmlAndKeepsRelativeRedirectSignature() {
        val calls = mutableListOf<Request>()
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            try {
            val req = chain.request(); calls.add(req)
            assertEquals("bytes=64-127", req.header("Range"))
            when (req.url.encodedPath) {
                "/redirect" -> response(req, "", 302, mapOf("Location" to "/movie.mp4?sig=a%2Fb"))
                "/movie.mp4" -> response(req, "video", 206, mapOf("Content-Type" to "video/mp4"))
                "/html" -> response(req, "<html/>", 206, mapOf("Content-Type" to "text/html"))
                else -> response(req, "video", 200, mapOf("Content-Type" to "video/mp4"))
            }
            } catch (e: AssertionError) { e.printStackTrace(); throw java.io.IOException(e) }
        }.build()
        assertEquals("https://cdn.example/movie.mp4?sig=a%2Fb", resolveDirectStreamUrl("https://cdn.example/redirect", client))
        assertNull(resolveDirectStreamUrl("https://cdn.example/no-range", client))
        assertNull(resolveDirectStreamUrl("https://cdn.example/html", client))
        assertEquals(4, calls.size)
    }

    @Test(timeout = 15000) fun bbuploadKeepsAjaxHeadersQualityAndReferer() = runBlocking {
        val client = http { req ->
            assertEquals("https://download.bbupload.to/ajax.php?action=getdownload&data=abc", req.url.toString())
            assertEquals("XMLHttpRequest", req.header("X-Requested-With"))
            assertEquals("https://download.bbupload.to/?v=abc", req.header("Referer"))
            response(req, """{"status":"success","data":{"FileName":"Film.2160p.mkv","downloadUrl":"https://cdn.example/movie.mkv?key=a%2Bb"}}""")
        }
        val links = mutableListOf<ExtractorLink>()
        BBUpload(client).getUrl("https://download.bbupload.to/?v=abc", null, {}, links::add)
        assertEquals("https://cdn.example/movie.mkv?key=a%2Bb", links.single().url)
        assertEquals(2160, links.single().quality)
        assertEquals("https://download.bbupload.to/", links.single().referer)
    }

    @Test(timeout = 15000) fun saveLinksRetainsTextPostAndSessionCookie() = runBlocking {
        val client = http { req ->
            when (req.method) {
                "GET" -> response(req, """<form class="flex"><input name="unused"><input name="token" value="fixture"></form>""", headers = mapOf("Set-Cookie" to "session=fixture; Path=/"))
                else -> {
                    assertEquals("https://savelinks.me/abc/unlock", req.url.toString())
                    assertEquals("session=fixture", req.header("Cookie"))
                    assertEquals("savelinks.me", req.header("Host"))
                    val buffer = Buffer(); req.body!!.writeTo(buffer)
                    assertEquals("token=fixture", buffer.readUtf8())
                    assertEquals("text/plain; charset=utf-8", req.body!!.contentType().toString())
                    response(req, """<li class="py-2"><a href="https://gdflix.io/file/1?sig=a%2Fb">play</a></li>""")
                }
            }
        }
        assertEquals(listOf("https://gdflix.io/file/1?sig=a%2Fb"), DownloadNavigation.saveLinks("https://savelinks.me/view/abc/", emptyMap(), client))
    }

    @Test(timeout = 15000) fun relativeAndPixelUrlsDoNotDecodeSignedQueries() {
        assertEquals("https://cdn.example/v.mp4?sig=a%2Fb+z", resolveAbsoluteUrl("https://cdn.example/page/1", "../v.mp4?sig=a%2Fb+z"))
        assertEquals("https://pixeldrain.dev/api/file/id", pixelDrainApiUrl("https://pixeldrain.dev/u/id?download"))
        assertEquals("https://pixeldrain.dev/api/file/id?sig=keep", pixelDrainApiUrl("https://pixeldrain.dev/api/file/id?sig=keep"))
    }

    @Test(timeout = 15000) fun watchOnlinePreservesVerifiedHlsSubtitlesAndPlayerHeaders() = runBlocking {
        val calls = mutableListOf<Request>()
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            try {
            val req = chain.request(); calls.add(req)
            val body = when (req.url.encodedPath) {
                "/e/1" -> """<script>var source="https://cdn.example/master.m3u8?sig=a%2Fb"; var sub="https://cdn.example/sub_eng.vtt?sig=x%2By";</script>"""
                "/master.m3u8" -> "#EXTM3U\n#EXT-X-STREAM-INF:RESOLUTION=1920x1080\nhigh/variant.m3u8?token=x%2By\n"
                "/high/variant.m3u8" -> "#EXTM3U\n#EXTINF:5,\n../segment.ts?token=x%2By\n"
                else -> "Gsegment" // MPEG-TS sync byte 0x47
            }
            response(req, body, headers = mapOf("Content-Type" to if (req.url.encodedPath.endsWith(".ts")) "video/mp2t" else "text/plain"))
            } catch (e: AssertionError) { e.printStackTrace(); throw java.io.IOException(e) }
        }.build()
        val links = mutableListOf<ExtractorLink>()
        val subs = mutableListOf<com.lagradost.cloudstream3.SubtitleFile>()
        WatchOnlineMom(Requests(transport), transport).getUrl("https://watch-online.mom/e/1", "https://catalog.example/", subs::add, links::add)
        assertEquals("https://cdn.example/master.m3u8?sig=a%2Fb", links.single().url)
        assertEquals(1080, links.single().quality)
        assertEquals(ExtractorLinkType.M3U8, links.single().type)
        assertEquals("https://watch-online.mom/e/1", links.single().referer)
        assertTrue(links.single().headers["User-Agent"].orEmpty().contains("Chrome"))
        assertEquals("https://cdn.example/sub_eng.vtt?sig=x%2By", subs.single().url)
        assertEquals("https://cdn.example/segment.ts?token=x%2By", calls.last().url.toString())
        assertTrue(calls.drop(1).all { it.header("Referer") == "https://watch-online.mom/e/1" })
    }

    @Test(timeout = 15000) fun uploadFlixRetainsFormCookieAndRangeValidatedCallback() = runBlocking {
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            try {
            val req = chain.request()
            when {
                req.url.host == "cdn.example" -> {
                    assertEquals("bytes=64-127", req.header("Range"))
                    response(req, "video", 206, mapOf("Content-Type" to "video/mp4"))
                }
                req.method == "GET" -> response(req, """<title>Film 720p</title><form><input name="op" value="download2"><input name="id" value="fixture"></form>""", headers = mapOf("Set-Cookie" to "sid=fixture; Path=/"))
                else -> {
                    assertEquals("sid=fixture", req.header("Cookie")?.trimEnd(';', ' '))
                    assertEquals("https://dl.uploadflix.com/file/1", req.header("Referer"))
                    val buffer = Buffer(); req.body!!.writeTo(buffer)
                    assertEquals("op=download2&id=fixture", buffer.readUtf8())
                    response(req, """<a href="https://cdn.example/d/film.mp4?sig=a%2Fb">download</a>""")
                }
            }
            } catch (e: AssertionError) { e.printStackTrace(); throw java.io.IOException(e) }
        }.build()
        val links = mutableListOf<ExtractorLink>()
        UploadFlix(Requests(transport), transport).getUrl("https://dl.uploadflix.com/file/1", null, {}, links::add)
        assertEquals("https://cdn.example/d/film.mp4?sig=a%2Fb", links.single().url)
        assertEquals(720, links.single().quality)
        assertTrue(links.single().headers["User-Agent"].orEmpty().contains("Chrome"))
    }

    @Test(timeout = 15000) fun banglaIndirectR2AndSpeedDlKeepDistinctProtocol() = runBlocking {
        val calls = java.util.Collections.synchronizedList(mutableListOf<Request>())
        val client = http { req ->
            calls.add(req)
            if (req.url.encodedPath == "/file/1") response(req, """<div class="text-center"><a href="/r2/start">Cloud R2</a><a href="https://mxgserver.workers.dev/film.mp4?sig=s%2Ft">Speed DL</a></div>""")
            else {
                assertEquals("https://gdflix.io/file/1", req.header("Referer"))
                response(req, """<a class="btn-success" href="https://cdn.r2.dev/film.mp4?sig=a%2Bb">download</a>""")
            }
        }
        val links = java.util.Collections.synchronizedList(mutableListOf<ExtractorLink>())
        BanglaGDFlix(client).getUrl("https://gdflix.io/file/1", "https://catalog.example/", {}, links::add)
        assertEquals(setOf("https://cdn.r2.dev/film.mp4?sig=a%2Bb", "https://mxgserver.workers.dev/film.mp4?sig=s%2Ft"), links.map { it.url }.toSet())
        assertEquals(2, calls.size)
    }

    @Test(timeout = 15000) fun streamHgAliasKeepsMirrorRefererHlsMp4AndSubtitles() = runBlocking {
        val client = http { req ->
            assertEquals("https://vibuxer.com/e/1", req.url.toString())
            assertEquals("https://catalog.example/", req.header("Referer"))
            response(req, """<script>var a="https://cdn.example/master.m3u8?sig=a%2Fb"; var b="https://cdn.example/video.mp4?sig=x%2By"; var c="https://cdn.example/sub_eng.vtt";</script>""")
        }
        val links = mutableListOf<ExtractorLink>()
        val subs = mutableListOf<com.lagradost.cloudstream3.SubtitleFile>()
        StreamHG(client).getUrl("https://hgcloud.to/e/1", "https://catalog.example/", subs::add, links::add)
        assertEquals(setOf(ExtractorLinkType.M3U8, ExtractorLinkType.VIDEO), links.map { it.type }.toSet())
        assertTrue(links.all { it.referer == "https://vibuxer.com/e/1" })
        assertEquals("https://cdn.example/sub_eng.vtt", subs.single().url)
    }

    @Test(timeout = 15000) fun multicloudAndGdxKeepRedirectAndCompletionStatus() = runBlocking {
        val client = http { req ->
            when (req.url.encodedPath) {
                "/multi" -> response(req, """<title>Film 720p</title><a class="premium-btn" href="https://cdn.example/multidownload?token=a%2Fb">Turbo Download</a>""")
                "/multidownload" -> response(req, "", 302, mapOf("Location" to "https://cdn.example/film.mp4?sig=a%2Fb"))
                "/gdx" -> response(req, """<title>Film 1080p</title><a href="https://gdxfiles.com/file/r2/1">R2</a>""")
                "/file/r2/1" -> response(req, """<script>completionUrl = "https://cdn.r2.dev/film.mp4?sig=x%2By";</script>""")
                else -> {
                    assertEquals("/file/r2/1/status", req.url.encodedPath)
                    assertEquals("XMLHttpRequest", req.header("X-Requested-With"))
                    response(req, """{"status":"completed"}""")
                }
            }
        }
        val links = mutableListOf<ExtractorLink>()
        MultiCloudLinks(client).getUrl("https://new3.multicloudlinks.com/multi", null, {}, links::add)
        GDxFiles(client).getUrl("https://gdxfiles.com/gdx", null, {}, links::add)
        assertEquals(listOf("https://cdn.example/film.mp4?sig=a%2Fb", "https://cdn.r2.dev/film.mp4?sig=x%2By"), links.map { it.url })
        assertEquals(listOf(720, 1080), links.map { it.quality })
    }

    @Test(timeout = 15000) fun ecloudKeepsProxyBodiesWorkerSessionAndLowPriorityInstant() = runBlocking {
        val calls = java.util.Collections.synchronizedList(mutableListOf<Request>())
        val client = http { req ->
            calls.add(req)
            val body = when (req.url.encodedPath) {
                "/stream" -> """<title>Film 1080p</title><button id="toxcloud-watch-btn" data-drive-id="drive1"></button>"""
                "/file" -> """<title>Film 1080p</title><button id="pixeldrain-btn-service" data-share-id="share1"></button>"""
                "/request/gofile_proxy.php" -> {
                    val buf = Buffer(); req.body!!.writeTo(buf)
                    assertEquals("drive_id=drive1&share_id=share1&mirror=pixeldrain", buf.readUtf8())
                    """{"success":true,"url":"https://worker.example/pixel"}"""
                }
                "/pixel" -> """<script>let session = {"status":"ready","url":"https://pixeldrain.dev/u/pixel1"};</script>"""
                "/request/toxcloud_proxy.php" -> {
                    val buf = Buffer(); req.body!!.writeTo(buf)
                    assertEquals("""{"drive_id":"drive1"}""", buf.readUtf8())
                    """{"success":true,"data":{"embed_url":"https://toxcloud.info/embed/1"}}"""
                }
                "/embed/1" -> """<script>const currentServers = [{"key":"hd","url":"https://toxhost.workers.dev/video"}];</script>"""
                "/video" -> {
                    assertEquals("1", req.url.queryParameter("check"))
                    """{"ready":true,"streamUrl":"https://cdn.example/video.mp4?sig=a%2Fb"}"""
                }
                else -> {
                    assertEquals("/request/proxy_handler.php", req.url.encodedPath)
                    """{"success":true,"download_url":"https://cdn.example/instant.mp4?sig=x%2By"}"""
                }
            }
            response(req, body)
        }
        val links = java.util.Collections.synchronizedList(mutableListOf<ExtractorLink>())
        ECloud(client).getUrl("https://ecloud.my.id/file?id=share1", "https://catalog.example/", {}, links::add)
        assertEquals(setOf("https://pixeldrain.dev/api/file/pixel1", "https://cdn.example/video.mp4?sig=a%2Fb", "https://cdn.example/instant.mp4?sig=x%2By"), links.map { it.url }.toSet())
        assertEquals("ECloud Instant", links.last().source)
        assertEquals(com.lagradost.cloudstream3.utils.Qualities.Unknown.value, links.last().quality)
        assertTrue(links.dropLast(1).all { it.quality == 1080 })
        assertTrue(calls.filter { it.method == "POST" }.all { !it.header("Referer").isNullOrBlank() })
    }
}
