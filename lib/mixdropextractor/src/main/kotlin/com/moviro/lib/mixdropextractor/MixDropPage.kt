package com.moviro.lib.mixdropextractor

import java.net.URI

internal object MixDropPage {
    fun videoUrl(script: String, pageUrl: String): String? {
        val raw = Regex("""(?:MD)?Core\.wurl\s*=\s*['"]([^'"]+)['"]""")
            .find(script.replace("\\/", "/"))?.groupValues?.get(1) ?: return null
        return runCatching { URI(pageUrl).resolve(raw).toString() }.getOrNull()
    }
}
