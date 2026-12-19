package com.moviro.lib.castextractor

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.getPacked
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.moviro.lib.multimovies.MMFilemoon
import com.moviro.lib.multimovies.MMNet
import com.moviro.lib.p2pextractor.P2PResolver
import com.moviro.lib.videonode.EmbedKind
import com.moviro.lib.videonode.VideoNodeApi
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * LK21 **CAST** player (the HD server, Chromecast-capable on the site).
 *
 * Chain:
 * ```
 * <videonode>/iframe3/cast/<id>
 *   POST <videonode>/api.php {host=cast, id=<id>}   ->  { embedUrl }
 * ```
 * Unlike P2P, the cast embed is a JavaScript player page: it runs a
 * proof-of-work style challenge in the browser and only then requests a
 * signed `master.m3u8`. There is no static verify endpoint to replay, so
 * resolution tries, in order:
 *
 * 1. playcdn embed (some titles route cast through playcdn) — the P2P chain;
 * 2. direct HLS embed URL;
 * 3. Byse-family players (`<host>/e/<code>`, e.g. the current HD cast
 *    embeds on mfw09.org): a pure-HTTP replay of the player's own protocol
 *    — access challenge → ECDSA attest → proof-of-work captcha → sealed
 *    AES-GCM playback — delegated to the shared implementation in
 *    `lib/multimovies` ([MMFilemoon]). Playback is gated on
 *    `X-Embed-Origin` naming the parent player host (videonode), which the
 *    embed frames are served for. Verified live end-to-end (the Chromium
 *    probe solves the same handshake and fetches the signed master).
 * 4. deep scan of the embed page (and its packed scripts) for JW/JSON stream
 *    URLs, plus replay of the player API the page itself calls
 *    (`POST <api>.php?id=<id>` with form `r=<referer>`, `d=<embed host>`);
 *    this covers the older JW-style (SD) cast embeds;
 * 5. WebView sniffing — open the embed in a WebView, let the page solve its
 *    challenge and start playback muted, and capture the signed master
 *    playlist request together with the exact headers it was made with
 *    (the same approach as the Vidara extractor in `lib/nekopoi`).
 *
 * Every emitted link keeps the referer/headers its source was fetched with.
 */
object CastResolver {
    private val CAST_STREAM_REGEX = Regex("""(?i)\.(m3u8|mp4)(\?|$)""")

    suspend fun resolve(
        playerUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val embedUrl = VideoNodeApi.fetchEmbedUrl(playerUrl) ?: return false
        return resolveEmbed(embedUrl, playerUrl, callback)
    }

    suspend fun resolveEmbed(
        embedUrl: String,
        playerUrl: String,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val refHost = VideoNodeApi.parseRef(playerUrl)?.host
        return when (VideoNodeApi.classifyEmbed(embedUrl, refHost)) {
            EmbedKind.PLAYCDN -> P2PResolver.resolveEmbed(embedUrl, "Cast", callback)
            EmbedKind.DIRECT_HLS -> {
                val referer = "${VideoNodeApi.originOf(embedUrl) ?: "https://videonode.de"}/"
                VideoNodeApi.emitHlsLinks(
                    sourceName = "Cast",
                    namePrefix = "Cast",
                    fileUrl = embedUrl,
                    referer = referer,
                    headers = mapOf(
                        "Referer" to referer,
                        "User-Agent" to VideoNodeApi.USER_AGENT,
                    ),
                    callback = callback,
                )
            }
            EmbedKind.HYDRAX_ABYSS, EmbedKind.UNKNOWN -> false
            EmbedKind.SPA -> resolveSpaEmbed(embedUrl, playerUrl, callback)
        }
    }

    private suspend fun resolveSpaEmbed(
        embedUrl: String,
        playerUrl: String,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        // Layer 3: Byse-family handshake over pure HTTP (no page fetch, no
        // WebView). Gated on the `/e/<code>` embed shape so JW-style embeds
        // skip straight to the scan layers below.
        CastPageScan.byseCodeFromEmbed(embedUrl)?.let { code ->
            if (resolveViaByse(embedUrl, playerUrl, code, callback)) return true
        }

        val embedOrigin = VideoNodeApi.originOf(embedUrl) ?: return false
        val headers = mapOf(
            "User-Agent" to VideoNodeApi.USER_AGENT,
            "Referer" to playerUrl,
        )
        val html = try {
            app.get(embedUrl, headers = headers).text
        } catch (_: Exception) {
            null
        }

        if (!html.isNullOrBlank()) {
            // Layer 4a: sources already present in the page / packed scripts.
            val texts = listOfNotNull(
                html,
                runCatching { getPacked(html) }.getOrNull()?.takeIf { it != html },
            )
            for (candidate in texts.flatMap { CastPageScan.extractStreamUrls(it, embedUrl) }.distinct().take(3)) {
                val found = VideoNodeApi.emitHlsLinks(
                    sourceName = "Cast",
                    namePrefix = "Cast",
                    fileUrl = candidate,
                    referer = "$embedOrigin/",
                    headers = mapOf(
                        "Referer" to embedUrl,
                        "User-Agent" to VideoNodeApi.USER_AGENT,
                    ),
                    callback = callback,
                )
                if (found) return true
            }

            // Layer 4b: replay the player API the page calls itself.
            if (resolveViaPlayerApi(html, embedUrl, playerUrl, embedOrigin, callback)) return true
        }

        // Layer 5: WebView sniffing (page solves its own JS challenge).
        return resolveViaWebView(embedUrl, playerUrl, callback)
    }

