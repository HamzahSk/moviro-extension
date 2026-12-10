package com.moviro.lib.kotakajaib

import com.moviro.lib.core.fixUrl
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
import com.moviro.lib.hydrax.HydraxResolver

object KotakAjaibResolver {
    suspend fun resolve(
        share: String,
        refererUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            val embedUrl = "https://kotakajaib.me/embed/$share"
            val embedDoc = app.get(
                embedUrl,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
                    "Referer" to refererUrl
                )
            ).document

            val kp = embedDoc.selectFirst("#kp") ?: return
            val token = kp.attr("data-token").ifBlank { null } ?: return
            val rawProviders = kp.select("button[data-p]").map { it.attr("data-p") }.filter { it.isNotBlank() }
                .distinct()
                .ifEmpty { listOf("hydrax", "gdriveplayer") }

            // Prioritize hydrax and gdriveplayer, filter out vikingfile (requires Turnstile captcha)
            val providers = rawProviders.filter { !it.contains("vikingfile", ignoreCase = true) }
                .sortedWith(
                    compareByDescending<String> { it.contains("hydrax", ignoreCase = true) || it.contains("abyss", ignoreCase = true) }
                        .thenByDescending { it.contains("gdriveplayer", ignoreCase = true) }
                )

            for (provider in providers) {
                try {
                    val encodedToken = URLEncoder.encode(token, "UTF-8")
                    val sourceUrl = "https://kotakajaib.me/embed/$share/source/$provider?t=$encodedToken"
                    val res = app.get(
                        sourceUrl,
                        headers = mapOf(
                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36",
                            "Referer" to embedUrl,
                            "X-Requested-With" to "XMLHttpRequest"
                        )
                    ).text

                    val resJson = JSONObject(res)
                    val rawTarget = resJson.optString("u").trim()
                    if (rawTarget.isBlank()) continue
                    val targetUrl = fixUrl(rawTarget, embedUrl)

                    if (targetUrl.contains("playhydrax.com") || targetUrl.contains("abyssplayer.com")) {
                        HydraxResolver.resolve(targetUrl, embedUrl, subtitleCallback, callback)
                    } else {
                        loadExtractor(targetUrl, embedUrl, subtitleCallback, callback)
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }
}
