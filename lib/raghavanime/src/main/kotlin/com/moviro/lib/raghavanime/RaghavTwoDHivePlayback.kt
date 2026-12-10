package com.moviro.lib.raghavanime

import com.moviro.lib.megaplay.MegaPlayHelper
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.JsonNode
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.newSubtitleFile
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CancellationException





class RaghavTwoDHivePlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    val mapper = ObjectMapper()

    suspend fun quickGet(url: String, referer: String? = null): String {
        val headers = mutableMapOf("User-Agent" to userAgent)
        headers["Referer"] = referer ?: "$mainUrl/"
        return app.get(url = url, headers = headers).text
    }

    fun decodeAstro(node: JsonNode): JsonNode {
        if (node.isArray && node.size() == 2 && node.get(0).isNumber) {
            return decodeAstro(node.get(1))
        }
        if (node.isArray) {
            val arrayNode = mapper.createArrayNode()
            node.forEach { arrayNode.add(decodeAstro(it)) }
            return arrayNode
        }
        if (node.isObject) {
            val objectNode = mapper.createObjectNode()
            node.fields().forEach { (key, value) ->
                objectNode.set<JsonNode>(key, decodeAstro(value))
            }
            return objectNode
        }
        return node
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = coroutineScope {
        val parts = data.split("|")
        if (parts.size < 2) return@coroutineScope false
        val epUrl = parts[0]
        val type = parts[1]

        val html = quickGet(epUrl)
        val soup = Jsoup.parse(html)

        val island = soup.select("astro-island").firstOrNull {
            val cu = it.attr("component-url")
            cu.contains("EpisodePlayer", ignoreCase = true) || cu.contains("MultiServerPlayer", ignoreCase = true)
        }
        val propsStr = island?.attr("props")?.takeIf { it.isNotEmpty() }
        val decoded = if (propsStr != null) decodeAstro(mapper.readTree(propsStr)) else null

        val malId = decoded?.get("animeIdOrName")?.let { node ->
            if (node.isNumber) node.asInt() else node.asText().toIntOrNull()
        } ?: epUrl.substringAfter("anime=").substringBefore("&").toIntOrNull()

        val epNum = decoded?.get("epNum")?.asInt()
            ?: epUrl.substringAfter("ep_num=").substringBefore("&").toIntOrNull()
            ?: 1

        if (malId == null) return@coroutineScope false

        val results = mutableListOf<Deferred<Boolean>>()

        results.add(async {
            try {
                resolveMegaPlay(malId, epNum, type, epUrl, subtitleCallback, callback)
            } catch (e: Exception) {
                false
            }
        })

        results.add(async {
            try {
                resolveBabaStream(malId, epNum, type, epUrl, callback)
            } catch (e: Exception) {
                false
            }
        })

        results.awaitAll().any { it }
    }

    suspend fun resolveMegaPlay(
        malId: Int, epNum: Int, type: String, epUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val playerUrl = "https://megaplay.buzz/stream/mal/$malId/$epNum/$type"
        val stream = MegaPlayHelper.resolveStream(playerUrl, epUrl, "2DHive")
        if (stream == null) {
            return false
        }

        val label = if (type == "dub") "MegaPlay Dub" else "MegaPlay Sub"
        return MegaPlayHelper.emitLinks(
            "2DHive", label, stream.m3u8, "https://megaplay.buzz/",
            stream.subtitles, subtitleCallback, callback, audioType = type
        )
    }

    val babaSolverScript = """
(function () {
    if (window.__babaShell) return;
    window.__babaShell = 1;

    var tries = 0;
    function poll() {
        var t = "";
        try { t = document.title || ""; } catch (e) {}
        if (t === "video.mp4") { rebuild(); return; }
        if (t === "Just a moment...") return;
        if (tries++ < 300) setTimeout(poll, 10);
    }

    function rebuild() {
        document.open();
        document.write(
            '<!doctype html><html><head><meta charset="utf-8"><title>baba</title>' +
            '<script src="https://cdn.jsdelivr.net/npm/cap-widget@0.1.57"><\/script>' +
            '</head><body><script>(' + driver.toString() + ')();<\/script></body></html>'
        );
        document.close();
    }

    function driver() {
        function b64d(s) {
            var b = atob(s), u = new Uint8Array(b.length);
            for (var i = 0; i < b.length; i++) u[i] = b.charCodeAt(i);
            return u;
        }
        function b64e(u) {
            var s = "";
            for (var i = 0; i < u.length; i++) s += String.fromCharCode(u[i]);
            return btoa(s);
        }
        var keyPromise = null;
        function key() {
            if (!keyPromise) {
                keyPromise = crypto.subtle.importKey(
                    "raw", b64d(CFG.pk), { name: "AES-GCM" }, false, ["encrypt", "decrypt"]
                );
            }
            return keyPromise;
        }
        async function seal(str) {
            var iv = crypto.getRandomValues(new Uint8Array(12));
            var ct = await crypto.subtle.encrypt(
                { name: "AES-GCM", iv: iv }, await key(), new TextEncoder().encode(str)
            );
            var out = new Uint8Array(iv.length + ct.byteLength);
            out.set(iv, 0);
            out.set(new Uint8Array(ct), iv.length);
            return b64e(out);
        }
        async function open(b64) {
            var d = b64d(b64), iv = d.slice(0, 12), ct = d.slice(12);
            var pt = await crypto.subtle.decrypt({ name: "AES-GCM", iv: iv }, await key(), ct);
            return new TextDecoder().decode(pt);
        }
        async function call(route, payload) {
            var body = { s: CFG.sid, d: await seal(JSON.stringify(payload)) };
            var r = await fetch(route, {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify(body)
            });
            if (!r.ok) throw new Error("http " + r.status + " on " + route);
            return JSON.parse(await open((await r.json()).d));
        }

        var attempts = 0;
        async function run() {
            var html = await (await fetch(location.href, { credentials: "same-origin" })).text();
            var m = html.match(/var CFG = (\{[^;]+\});/);
            if (!m) throw new Error("page config missing");
            window.CFG = JSON.parse(m[1]);

            var r = await call("/api/resolve", { ts: Date.now() });

            if (r.t === "error" && r.m === "verify") {
                if (!window.Cap) throw new Error("cap widget missing");
                var solved = await new window.Cap({ apiEndpoint: CFG.cap }).solve();
                var v = await call("/api/cap-verify", {
                    ts: Date.now(), token: solved.token, mode: "invisible"
                });
                if (v.t !== "ok") throw new Error("cap rejected");
                r = await call("/api/resolve", { ts: Date.now() });
            }

            if (!r.u) throw new Error(r.m || "no stream url");
            var url = new URL(r.u, location.origin).href;
            if (/\.(m3u8|mp4)([?#]|$)/i.test(url)) {
                fetch(url, { mode: "no-cors" }).catch(function () {});
            } else {
                location.href = url;
            }
        }

        (function attempt() {
            attempts += 1;
            if (attempts > 3) return;
            run().catch(function () {
                setTimeout(attempt, 5000);
            });
        })();
    }

    poll();
})();
""".trimIndent()

    suspend fun resolveBabaStream(
        malId: Int, epNum: Int, type: String, epUrl: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val embedUrl = "https://babastream.top/embed/$malId/$epNum/$type"
        return try {
            val resolver = WebViewResolver(
                interceptUrl = Regex("""(?i)\.(m3u8|mp4)(?:[?#]|$)"""),
                script = babaSolverScript,
                useOkhttp = false, timeout = 30_000L
            )
            val resolved = RaghavPerf.withWebView { app.get(embedUrl, referer = epUrl, interceptor = resolver).url }
            if (resolved.contains(".m3u8") || resolved.contains(".mp4")) {
                val linkType = if (resolved.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                callback(
                    newExtractorLink("BabaStream", "BabaStream 1080p", resolved, type = linkType) {
                        quality = Qualities.P1080.value
                        this.headers = mapOf("User-Agent" to userAgent, "Referer" to "https://babastream.top/")
                    }
                )
                true
            } else {
                false
            }
        } catch (e: Exception) {
            false
        }
    }

}
