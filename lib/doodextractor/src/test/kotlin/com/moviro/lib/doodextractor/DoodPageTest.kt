package com.moviro.lib.doodextractor

import org.junit.Assert.*
import org.junit.Test

class DoodPageTest {
    @Test fun acceptsBothQuotesWithoutSwallowingPlayerCode() {
        assertEquals("/pass_md5/abc/token", DoodPage.passPath("$.get('/pass_md5/abc/token', cb)"))
        assertEquals("/pass_md5/abc/token", DoodPage.passPath("$.get(\"/pass_md5/abc/token\", cb)"))
        assertNull(DoodPage.passPath("unrelated player"))
    }
}
