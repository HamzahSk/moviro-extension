package com.moviro.lib.synchrony

import org.junit.Assert.*
import org.junit.Test

class DeobfuscatorTest {
    @Test fun deobfuscatesWithThePackagedRhinoAsset() {
        assertEquals("var a = 3;", Deobfuscator.deobfuscateScript("var a = 1 + 2;"))
    }
}
