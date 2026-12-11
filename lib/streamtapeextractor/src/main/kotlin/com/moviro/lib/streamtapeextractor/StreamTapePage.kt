package com.moviro.lib.streamtapeextractor

internal object StreamTapePage {
    fun videoUrl(html: String): String? {
        val match = Regex("""getElementById\(['"](?:robot|ideoo)link['"]\)\.innerHTML\s*=\s*['"]([^'"]+)['"]\s*\+\s*\(?['"]([^'"]+)['"]\)?(?:\.substring\((\d+)\))?""").find(html) ?: return null
        val suffix = match.groupValues[2]
        val skip = match.groupValues[3].toIntOrNull() ?: 0
        if (skip !in 0..suffix.length) return null
        val raw = match.groupValues[1] + suffix.substring(skip)
        val url = if (raw.startsWith("//")) "https:$raw" else raw
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null
        return if (url.contains("&stream=")) url else "$url&stream=1"
    }
}
