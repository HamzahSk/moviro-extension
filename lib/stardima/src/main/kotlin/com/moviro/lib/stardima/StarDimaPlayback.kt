@file:Suppress("DEPRECATION", "DEPRECATION_ERROR", "NewApi")

package com.moviro.lib.stardima

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class StarDimaPlayback(private val mainUrlProvider: () -> String, private val nameProvider: () -> String) {
    private val mainUrl get() = mainUrlProvider()
    private val name get() = nameProvider()

    private val desktopUa =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val hwUrl = "https://hyperwatching.com"

    fun hdrs(referer: String = "$mainUrl/") = mapOf(
        "User-Agent"      to desktopUa,
        "Accept-Language" to "ar,en-US;q=0.9,en;q=0.8",
        "Referer"         to referer,
        "Accept"          to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    private fun isImageAsset(url: String) =
        url.contains(".svg", true) || url.contains(".png", true) ||
            url.contains(".jpg", true) || url.contains(".jpeg", true) || url.contains(".webp", true)

    private fun isPlayableCandidate(url: String): Boolean {
        if (!url.startsWith("http")) return false
        if (isImageAsset(url)) return false
        // Only accept direct media files as raw fallback candidates.
        if (url.contains(".m3u8", true) || url.contains(".mp4", true)) return true
        return false
    }

    private fun isSafeFallbackUrl(url: String): Boolean {
        return isPlayableCandidate(url) || isExtractorHost(url) || isLikelyEmbedUrl(url)
    }

    private fun isExtractorHost(url: String): Boolean {
        if (!url.startsWith("http")) return false
        return Regex(
            """https?://(?:www\.)?(?:lulustream|uqload|krakenfiles|streamhg|earnvids|goodstream|darkibox|streamwish|vidhide|filelions|doodstream|streamtape|mixdrop|upstream|voe|strema\.top)[^/\s]*""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(url)
    }

    private fun isLikelyEmbedUrl(url: String): Boolean {
        if (!url.startsWith("http")) return false
        if (isImageAsset(url)) return false
        val lowered = url.lowercase()
        // Keep this narrow: allow common embed/player URL shapes used by supported extractors.
        return lowered.contains("/embed/") ||
            lowered.contains("/e/") ||
            lowered.contains("player") ||
            lowered.contains("/watch/")
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        var found = false

        // --- Case 1: hyperwatching.com iframe URL (most common from episodes)
        if (data.contains("hyperwatching.com/iframe/")) {
            found = tryHyperwatching(data, subtitleCallback, callback)
            if (found) return true
        }

        // --- Case 2: stardima.com play page — extract and route
        if (!found && data.startsWith(mainUrl)) {
            try {
                val resp = app.get(data, headers = hdrs())
                val doc  = resp.document
                val html = resp.text

                // iframes on the play page
                for (iframe in doc.select("iframe[src]")) {
                    val src = iframe.attr("abs:src").trim()
                    if (src.isBlank() || !src.startsWith("http") || src == data) continue
                    if (src.contains("hyperwatching.com/iframe/")) {
                        if (tryHyperwatching(src, subtitleCallback, callback)) { found = true; break }
                    } else {
                        if (loadExtractor(src, data, subtitleCallback, callback)) { found = true; break }
                    }
                }

                // data-url watch buttons
                if (!found) {
                    for (el in doc.select("[data-url]")) {
                        val wu = el.attr("data-url").trim()
                        if (!wu.startsWith("http")) continue
                        if (wu.contains("hyperwatching.com/iframe/")) {
                            if (tryHyperwatching(wu, subtitleCallback, callback)) { found = true; break }
                        } else {
                            if (loadExtractor(wu, data, subtitleCallback, callback)) { found = true; break }
                        }
                    }
                }

                // regex fallback on raw HTML
                if (!found) found = tryExtractStreams(html, data, callback)

            } catch (t: Throwable) {

            }
        }

        // --- Case 3: direct extractor for any other URL
        if (!found) {
            try {
                if (loadExtractor(data, mainUrl, subtitleCallback, callback)) found = true
            } catch (_: Throwable) {}
        }

        if (!found) {

        }
        return found
    }

    // ─── Hyperwatching API ────────────────────────────────────────────────────

    /**
     * Full hyperwatching.com extraction flow:
     * 1. GET iframe page → extract CSRF token + server link IDs
     * 2. POST /api/videos/{id}/link with each server_link_id
     * 3. Get watch_url from response → pass to loadExtractor
     */

    private suspend fun tryHyperwatching(
        iframeUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            // Normalize: add user_id=0&subscriptionActive=false if not present
            val normalizedUrl = if (iframeUrl.contains("?")) iframeUrl
                                else "$iframeUrl?user_id=0&subscriptionActive=false"

            val videoId = iframeUrl
                .substringAfter("/iframe/")
                .substringBefore("?")
                .trim()

            if (videoId.isBlank()) return false

            // Step 1: fetch iframe page
            val iframeResp = app.get(
                normalizedUrl,
                headers = mapOf(
                    "User-Agent"      to desktopUa,
                    "Referer"         to "$mainUrl/",
                    "Accept-Language" to "ar,en-US;q=0.9,en;q=0.8"
                ),
                allowRedirects = true
            )
            val iframeDoc  = iframeResp.document
            val iframeHtml = iframeResp.text

            var found = false
            val serverNameById = mutableMapOf<String, String>()

            // Fast path: many pages expose the final embed URL directly (lulustream/uqload/etc).
            // Try known extractors immediately before API dance.
            val providerCandidates = mutableSetOf<String>()
            val providerUrlRegex = Regex(
                """https?://[^\s"'<\\]+""",
                RegexOption.IGNORE_CASE
            )
            for (m in providerUrlRegex.findAll(iframeHtml)) {
                val providerUrl = m.value.trim()
                if (isImageAsset(providerUrl)) continue
                if (isSafeFallbackUrl(providerUrl)) providerCandidates.add(providerUrl)
                if (providerUrl.startsWith("http") &&
                    (isExtractorHost(providerUrl) || isLikelyEmbedUrl(providerUrl)) &&
                    loadExtractor(providerUrl, normalizedUrl, subtitleCallback, callback)
                ) found = true
            }
            // Some pages hardcode the default embed directly in startPlayback().
            val launchIframeRegex = Regex("""launchIframe\(\s*["'](https?://[^"']+)["']\s*\)""")
            for (m in launchIframeRegex.findAll(iframeHtml)) {
                val embeddedUrl = m.groupValues[1].trim()
                if (isSafeFallbackUrl(embeddedUrl)) providerCandidates.add(embeddedUrl)
                if (embeddedUrl.startsWith("http") &&
                    (isExtractorHost(embeddedUrl) || isLikelyEmbedUrl(embeddedUrl)) &&
                    loadExtractor(embeddedUrl, normalizedUrl, subtitleCallback, callback)
                ) found = true
            }

            // Extract CSRF token: <meta name="csrf-token" content="...">
            var csrfToken = iframeDoc
                .selectFirst("meta[name='csrf-token'], meta[name=csrf-token]")
                ?.attr("content")?.trim() ?: ""

            // Fallback: look in response headers Set-Cookie or X-CSRF-Token
            if (csrfToken.isBlank()) {
                csrfToken = iframeResp.headers["X-CSRF-TOKEN"] ?: ""
            }

            // Fallback: find in JS
            if (csrfToken.isBlank()) {
                val csrfRegex = Regex("""csrf[_\-]?token['"]\s*[:=,]\s*['"]([A-Za-z0-9+/=_\-]{10,})""", RegexOption.IGNORE_CASE)
                csrfToken = csrfRegex.find(iframeHtml)?.groupValues?.get(1) ?: ""
            }

            // Extract all server link IDs from the page
            // Pattern 1: data-link-id="535176"
            val serverIds = mutableSetOf<String>()
            for (el in iframeDoc.select("[data-link-id], [data-server-id], [data-id][data-source]")) {
                val sid = (el.attr("data-link-id").ifBlank { null }
                    ?: el.attr("data-server-id").ifBlank { null }
                    ?: el.attr("data-id").ifBlank { null })?.trim()
                if (!sid.isNullOrBlank()) serverIds.add(sid)
            }

            // Pattern 2: server_link_id in JS
            val serverIdRegex = Regex("""server[_\-]?link[_\-]?id['"]\s*[:=]\s*['"]?(\d+)""", RegexOption.IGNORE_CASE)
            for (m in serverIdRegex.findAll(iframeHtml)) {
                serverIds.add(m.groupValues[1])
            }

            // Pattern 2b: JS config.servers IDs, e.g. { id: "319472", name: "Uqload" }
            val configServerIdRegex = Regex("""\bid\s*:\s*["'](\d{3,10})["']""")
            for (m in configServerIdRegex.findAll(iframeHtml)) {
                serverIds.add(m.groupValues[1])
            }
            val configServerRegex = Regex("""\{\s*id\s*:\s*["'](\d{3,10})["']\s*,\s*name\s*:\s*["']([^"']+)["']""")
            for (m in configServerRegex.findAll(iframeHtml)) {
                val sid = m.groupValues[1]
                val sname = m.groupValues[2].trim()
                if (sid.isNotBlank() && sname.isNotBlank()) serverNameById[sid] = sname
            }

            // Pattern 3: look for buttons/divs with link IDs (common pattern: <li data-id="535176">)
            for (el in iframeDoc.select("li[data-id], div[data-id], button[data-id], a[data-id]")) {
                val sid = el.attr("data-id").trim()
                if (sid.matches(Regex("\\d{3,10}"))) serverIds.add(sid)
            }

            // If no server IDs found, try a generic first request without server_link_id.
            // Do not return early; providerCandidates fallback is handled below.
            if (serverIds.isEmpty()) {
                // Some versions of hyperwatching return the link directly
                found = tryHyperwatchingPost(
                    videoId, null, csrfToken, normalizedUrl, null, subtitleCallback, callback
                ) || found

                // Last-resort: try loadExtractor on the iframe URL directly
                if (!found && loadExtractor(normalizedUrl, mainUrl, subtitleCallback, callback)) found = true
            }
            else {
                // Try each server ID and keep all successful sources (don't stop on first success).
                for (sid in serverIds) {
                    val sidFound = tryHyperwatchingPost(
                        videoId, sid, csrfToken, normalizedUrl, serverNameById[sid], subtitleCallback, callback
                    )
                    if (sidFound) found = true
                }
            }

            // If still nothing, try loadExtractor on the iframe
            if (!found) {
                found = loadExtractor(normalizedUrl, mainUrl, subtitleCallback, callback)
            }

            // Final fallback: expose embedded provider links so user never gets "No links found".
            if (!found && providerCandidates.isNotEmpty()) {
                for (u in providerCandidates.take(5)) {
                    if (!isSafeFallbackUrl(u)) continue
                    val type = if (u.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    callback(newExtractorLink(name, "$name Server", u, type) {
                        this.referer = normalizedUrl
                        this.quality = Qualities.Unknown.value
                        this.headers = mapOf(
                            "User-Agent" to desktopUa,
                            "Referer" to normalizedUrl
                        )
                    })
                }
                found = true
            }

            found
        } catch (t: Throwable) {

            false
        }
    }

    /**
     * POST to /api/videos/{videoId}/link with a server_link_id.
     * Returns true if a playable URL was found and dispatched.
     */

    private suspend fun tryHyperwatchingPost(
        videoId: String,
        serverLinkId: String?,
        csrfToken: String,
        referer: String,
        serverName: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val body = if (serverLinkId != null)
                "{\"server_link_id\":\"$serverLinkId\"}"
            else "{}"

            val reqHeaders = mutableMapOf(
                "User-Agent"   to desktopUa,
                "Referer"      to referer,
                "Origin"       to hwUrl,
                "Content-Type" to "application/json",
                "Accept"       to "*/*"
            )
            if (csrfToken.isNotBlank()) {
                reqHeaders["X-CSRF-TOKEN"] = csrfToken
                reqHeaders["x-csrf-token"] = csrfToken
            }

            // Send JSON body with proper Content-Type: application/json
            val jsonMediaType = "application/json".toMediaType()
            val resp = app.post(
                "$hwUrl/api/videos/$videoId/link",
                headers     = reqHeaders,
                requestBody = body.toRequestBody(jsonMediaType)
            )

            val json = org.json.JSONObject(resp.text)
            val success = json.optBoolean("success", false) ||
                json.optString("status").equals("completed", ignoreCase = true)
            val watchUrl = json.optString("watch_url", "").trim()

            if (!success || watchUrl.isBlank()) return false

            val sourceLabel = serverName?.ifBlank { null } ?: "Server"

            val candidates = linkedSetOf<String>()
            fun addCandidate(url: String?) {
                val clean = url?.trim().orEmpty()
                if (isPlayableCandidate(clean) || isExtractorHost(clean)) candidates.add(clean)
            }
            fun addDecodedParams(url: String) {
                val query = url.substringAfter("?", "")
                if (query.isBlank()) return
                for (part in query.split("&")) {
                    val valueEnc = part.substringAfter("=", "")
                    if (valueEnc.isBlank()) continue
                    val decoded = runCatching { java.net.URLDecoder.decode(valueEnc, "UTF-8") }.getOrNull()
                    addCandidate(decoded)
                }
            }

            addCandidate(watchUrl)
            addDecodedParams(watchUrl)

            // Some watch URLs wrap the real host inside query params (e.g. strema.top/?id=<lulustream-url>)
            for (u in candidates.toList()) {
                if (isExtractorHost(u)) {
                    if (loadExtractor(u, watchUrl, subtitleCallback, callback)) return true
                    if (loadExtractor(u, referer, subtitleCallback, callback)) return true
                    if (loadExtractor(u, mainUrl, subtitleCallback, callback)) return true
                }
            }

            // Try Hyperwatching secure extraction flow (same as website player):
            // /api/secure/token -> /api/secure/extract
            try {
                val tokenResp = app.post(
                    "$hwUrl/api/secure/token",
                    headers = reqHeaders + mapOf("X-Requested-With" to "XMLHttpRequest"),
                    requestBody = org.json.JSONObject().put("url", watchUrl)
                        .toString().toRequestBody(jsonMediaType)
                )
                val token = org.json.JSONObject(tokenResp.text).optString("token", "").trim()
                if (token.isNotBlank()) {
                    val extractResp = app.post(
                        "$hwUrl/api/secure/extract",
                        headers = reqHeaders + mapOf("X-Requested-With" to "XMLHttpRequest"),
                        requestBody = org.json.JSONObject().put("token", token)
                            .toString().toRequestBody(jsonMediaType)
                    )
                    val extJson = org.json.JSONObject(extractResp.text)
                    val extData = extJson.optJSONObject("data")
                    val directFile = extData?.optString("file", "")?.trim().orEmpty()
                    if (directFile.startsWith("http")) {
                        if (directFile.contains(".m3u8")) {
                            M3u8Helper.generateM3u8(name, directFile, watchUrl).forEach { callback(it) }
                        } else {
                            callback(ExtractorLink(name, "$name $sourceLabel", directFile, watchUrl, Qualities.Unknown.value, false))
                        }
                        return true
                    }
                }
            } catch (t: Throwable) {

            }

            // Direct fetch of the watch URL for m3u8/mp4 inside
            val watchResp = try {
                app.get(watchUrl, headers = mapOf(
                    "User-Agent" to desktopUa,
                    "Referer"    to referer
                ))
            } catch (t: Throwable) {

                null
            }
            val watchHtml = watchResp?.text.orEmpty()
            val watchDoc  = watchResp?.document

            // video/source tags
            for (el in watchDoc?.select("video[src], source[src]").orEmpty()) {
                val src = el.attr("abs:src").trim()
                if (!src.startsWith("http")) continue
                if (src.contains(".m3u8")) {
                    M3u8Helper.generateM3u8(name, src, watchUrl).forEach { callback(it) }
                    return true
                } else if (src.contains(".mp4")) {
                    callback(ExtractorLink(name, "$name $sourceLabel", src, watchUrl, Qualities.Unknown.value, false))
                    return true
                }
            }

            // regex on HTML
            if (watchHtml.isNotBlank() && tryExtractStreams(watchHtml, watchUrl, callback)) return true

            // Harvest provider URLs from HTML and retry extractor.
            if (watchHtml.isNotBlank()) {
                val providerRegex = Regex(
                    """https?://(?:www\.)?(?:lulustream|uqload|krakenfiles|streamhg|earnvids|goodstream|darkibox|strema\.top)[^\s"'<\\]+""",
                    RegexOption.IGNORE_CASE
                )
                for (m in providerRegex.findAll(watchHtml)) {
                    addCandidate(m.value)
                    addDecodedParams(m.value)
                }
                for (u in candidates.toList()) {
                    if (!isExtractorHost(u)) continue
                    if (loadExtractor(u, watchUrl, subtitleCallback, callback)) return true
                    if (loadExtractor(u, referer, subtitleCallback, callback)) return true
                }
            }

            // Nested iframes
            for (iframe in watchDoc?.select("iframe[src]").orEmpty()) {
                val iSrc = iframe.attr("abs:src").trim()
                if (iSrc.isBlank() || !iSrc.startsWith("http")) continue
                if (loadExtractor(iSrc, watchUrl, subtitleCallback, callback)) return true
                try {
                    val iResp = app.get(iSrc, headers = mapOf("User-Agent" to desktopUa, "Referer" to watchUrl))
                    if (tryExtractStreams(iResp.text, iSrc, callback)) return true
                } catch (_: Throwable) {}
            }

            // FINAL FALLBACK: emit candidates as raw links so user never gets "No Links Found".
            if (candidates.isNotEmpty()) {

                for (u in candidates.take(5)) {
                    if (!isSafeFallbackUrl(u)) continue
                    val type = if (u.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    callback(newExtractorLink(name, "$name $sourceLabel", u, type) {
                        this.referer = watchUrl
                        this.quality = Qualities.Unknown.value
                        this.headers = mapOf(
                            "User-Agent" to desktopUa,
                            "Referer" to watchUrl
                        )
                    })
                }
                return true
            }

            // Avoid emitting wrapper/non-playable URLs that can freeze or crash some players.
            false
        } catch (t: Throwable) {

            false
        }
    }

    // ─── Stream regex helper ──────────────────────────────────────────────────

    private fun tryExtractStreams(
        html: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false

        // Pattern 1: bare m3u8/mp4 URLs
        val urlRegex = Regex("""https?://[^\s"'\\]+\.(?:mp4|m3u8)(?:\?[^\s"'\\]*)?""")
        for (m in urlRegex.findAll(html)) {
            val src    = m.value
            val isHls  = src.contains(".m3u8")
            callback(ExtractorLink(name, if (isHls) "$name HLS" else "$name MP4",
                src, referer, Qualities.Unknown.value, isHls))
            found = true
        }

        // Pattern 2: JSON key-value
        if (!found) {
            val jsonRegex = Regex(
                """["'](file|url|src|stream|link|source|hls|video)["']\s*:\s*["'](https?://[^"\']+\.(?:mp4|m3u8)[^"\']*)["']""",
                RegexOption.IGNORE_CASE
            )
            for (m in jsonRegex.findAll(html)) {
                val src = m.groupValues[2].trim()
                if (src.isBlank()) continue
                val isHls = src.contains(".m3u8")
                callback(ExtractorLink(name, "$name Stream", src, referer, Qualities.Unknown.value, isHls))
                found = true
            }
        }

        return found
    }

}
