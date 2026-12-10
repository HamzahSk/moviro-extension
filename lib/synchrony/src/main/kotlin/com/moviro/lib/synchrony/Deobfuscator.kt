package com.moviro.lib.synchrony

import com.moviro.lib.core.RhinoEngine
import com.moviro.lib.core.jsonInstance

/**
 * Helper class to deobfuscate JavaScript strings with synchrony.
 */
object Deobfuscator {
    fun deobfuscateScript(source: String): String? {
        val originalScript = javaClass.getResource("/com/moviro/lib/synchrony/$SCRIPT_NAME")
            ?.readText() ?: return null

        val synchronyScript = originalScript

        val sourceLiteral = jsonInstance.writeValueAsString(source)

        return RhinoEngine.create().use { engine ->
            engine.evaluate("globalThis.console = { log: () => {}, warn: () => {}, error: () => {}, trace: () => {} };")
            engine.evaluate(synchronyScript)
            engine.evaluate("new Deobfuscator().deobfuscateSource($sourceLiteral)") as? String
        }
    }
}

// Update this when the script is updated!
private const val SCRIPT_NAME = "synchrony-v2.4.5.1.rhino.js"
