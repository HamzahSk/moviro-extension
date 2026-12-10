package com.moviro.lib.vidmolyextractor

import org.junit.Assert.assertEquals
import org.junit.Test

class VidMolySourcesTest {
    @Test fun acceptsBothQuoteStylesMultilineAndNoTrailingComma() {
        val fixture = """sources: [
            {file: 'https://cdn.example/master.m3u8?sig=a%2Fb'},
            {"file": "/backup.m3u8?token=keep"}
        ]"""
        assertEquals(listOf("https://cdn.example/master.m3u8?sig=a%2Fb", "/backup.m3u8?token=keep"), VidMolySources.parse(fixture))
    }

    @Test fun legacySingleSourceEscapingAndDuplicateFiles() {
        assertEquals(listOf("https://cdn.example/master.m3u8"), VidMolySources.parse("""sources: [{file:'https:\/\/cdn.example\/master.m3u8'}, {file:'https://cdn.example/master.m3u8'}],"""))
        assertEquals(listOf("/plain.m3u8"), VidMolySources.parse("""file: '/plain.m3u8'"""))
        assertEquals(emptyList<String>(), VidMolySources.parse("<html>challenge</html>"))
    }
}
