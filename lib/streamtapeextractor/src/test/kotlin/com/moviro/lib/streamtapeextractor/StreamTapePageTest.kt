package com.moviro.lib.streamtapeextractor

import org.junit.Assert.*
import org.junit.Test

class StreamTapePageTest {
    @Test fun concatAndSubstringAcrossMirrors() {
        assertEquals("https://cdn/file?id=one&stream=1", StreamTapePage.videoUrl("document.getElementById('robotlink').innerHTML = '//cdn/' + ('xcdfile?id=one').substring(3)"))
        assertEquals("https://cdn/file?id=two&stream=1", StreamTapePage.videoUrl("document.getElementById(\"ideoolink\").innerHTML = '//cdn/' + 'file?id=two&stream=1'"))
        assertNull(StreamTapePage.videoUrl("document.getElementById('robotlink').innerHTML = '//cdn/' + 'x'.substring(99)"))
    }
}
