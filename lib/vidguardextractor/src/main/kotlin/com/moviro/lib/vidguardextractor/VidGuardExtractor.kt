package com.moviro.lib.vidguardextractor

import android.util.Base64
import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.decodeHex
import com.moviro.lib.core.parseAs
import com.moviro.lib.core.useAsJsoup
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import okhttp3.OkHttpClient
import org.mozilla.javascript.Context
import org.mozilla.javascript.NativeJSON
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable

class VidGuardExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "VidGuard"
    override val mainUrl = "https://vidguard.app"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        VidGuardExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client) }

    fun resolveStreams(url: String, prefix: String) = resolveStreams(url) { "${prefix}VidGuard:$it" }

    fun resolveStreams(url: String, videoNameGen: (String) -> String = { quality -> "VidGuard:$quality" }): List<StreamResult> {
        try {
            val res = client.newCall(getRequest(url)).execute().useAsJsoup()
            val scriptData = res.selectFirst("script:containsData(eval)")?.data() ?: return emptyList()

            val jsonStr2 = runJS2(scriptData).parseAs<SvgObject>()
            val playlistUrl = sigDecode(jsonStr2.stream)

            return playlistUtils.extractFromHls(playlistUrl, videoNameGen = videoNameGen)
        } catch (e: Exception) {

            return emptyList()
        }
    }

    private fun sigDecode(url: String): String {
        val sig = url.split("sig=")[1].split("&")[0]
        val t = sig.decodeHex()
            .joinToString("") { ((it.toInt() and 0xFF) xor 2).toChar().toString() }
            .let {
                val padding = when (it.length % 4) {
                    2 -> "=="
                    3 -> "="
                    else -> ""
                }
                String(Base64.decode((it + padding).toByteArray(Charsets.UTF_8), Base64.DEFAULT))
            }
            .dropLast(5)
            .reversed()
            .toCharArray()
            .apply {
                for (i in indices step 2) {
                    if (i + 1 < size) {
                        this[i] = this[i + 1].also { this[i + 1] = this[i] }
                    }
                }
            }
            .concatToString()
            .dropLast(5)
        return url.replace(sig, t)
    }

    private fun runJS2(hideMyHtmlContent: String): String {
        var result = ""
        val r = Runnable {
            val rhino = Context.enter()
            rhino.initSafeStandardObjects()
            rhino.optimizationLevel = -1
            val scope: Scriptable = rhino.initSafeStandardObjects()
            scope.put("window", scope, scope)
            try {
                rhino.evaluateString(
                    scope,
                    hideMyHtmlContent,
                    "JavaScript",
                    1,
                    null,
                )
                val svgObject = scope.get("svg", scope)
                result = if (svgObject is NativeObject) {
                    NativeJSON.stringify(Context.getCurrentContext(), scope, svgObject, null, null)
                        .toString()
                } else {
                    Context.toString(svgObject)
                }
            } catch (e: Exception) {

            } finally {
                Context.exit()
            }
        }
        val t = Thread(ThreadGroup("A"), r, "thread_rhino", 8 * 1024 * 1024) // Increase stack size to 8MB
        t.start()
        t.join()
        t.interrupt()
        return result
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class SvgObject(
    val stream: String,
    val hash: String,
)
