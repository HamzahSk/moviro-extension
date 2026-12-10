package com.moviro.lib.anikotoanime

import com.moviro.lib.megaplay.MegaPlayHelper as MegaPlayResolver
import android.util.Base64
import com.google.gson.JsonParser
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URLEncoder





class AnikotoProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val browserHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.5",
    )

    fun ajaxHeaders(referer: String) = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "X-Requested-With" to "XMLHttpRequest",
        "Accept" to "application/json, text/javascript, */*; q=0.01",
        "Referer" to referer,
    )

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // CloudStream can prefix the data with mainUrl when it does not start
        // with http; strip it so the anikoto| marker is found
        val cleanData = when {
            data.startsWith("$mainUrl/anikoto|") -> data.removePrefix("$mainUrl/")
            data.startsWith("/anikoto|") -> data.removePrefix("/")
            else -> data
        }

        if (cleanData.startsWith("anikoto|")) {
            val parts = cleanData.split("|", limit = 4)
            if (parts.size < 4) return false
            val referer = parts[1]
            val serverIds = parts[2]
            val audioType = parts[3].ifBlank { "sub" }
            if (serverIds.isBlank()) return false
            return resolveServers(serverIds, referer, audioType, subtitleCallback, callback)
        }

        // the episode page carries the same data-id as the anime page, so the
        // ajax list can be retried here when it failed during load
        return try {
            val doc = app.get(cleanData, headers = browserHeaders).document
            val animeId = doc.selectFirst("#watch-main")?.attr("data-id")
                ?: doc.selectFirst("[data-id]")?.attr("data-id")
                ?: Regex("""data-id=["'](\d+)["']""").find(doc.html())?.groupValues?.get(1)
            val epNum = Regex("""/ep-(\d+)""").find(cleanData)?.groupValues?.get(1)?.toIntOrNull() ?: 1

            if (animeId.isNullOrBlank()) {
                return false
            }

            val json = app.get(
                "$mainUrl/ajax/episode/list/$animeId",
                referer = data, headers = ajaxHeaders(data)
            ).text
            val html = jsonResultString(json)
            if (html.isBlank()) {
                return false
            }

            val epEl = Jsoup.parse(html).select("a[data-ids]").find {
                it.attr("data-num").toIntOrNull() == epNum
            } ?: Jsoup.parse(html).selectFirst("a[data-ids]") ?: return false

            val serverIds = epEl.attr("data-ids")
            val audioType = if (epEl.attr("data-dub") == "1") "dub" else "sub"
            if (serverIds.isBlank()) return false

            resolveServers(serverIds, data, audioType, subtitleCallback, callback)
        } catch (_: Exception) {
            false
        }
    }

    suspend fun resolveServers(
        serverIds: String,
        referer: String,
        audioType: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // serverIds is a base64 blob with '+', '=' and '/'; without encoding
        // '+' turns into a space server-side and the api answers 500
        val encodedIds = URLEncoder.encode(serverIds, "UTF-8")
        val serverListJson = try {
            app.get("$mainUrl/ajax/server/list?servers=$encodedIds",
                referer = referer, headers = ajaxHeaders(referer)).text
        } catch (_: Exception) {
            return false
        }

        val serverListHtml = jsonResultString(serverListJson)
        if (serverListHtml.isBlank()) {
            return false
        }

        val serverDoc = Jsoup.parse(serverListHtml)

        val typeSelectors = if (audioType == "dub") {
            listOf("div.type[data-type=dub]")
        } else {
            listOf("div.type[data-type=sub]", "div.type[data-type=hsub]")
        }

        val preferredServers = typeSelectors.flatMap { sel ->
            serverDoc.select("$sel li[data-link-id]")
        }.ifEmpty {
            serverDoc.select("li[data-link-id]")
        }

        val serverEntries = preferredServers.mapNotNull { el ->
            val lid = el.attr("data-link-id")
            if (lid.isBlank()) null
            else lid to el.text().trim().ifBlank { "Server" }
        }.distinctBy { it.first }

        if (serverEntries.isEmpty()) return false

        var found = false
        for ((linkId, serverName) in serverEntries) {
            try {
                val encodedLinkId = URLEncoder.encode(linkId, "UTF-8")
                val serverJson = app.get("$mainUrl/ajax/server?get=$encodedLinkId",
                    referer = referer, headers = ajaxHeaders(referer)).text
                var embedUrl = jsonResultUrl(serverJson)
                if (embedUrl.isNullOrBlank()) continue

                if (audioType == "dub" && embedUrl.contains("/sub")) {
                    embedUrl = embedUrl.replace("/sub", "/dub")
                } else if (audioType == "sub" && embedUrl.contains("/dub")) {
                    embedUrl = embedUrl.replace("/dub", "/sub")
                }

                if (resolveEmbedInline(embedUrl, referer, audioType, serverName, subtitleCallback, callback)) {
                    found = true
                }
            } catch (_: Exception) {}
        }
        return found
    }

    suspend fun resolveEmbedInline(
        url: String,
        referer: String,
        audioType: String,
        serverName: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val normalizedUrl = when {
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> "$mainUrl$url"
            else -> url
        }

        getHashM3u8(normalizedUrl)?.let { m3u8 ->
            callback.invoke(
                newExtractorLink("AniKoto", "AniKoto $serverName", m3u8, type = ExtractorLinkType.M3U8) {
                    this.referer = normalizedUrl
                    this.headers = mapOf("Referer" to normalizedUrl, "Origin" to "https://mewcdn.online")
                }
            )
            return true
        }

        val domain = Regex("""https?://([^/]+)""").find(normalizedUrl)?.groupValues?.get(1) ?: ""
        val isMegaPlayDomain = domain.contains("megaplay", ignoreCase = true) ||
                               domain.contains("vidwish", ignoreCase = true) ||
                               domain.contains("vidtube", ignoreCase = true)

        return if (isMegaPlayDomain) {
            resolveMegaPlayInline(normalizedUrl, referer, domain, audioType, serverName, subtitleCallback, callback)
        } else {
            try {
                loadExtractor(normalizedUrl, referer, subtitleCallback, callback)
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun resolveMegaPlayInline(
        url: String,
        referer: String,
        domain: String,
        audioType: String,
        serverName: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val displayType = if (audioType == "dub") "DUB" else "SUB"
        val label = "AniKoto $serverName $displayType"

        val stream = MegaPlayResolver.resolveStream(url, referer)
            ?: return false
        return MegaPlayResolver.emitLinks(
            "AniKoto", label, stream.m3u8, "https://$domain/",
            stream.subtitles, subtitleCallback, callback, audioType = audioType
        )
    }

    fun jsonResultString(json: String): String {
        return try {
            val obj = JsonParser.parseString(json).asJsonObject
            if (obj.get("status")?.asInt != 200) ""
            else obj.get("result")?.asString.orEmpty()
        } catch (_: Exception) { "" }
    }

    fun jsonResultUrl(json: String): String? {
        return try {
            val obj = JsonParser.parseString(json).asJsonObject
            if (obj.get("status")?.asInt != 200) null
            else obj.get("result")?.asJsonObject?.get("url")?.asString
        } catch (_: Exception) { null }
    }

    fun getHashM3u8(url: String): String? {
        val encoded = url.substringAfter("#", "").substringBefore("#").takeIf { it.isNotBlank() } ?: return null
        val decoded = try { String(Base64.decode(encoded, Base64.DEFAULT)) } catch (_: Exception) { null } ?: return null
        return proxyPlayerHost(decoded).takeIf { it.startsWith("http") && it.contains(".m3u8") }
    }

    // the player hands out urls on hosts that 403 cross-origin requests;
    // these mirrors serve the same files with permissive headers
    fun proxyPlayerHost(url: String): String {
        return url
            .replace("vibeplayer.site", "nanobyte.bigdreamsmalldih.site")
            .replace("vault-01.uwucdn.top", "uwu1.bigdreamsmalldih.site")
            .replace("vault-02.uwucdn.top", "uwu2.bigdreamsmalldih.site")
            .replace("vault-03.uwucdn.top", "uwu3.bigdreamsmalldih.site")
            .replace("vault-04.uwucdn.top", "uwu4.bigdreamsmalldih.site")
            .replace("vault-05.uwucdn.top", "uwu5.bigdreamsmalldih.site")
            .replace("vault-06.uwucdn.top", "uwu6.bigdreamsmalldih.site")
            .replace("vault-07.uwucdn.top", "uwu7.bigdreamsmalldih.site")
            .replace("vault-08.uwucdn.top", "uwu8.bigdreamsmalldih.site")
            .replace("vault-09.uwucdn.top", "uwu9.bigdreamsmalldih.site")
            .replace("vault-10.uwucdn.top", "uwu10.bigdreamsmalldih.site")
            .replace("vault-11.uwucdn.top", "uwu11.bigdreamsmalldih.site")
            .replace("vault-12.uwucdn.top", "uwu12.bigdreamsmalldih.site")
            .replace("vault-13.uwucdn.top", "uwu13.bigdreamsmalldih.site")
            .replace("vault-14.uwucdn.top", "uwu14.bigdreamsmalldih.site")
            .replace("vault-15.uwucdn.top", "uwu15.bigdreamsmalldih.site")
            .replace("vault-16.uwucdn.top", "uwu16.bigdreamsmalldih.site")
            .replace("vault-99.uwucdn.top", "uwu17.bigdreamsmalldih.site")
            .replace("vault-10.owocdn.top", "10.bigdreamsmalldih.site")
            .replace("vault-11.owocdn.top", "11.bigdreamsmalldih.site")
            .replace("vault-12.owocdn.top", "12.bigdreamsmalldih.site")
            .replace("vault-13.owocdn.top", "13.bigdreamsmalldih.site")
            .replace("vault-14.owocdn.top", "14.bigdreamsmalldih.site")
            .replace("vault-15.owocdn.top", "15.bigdreamsmalldih.site")
            .replace("vault-16.owocdn.top", "16.bigdreamsmalldih.site")
            .replace("vault-99.owocdn.top", "99.bigdreamsmalldih.site")
    }


}
