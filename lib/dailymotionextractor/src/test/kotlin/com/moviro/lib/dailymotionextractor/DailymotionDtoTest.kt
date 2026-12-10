package com.moviro.lib.dailymotionextractor

import com.moviro.lib.core.parseAs
import org.junit.Assert.*
import org.junit.Test

class DailymotionDtoTest {
    @Test fun decodesLanguageMapAndEmptySubtitleArray() {
        val data = """{"subtitles":{"data":{"id":{"label":"Indonesian","urls":["https://cdn.example/id.vtt"]}}},"stream_formats":{"auto":"fMP4"},"unknown":true}""".parseAs<DailyQuality>()
        assertEquals("Indonesian", data.subtitles!!.data.single().label)
        assertTrue(data.isFmp4)
        assertTrue("""{"subtitles":{"data":[]}}""".parseAs<DailyQuality>().subtitles!!.data.isEmpty())
    }
}
