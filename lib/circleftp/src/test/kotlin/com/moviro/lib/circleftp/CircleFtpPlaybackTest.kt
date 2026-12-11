package com.moviro.lib.circleftp

import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CircleFtpPlaybackTest {
    @Test fun emitsDomainAndIpWithoutLosingEncodingOrPlaybackHeaders() = runBlocking {
        val links = mutableListOf<ExtractorLink>()
        CircleFtpPlayback({ "http://new.circleftp.net" }, { "Circle" }).resolve("http://ftp17.circleftp.net/Movie%20Name.mkv?sig=a%2Fb", false, {}, links::add)
        assertEquals(listOf("http://ftp17.circleftp.net/Movie%20Name.mkv?sig=a%2Fb", "http://15.1.3.8/Movie%20Name.mkv?sig=a%2Fb"), links.map { it.url })
        assertEquals(listOf("Circle [Domain]", "Circle [Direct IP]"), links.map { it.name })
        assertTrue(links.all { it.headers["Connection"] == "close" && it.headers["Accept-Encoding"] == "identity" })
    }
}