    /**
     * Byse-family handshake ([MMFilemoon]): challenge → ECDSA attest →
     * proof-of-work captcha → sealed playback. Playback is gated on
     * `X-Embed-Origin` naming the parent player host (the videonode host
     * serving the iframe), because that is the embedder these frames are
     * served for; naming the embed host itself is rejected.
     */
    private suspend fun resolveViaByse(
        embedUrl: String,
        playerUrl: String,
        code: String,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val embedOriginHost = VideoNodeApi.hostOf(playerUrl) ?: "videonode.de"
        val collected = mutableListOf<ExtractorLink>()
        val ok = try {
            MMFilemoon.resolve(embedUrl, code, "Cast", embedOriginHost) { collected += it }
        } catch (_: Exception) {
            false
        }
        if (!ok || collected.isEmpty()) return false

        // The signed CDN URL is bound to the playback session's User-Agent
        // (MMNet.UA): fetched with any other UA the CDN answers 404, while
        // the session UA returns the master playlist and segments (verified
        // live). Emit the links with that UA and the embed referer so the
        // player requests the stream exactly like the minting session did.
        val linkHeaders = mapOf(
            "Referer" to embedUrl,
            "User-Agent" to MMNet.UA,
        )
        for (link in collected) {
            callback(
                newExtractorLink(
                    source = "Cast",
                    name = link.name.replace(" Filemoon", ""),
                    url = link.url,
                    type = link.type,
                ) {
                    this.referer = embedUrl
                    this.headers = link.headers + linkHeaders
                    this.quality = getQualityFromName(link.name)
                }
            )
        }
        return true
    }

    private suspend fun resolveViaPlayerApi(
        html: String,
        embedUrl: String,
        playerUrl: String,
        embedOrigin: String,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val videoId = CastPageScan.videoIdFromEmbed(embedUrl) ?: return false
        val embedHost = VideoNodeApi.hostOf(embedUrl) ?: return false

        // The api path is usually named by the player's init script; fetch a
        // few same-origin scripts (init/player first) and scan them too.
        val scriptTexts = mutableListOf<String>()
        val scriptUrls = CastPageScan.extractScriptSrcs(html)
            .mapNotNull { src ->
                try {
                    URI(src).let { if (it.isAbsolute) src else java.net.URI(embedUrl).resolve(it).toString() }
                } catch (_: Exception) {
                    null
                }
            }
            .filter { VideoNodeApi.originOf(it) == embedOrigin }
            .sortedByDescending { it.contains("init", ignoreCase = true) || it.contains("player", ignoreCase = true) }
            .take(3)
        for (scriptUrl in scriptUrls) {
            val scriptText = try {
                app.get(
                    scriptUrl,
                    headers = mapOf(
                        "User-Agent" to VideoNodeApi.USER_AGENT,
                        "Referer" to embedUrl,
                    ),
                ).text
            } catch (_: Exception) {
                null
            }
            if (!scriptText.isNullOrBlank()) scriptTexts.add(scriptText)
        }

        val apiPaths = (CastPageScan.extractApiPaths(html) + scriptTexts.flatMap { CastPageScan.extractApiPaths(it) })
            .distinct()
            .take(3)
        for (apiPath in apiPaths) {
            val streamUrl = fetchPlayerApiStream(apiPath, embedOrigin, embedUrl, playerUrl, embedHost, videoId)
                ?: continue
            val found = VideoNodeApi.emitHlsLinks(
                sourceName = "Cast",
                namePrefix = "Cast",
                fileUrl = streamUrl,
                referer = "$embedOrigin/",
                headers = mapOf(
                    "Referer" to embedUrl,
                    "User-Agent" to VideoNodeApi.USER_AGENT,
                ),
                callback = callback,
            )
            if (found) return true
        }
        return false
    }

