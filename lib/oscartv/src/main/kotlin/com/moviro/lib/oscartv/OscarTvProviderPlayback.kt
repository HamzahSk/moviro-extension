package com.moviro.lib.oscartv

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import com.lagradost.cloudstream3.utils.*

class OscarTvProviderPlayback(private val providerUrl: () -> String, private val sourceName: () -> String, private val setBaseUrl: (String) -> Unit = {}) {
    var mainUrl: String
        get() = providerUrl()
        set(value) { setBaseUrl(value) }
    val name get() = sourceName()
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    fun fixUrlNull(url: String?) = url?.let { fixUrl(it) }
companion object {
         const val STEP1 = "https://flech.tn/scrapefinal/dramabox/step1_prepare_oscar.php"
        const val PLAY_UA = "TDMuaHLS99"
        val json = Json { ignoreUnknownKeys = true }
    }

 fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val v = this[k]?.let { try { it.jsonPrim() } catch (_: Exception) { null } }
            if (!v.isNullOrBlank() && v != "null") return v
        }
        return null
    }

 fun Any?.jsonPrim(): String? = try {
        (this as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    } catch (_: Exception) { null }

 fun JsonObject.playCookie(): String? = try {
        str("deep_link")?.substringAfter("cookies=", "")?.takeIf { it.isNotBlank() }
            ?.substringBefore("&")?.let { java.net.URLDecoder.decode(it, "UTF-8") }
    } catch (_: Exception) { null }

 fun JsonObject.arr(key: String): List<JsonObject> =
        ((this[key] as? JsonArray)?.mapNotNull { it as? JsonObject }) ?: emptyList()

 suspend fun call(path: String): JsonObject? = try {
        val url = "$mainUrl/$path"
        val h = json.parseToJsonElement(
            app.post(
                STEP1,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36",
                    "Content-Type" to "application/x-www-form-urlencoded",
                ),
                data = mapOf("url" to url),
            ).text
        ).let { (it as? JsonObject)?.get("headers") as? JsonObject }
        if (h == null) return null
        val headers = h.entries.mapNotNull { (k, v) ->
            (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.let { k to it }
        }.filter { it.first !in setOf("Host", "Connection") }.toMap()
        (app.get(url, headers = headers).text).jsonObjectSafe()
    } catch (_: Exception) { null }

 fun String.jsonObjectSafe(): JsonObject? = try {
        json.parseToJsonElement(this) as? JsonObject
    } catch (_: Exception) { null }

 fun JsonObject.data(): JsonObject? = this["data"] as? JsonObject

suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        var got = false
        val seen = HashSet<String>()

        suspend fun emit(u0: String, label: String, quality: String?, cookie: String? = null) {
            if (!u0.startsWith("http")) return
            var u = u0
            if (u.contains("newcdn.seriesmp4.com")) {
                u = try {
                    val body = app.get(u0, headers = mapOf("User-Agent" to PLAY_UA)).text
                    Regex("src=\"(https://downloader\\.disk\\.yandex\\.ru[^\"]+)\"")
                        .find(body)?.groupValues?.get(1)?.replace("&" + "amp;", "&") ?: return
                } catch (_: Exception) { return }
            }
            if (!seen.add(u)) return
            callback(
                newExtractorLink(
                    name,
                    listOfNotNull(label, quality?.takeIf { it.isNotBlank() && it != "متعدد" }).joinToString(" "),
                    u,
                    if (u.contains(".mp4")) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8,
                ) {
                    this.headers = if (cookie.isNullOrBlank()) mapOf("User-Agent" to PLAY_UA)
                    else mapOf("User-Agent" to PLAY_UA, "Cookie" to cookie)
                    this.quality = quality?.replace("p", "")?.toIntOrNull()
                        ?.let { q -> Qualities.entries.firstOrNull { it.value == q }?.value } ?: Qualities.Unknown.value
                }
            )
            got = true
        }

        when {
            data.startsWith("oscar://direct/") -> {
                emit(data.substringAfter("oscar://direct/"), "Oscar TV", "")
            }

            data.startsWith("oscar://ch/") -> {
                data.substringAfter("oscar://ch/").split("||").forEach { entry ->
                    val (u, q) = entry.split("::", limit = 2).let { it.getOrNull(0) to it.getOrNull(1) }
                    if (u != null) emit(u, "Oscar TV", q)
                }
            }

            data.startsWith("oscar://player/movies/") -> {
                val id = data.substringAfter("oscar://player/movies/", "")
                val d = call("api/movies/show.php?id=$id")?.data() ?: return false
                d.arr("watch_links").forEach { emit(it.str("url") ?: return@forEach, it.str("server_name") ?: "Oscar", it.str("quality"), it.playCookie()) }
                d.arr("download_links").forEach { emit(it.str("url") ?: return@forEach, "${it.str("server_name") ?: "DL"}", it.str("quality"), it.playCookie()) }
            }

            data.startsWith("oscar://ep/") -> {
                val rest = data.substringAfter("oscar://ep/", "")
                val isAnime = rest.substringBefore("/") == "true"
                val id = rest.substringAfter("/")
                val apiBase = if (isAnime) "api/anime/episodes" else "api/episodes"
                val d = call("$apiBase/show.php?id=$id")?.data() ?: return false
                d.arr("watch_links").forEach { emit(it.str("url") ?: return@forEach, it.str("server_name") ?: "Oscar", it.str("quality"), it.playCookie()) }
                d.arr("download_links").forEach { emit(it.str("url") ?: return@forEach, "${it.str("server_name") ?: "DL"}", it.str("quality"), it.playCookie()) }
            }
        }
        return got
    }
}
