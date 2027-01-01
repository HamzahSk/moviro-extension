package com.moviro.lib.embedded

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.nicehttp.JsonAsString
import org.json.JSONObject
import org.json.JSONArray
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.GCMParameterSpec
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.moviro.lib.dailymotionextractor.DailymotionExtractor
import com.moviro.lib.googledriveextractor.GoogleDriveExtractor
import com.moviro.lib.okruextractor.OkruExtractor
import com.moviro.lib.vidhideextractor.VidHideExtractor
import com.moviro.lib.rumbleextractor.RumbleExtractor
import com.moviro.lib.doodextractor.DoodExtractor
import com.moviro.lib.playmogoextractor.Playmogo
import com.moviro.lib.core.fixUrl
import java.net.URLDecoder

/** Shared host dispatch for provider embeds. Returns true only after emitting a stream. */
object EmbeddedExtractors {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36"
    suspend fun resolve(url: String, label: String, referer: String, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        val fixed = fixUrl(url, referer)
        val host = java.net.URI(fixed).host.orEmpty().lowercase()
        var found = false
        val emit: (ExtractorLink) -> Unit = { found = true; callback(it) }
        try {
            when {
                host.contains("dailymotion") || host == "dai.ly" || host.contains("nunadrama") -> DailymotionExtractor().getUrl(fixed, referer, subtitleCallback, emit)
                host == "ok.ru" || host.endsWith(".ok.ru") -> OkruExtractor().getUrl(fixed, referer, subtitleCallback, emit)
                host.contains("rubyvid") -> rubyvid(fixed, label, referer, emit)
                host == "drive.google.com" -> GoogleDriveExtractor().getUrl(fixed, referer, subtitleCallback, emit)
                host.endsWith("d.tube") -> extractDtube(fixed, emit)
                host == "odysee.com" -> extractOdysee(fixed, emit)
                host == "rumble.com" -> RumbleExtractor().getUrl(fixed, referer, subtitleCallback, emit)
                host == "playmogo.com" -> Playmogo().getUrl(fixed, referer, subtitleCallback, emit)
                host.contains("dood") -> DoodExtractor().getUrl(fixed, referer, subtitleCallback, emit)
                listOf("morencius.com", "minochinos.com", "vidhide", "bingezove.com").any { it in host } -> VidHideExtractor().getUrl(fixed, referer, subtitleCallback, emit)
                else -> loadExtractor(fixed, referer, subtitleCallback, emit)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
        if (!found) extractM3u8FromPage(fixed, referer, emit)
        return found
    }
    private suspend fun rubyvid(url: String, label: String, referer: String, callback: (ExtractorLink) -> Unit): Boolean {
        val page = app.get(url, headers = mapOf("User-Agent" to UA, "Referer" to referer)).text
        val m3u8 = Regex("""file\s*:\s*"([^"]+\.m3u8[^"]*)"""").find(page)?.groupValues?.get(1) ?: return false
        val origin = Regex("""^(https?://[^/]+)""").find(url)?.groupValues?.get(1) ?: "https://rubyvidhub.com"
        val headers = mapOf("Referer" to "$origin/", "Origin" to origin)
        val links = M3u8Helper.generateM3u8("Rubyvid", m3u8, "$origin/", headers = headers)
        if (links.isNotEmpty()) {
            links.forEach(callback)
        } else {
            callback(newExtractorLink("Rubyvid", "Rubyvid $label".trim(), m3u8, ExtractorLinkType.M3U8) {
                this.referer = "$origin/"
                this.headers = headers
            })
        }
        return true
    }

    private suspend fun extractOdysee(url: String, callback: (ExtractorLink) -> Unit) {
        try {
            // https://odysee.com/$/embed/@channel:0/name:9?signature=..&signature_ts=..
            val path = URLDecoder.decode(url.substringAfter("/embed/").substringBefore("?"), "UTF-8")
            val uri = "lbry://" + path.replace(":", "#")
            val query = url.substringAfter("?", "")
            fun param(name: String) = Regex("""(?:^|&)$name=([^&]+)""").find(query)?.groupValues?.getOrNull(1)
            val params = mutableMapOf<String, Any>("uri" to uri, "save_file" to false)
            param("signature")?.let { params["signature"] = it }
            param("signature_ts")?.let { params["signature_ts"] = it }
            val res = tryParseJson<Map<String, Any?>>(
                app.post(
                    "https://api.na-backend.odysee.com/api/v1/proxy?m=get",
                    json = mapOf("jsonrpc" to "2.0", "method" to "get", "params" to params)
                ).text
            ) ?: return
            val stream = (res["result"] as? Map<*, *>)?.get("streaming_url")?.toString() ?: return
            callback(
                newExtractorLink("Odysee", "Odysee", stream) {
                    this.referer = "https://odysee.com/"
                    this.quality = Regex("""(\d{3,4})p""").find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        ?: Qualities.Unknown.value
                    this.type = ExtractorLinkType.VIDEO
                }
            )
        } catch (_: Exception) { }
    }

    private suspend fun extractDtube(url: String, callback: (ExtractorLink) -> Unit) {
        try {
            val id = Regex("""[?&]v=([^&]+)""").find(url)?.groupValues?.getOrNull(1) ?: return
            for (host in listOf("https://nas1.d.tube", "https://nas2.d.tube")) {
                val master = "$host/videos/$id/master.m3u8"
                val links = M3u8Helper.generateM3u8("D-Tube", master, "https://play.d.tube/")
                if (links.isNotEmpty()) {
                    links.forEach(callback)
                    return
                }
            }
        } catch (_: Exception) { }
    }

    private suspend fun extractM3u8FromPage(url: String, referer: String, callback: (ExtractorLink) -> Unit): Boolean {
        return try {
            val html = app.get(url, referer = referer).text
            val text = if (html.contains("eval(function(p,a,c,k,e,d)")) (getAndUnpack(html) + html) else html
            val m3u8 = Regex("""https?://[^\s"'<>\\]+\.m3u8[^\s"'<>\\]*""").find(text)?.value ?: return false
            val host = Regex("""https?://([^/]+)""").find(url)?.groupValues?.getOrNull(1) ?: "Server"
            val name = if (host.contains("streamruby") || m3u8.contains("streamruby")) "Streamruby" else host
            val links = M3u8Helper.generateM3u8(name, m3u8, url)
            links.forEach(callback)
            links.isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }
}
