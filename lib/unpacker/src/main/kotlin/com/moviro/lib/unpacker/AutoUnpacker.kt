package com.moviro.lib.unpacker

import com.moviro.lib.unpacker.jsunpacker.JsUnpacker
import com.moviro.lib.unpacker.Unpacker

fun autoUnpacker(packedScript: String): String? = runCatching {
    val jsUnpacker = try {
        JsUnpacker.unpackAndCombine(packedScript)
    } catch (e: Exception) {

        null
    }
    jsUnpacker ?: Unpacker.unpack(packedScript).takeIf(String::isNotBlank)
}.getOrNull()
