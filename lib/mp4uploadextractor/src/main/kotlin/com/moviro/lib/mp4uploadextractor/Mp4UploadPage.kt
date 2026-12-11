package com.moviro.lib.mp4uploadextractor

import java.net.URI

internal object Mp4UploadPage {
    fun videoUrl(script: String, pageUrl: String): String? {
        val text = script.replace("\\/", "/")
        val raw = Regex("""\bsrc\s*:\s*['"]([^'"]+)['"]""").find(text)?.groupValues?.get(1)
            ?: Regex("""https?://[a-z0-9.-]*mp4upload\.[^/]+(?::\d+)?/[^\s"'<>\\]+\.mp4""").find(text)?.value
            ?: return null
        return runCatching { URI(pageUrl).resolve(raw).toString() }.getOrNull()
    }
}
