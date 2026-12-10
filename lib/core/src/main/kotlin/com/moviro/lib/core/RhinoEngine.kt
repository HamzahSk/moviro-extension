package com.moviro.lib.core

import org.mozilla.javascript.Context
import org.mozilla.javascript.Scriptable

/** A scoped JavaScript engine using CloudStream's existing Rhino runtime. */
class RhinoEngine private constructor() : java.io.Closeable {
    private val context = Context.enter().apply { optimizationLevel = -1; languageVersion = Context.VERSION_ES6 }
    private val scope: Scriptable = context.initSafeStandardObjects()
    init { context.evaluateString(scope, "var globalThis = this;", "init", 1, null) }
    fun evaluate(script: String): Any? = context.evaluateString(scope, script, "extractor", 1, null)
    override fun close() = Context.exit()
    companion object { fun create() = RhinoEngine() }
}
