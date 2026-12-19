package com.moviro.lib.castextractor

import java.net.URI

/**
 * Pure (offline-testable) scanning of a CAST embed page.
 *
 * The cast embed is a JavaScript player page rather than a static playlist:
 * its sources hide in JW-player setup objects, packed scripts, JSON configs
 * and player API calls. These helpers pull candidate stream URLs and player
 * API paths out of such markup without touching the network; [CastResolver]
 * supplies the fetches.
 */
object CastPageScan {
    private val ABSOLUTE_MEDIA_REGEX =
        Regex("""(?:https?:)?//[^\s"'<>\\]+?\.(?:m3u8|mp4)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
    private val ASSIGNMENT_MEDIA_REGEX =
        Regex("""(?:file|source|src|url|streamUrl)\s*[:=]\s*['"]([^'"]+?\.(?:m3u8|mp4)(?:\?[^'"]*)?)['"]""", RegexOption.IGNORE_CASE)
    private val SCRIPT_SRC_REGEX =
        Regex("""<script[^>]*\bsrc\s*=\s*['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
    private val POST_PATH_REGEX =
        Regex("""\.post\(\s*['"]([^'"]+)['"]""")
    private val API_PHP_REGEX =
        Regex("""['"]/?((?:api[\w-]*|player[\w-]*)\.php[^'"]*)['"]""")
    private val BYSE_E_PATH_REGEX = Regex("""/e/([A-Za-z0-9_-]+)/?""")

    /**
     * Stream URLs referenced by [html] (absolute or resolved against
     * [baseUrl]), de-duplicated, master playlists first.
     */
    fun extractStreamUrls(html: String, baseUrl: String): List<String> {
        if (html.isBlank()) return emptyList()
        val unescaped = html.replace("\\/", "/")
        val found = LinkedHashSet<String>()

        ABSOLUTE_MEDIA_REGEX.findAll(unescaped).forEach { match ->
            resolve(match.value, baseUrl)?.let { found.add(it) }
        }
        ASSIGNMENT_MEDIA_REGEX.findAll(unescaped).forEach { match ->
            resolve(match.groupValues[1], baseUrl)?.let { found.add(it) }
        }

        return found.sortedByDescending { it.contains("master.m3u8", ignoreCase = true) }
    }

    /** `<script src>` URLs in document order (candidates for the player API path). */
    fun extractScriptSrcs(html: String): List<String> {
        return SCRIPT_SRC_REGEX.findAll(html).map { it.groupValues[1] }.distinct().toList()
    }

    /**
     * Player API paths referenced by page/script text: explicit
     * `.post("...")` targets first, then bare `api*.php` references.
     */
    fun extractApiPaths(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val unescaped = text.replace("\\/", "/")
        val paths = LinkedHashSet<String>()
        POST_PATH_REGEX.findAll(unescaped).forEach { paths.add(it.groupValues[1]) }
        API_PHP_REGEX.findAll(unescaped).forEach { paths.add(it.groupValues[1]) }
        return paths.filter { it.contains(".php", ignoreCase = true) || it.startsWith("/") }.toList()
    }

    /** Video id for player API calls: `?id=...` query param, else the last path segment. */
    fun videoIdFromEmbed(embedUrl: String): String? {
        return try {
            val uri = URI(embedUrl.trim())
            val fromQuery = uri.query
                ?.split('&')
                ?.firstOrNull { it.startsWith("id=") }
                ?.removePrefix("id=")
                ?.takeIf { it.isNotBlank() }
            fromQuery ?: uri.path?.split('/')?.lastOrNull { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Byse-family file code from an embed URL (`https://<host>/e/<code>`),
     * or null when the embed is not shaped like a Byse player. [CastResolver]
     * uses this to route HD cast embeds to the shared Byse HTTP replay
     * (`lib/multimovies` MMFilemoon) instead of the generic page scan.
     */
    fun byseCodeFromEmbed(embedUrl: String): String? {
        return try {
            val uri = URI(embedUrl.trim())
            BYSE_E_PATH_REGEX.matchEntire(uri.path ?: "")?.groupValues?.get(1)
                ?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolve(candidate: String, baseUrl: String): String? {
        val trimmed = candidate.trim().trimEnd(',', ';', ')', ']')
        if (trimmed.isBlank()) return null
        val lower = trimmed.lowercase()
        if (lower.startsWith("data:") || lower.startsWith("javascript:") || lower.startsWith("blob:")) return null
        return try {
            val resolved = URI(baseUrl).resolve(trimmed)
            val scheme = resolved.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") null else resolved.toString()
        } catch (_: Exception) {
            null
        }
    }
}