    private suspend fun fetchPlayerApiStream(
        apiPath: String,
        embedOrigin: String,
        embedUrl: String,
        playerUrl: String,
        embedHost: String,
        videoId: String,
    ): String? {
        val path = apiPath.trim().removePrefix("./")
        val apiUrl = buildString {
            append(embedOrigin)
            append('/')
            append(path.trimStart('/'))
            if (!path.contains('?')) append("?id=$videoId")
        }
        val text = try {
            app.post(
                apiUrl,
                headers = mapOf(
                    "User-Agent" to VideoNodeApi.USER_AGENT,
                    "Referer" to embedUrl,
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "X-Requested-With" to "XMLHttpRequest",
                ),
                data = mapOf("r" to playerUrl, "d" to embedHost),
            ).text
        } catch (_: Exception) {
            return null
        }
        if (text.isBlank()) return null

        // {file} / {sources:[{file}]} / [{file}] shapes, then a raw scan.
        try {
            val json = JSONObject(text)
            json.optString("file").takeIf { it.isNotBlank() }?.let { return it.replace("\\/", "/") }
            val sources = json.optJSONArray("sources")
            if (sources != null) {
                for (i in 0 until sources.length()) {
                    val file = sources.optJSONObject(i)?.optString("file").orEmpty()
                    if (file.isNotBlank()) return file.replace("\\/", "/")
                }
            }
        } catch (_: Exception) {
            try {
                val array = JSONArray(text)
                for (i in 0 until array.length()) {
                    val file = array.optJSONObject(i)?.optString("file").orEmpty()
                    if (file.isNotBlank()) return file.replace("\\/", "/")
                }
            } catch (_: Exception) {
                // fall through to raw scan
            }
        }
        return CastPageScan.extractStreamUrls(text, embedUrl).firstOrNull()
    }

    private suspend fun resolveViaWebView(
        embedUrl: String,
        playerUrl: String,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val request = try {
            WebViewResolver(
                interceptUrl = CAST_STREAM_REGEX,
                additionalUrls = emptyList(),
                userAgent = null,
                useOkhttp = false,
                script = CAST_AUTOPLAY_JS,
                scriptCallback = { _ -> },
                timeout = 60_000L,
            ).resolveUsingWebView(
                url = embedUrl,
                referer = VideoNodeApi.originOf(playerUrl)?.plus("/") ?: "https://videonode.de/",
                headers = emptyMap(),
                method = "GET",
            ) { _ -> false }.first
        } catch (_: Exception) {
            null
        } ?: return false

        val streamUrl = request.url.toString()
        val linkHeaders = mutableMapOf<String, String>()
        (request.header("User-Agent") ?: WebViewResolver.webViewUserAgent)?.let { linkHeaders["User-Agent"] = it }
        request.header("Origin")?.let { linkHeaders["Origin"] = it }
        val linkReferer = request.header("Referer") ?: embedUrl
        linkHeaders["Referer"] = linkReferer

        return when {
            streamUrl.contains(".mp4", ignoreCase = true) -> {
                callback(
                    newExtractorLink("Cast", "Cast", streamUrl, type = ExtractorLinkType.VIDEO) {
                        this.referer = linkReferer
                        this.headers = linkHeaders
                        this.quality = getQualityFromName(streamUrl)
                    }
                )
                true
            }
            streamUrl.contains(".m3u8", ignoreCase = true) -> VideoNodeApi.emitHlsLinks(
                sourceName = "Cast",
                namePrefix = "Cast",
                fileUrl = streamUrl,
                referer = linkReferer,
                headers = linkHeaders,
                callback = callback,
            )
            else -> false
        }
    }
}

// Starts the player muted (or presses its play icon / centre) once a second
// until playback begins, giving the page time to solve its JS challenge and
// request the signed playlist. Mirrors the manual centre-click capture used
// by headless-browser LK21 tooling.
private const val CAST_AUTOPLAY_JS = """
    (function () {
        function tick() {
            try {
                if (window.jwplayer) {
                    var p = window.jwplayer();
                    if (p && p.getState && p.getState() !== 'playing') { p.setMute && p.setMute(true); p.play && p.play(); }
                }
            } catch (e) {}
            try {
                var v = document.querySelector('video');
                if (v && v.paused) { v.muted = true; v.play && v.play(); }
            } catch (e) {}
            var clicks = window.__csCastClicks || 0;
            var icon = document.querySelector('.jw-display-icon-container, .jw-icon-display, .vjs-big-play-button');
            if (icon && clicks < 4) { window.__csCastClicks = clicks + 1; icon.click(); return; }
            if (clicks < 4) {
                try {
                    var el = document.elementFromPoint(window.innerWidth / 2, window.innerHeight / 2);
                    if (el && el.click) { el.click(); window.__csCastClicks = clicks + 1; }
                } catch (e) {}
            }
        }
        if (!window.__csCast) { window.__csCast = true; setInterval(tick, 1000); }
        tick();
        var st = '';
        try { st = window.jwplayer && window.jwplayer().getState ? window.jwplayer().getState() : 'no-jw'; } catch (e) { st = 'jw-error'; }
        return 'ready=' + document.readyState + ' jw=' + st;
    })();
"""
