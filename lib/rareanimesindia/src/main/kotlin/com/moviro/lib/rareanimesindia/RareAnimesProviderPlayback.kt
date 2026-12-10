package com.moviro.lib.rareanimesindia

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.util.UUID

@JsonIgnoreProperties(ignoreUnknown = true)
data class RAIVariant(
    @JsonProperty("n") val n: String,
    @JsonProperty("u") val u: String,
    @JsonProperty("k") val k: String = ""
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class RAIEpisodeData(
    @JsonProperty("v") val v: List<RAIVariant> = emptyList()
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class JuicyDataInner(
    @JsonProperty("token") val token: String? = null,
    @JsonProperty("routes") val routes: JuicyRoutes? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class JuicyRoutes(
    @JsonProperty("links") val links: String? = null,
    @JsonProperty("ping") val ping: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class JuicyDataWrapper(
    @JsonProperty("data") val data: JuicyDataInner? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ArgonQuality(
    @JsonProperty("label") val label: String? = null,
    @JsonProperty("size") val size: String? = null,
    @JsonProperty("link") val link: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ArgonLinks(
    @JsonProperty("qualities") val qualities: List<ArgonQuality>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class StreamBetaLink(
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("url") val url: String? = null,
    @JsonProperty("stream_url") val streamUrl: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class GoFileAccountData(
    @JsonProperty("token") val token: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class GoFileAccount(
    @JsonProperty("data") val data: GoFileAccountData? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class GoFileChild(
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("size") val size: Long? = null,
    @JsonProperty("link") val link: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class GoFileContentData(
    @JsonProperty("children") val children: Map<String, GoFileChild>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class GoFileContent(
    @JsonProperty("status") val status: String? = null,
    @JsonProperty("data") val data: GoFileContentData? = null
)




    data class PageEntry(val title: String, val url: String, val poster: String?)


    data class SourceRef(val label: String, val url: String, val kind: String, val contextKey: String)


    data class ArchiveEpisode(
        val name: String,
        val variants: List<RAIVariant>
    )


    data class ArchiveResult(
        val dubKey: String,
        val sourceName: String,
        val episodes: List<ArchiveEpisode>
    )


    data class DirectEpisode(
        val season: Int,
        val epNum: Int,
        val name: String,
        val variants: MutableList<RAIVariant>
    )


    data class DirectRow(
        val season: Int,
        val context: String,
        val variants: List<RAIVariant>
    )


    data class DirectParse(
        val episodes: List<DirectEpisode>,
        val rows: List<DirectRow>
    )


    data class HubLink(
        val kind: String,
        val number: Int?,
        val name: String,
        val url: String
    )


    data class HubEpisode(
        val season: Int,
        val epNum: Int,
        val name: String,
        val variants: MutableList<RAIVariant>
    )


    data class PageContent(
        val sources: List<SourceRef>,
        val direct: DirectParse,
        val archives: List<ArchiveResult>,
        val defaultSeason: Int,
        val finalUrl: String = "",
        val seasonKnown: Boolean = false
    )


class RareAnimesProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val SOURCE = "Rare Toons India"
    val GOFILE_WT_SECRET = "12af056dacea0b"

    fun parseArchiveEpisodes(html: String): List<Pair<String, String>> {
        val doc = Jsoup.parse(html)
        val content = doc.selectFirst("div.entry-content") ?: doc.body() ?: return emptyList()
        return content.select("a[href]").mapNotNull { a ->
            val href = a.attr("abs:href")
            val text = a.text().trim()
            val isCodedew = href.contains("$CODEDEW_HOST/zipper/") ||
                    href.contains("$CODEDEW_HOST/zipcloud/")
            if (isCodedew && text.isNotBlank()) text to href else null
        }.distinctBy { it.second }
    }

    fun qualityFromLabel(label: String): Int {
        return when {
            label.contains("2160", ignoreCase = true) -> Qualities.P2160.value
            label.contains("1080", ignoreCase = true) -> Qualities.P1080.value
            label.contains("720", ignoreCase = true) -> Qualities.P720.value
            label.contains("480", ignoreCase = true) -> Qualities.P480.value
            label.contains("360", ignoreCase = true) -> Qualities.P360.value
            else -> Qualities.Unknown.value
        }
    }

    suspend fun resolveArgon(
        code: String,
        suffix: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        try {
            val embed = raiGet(
                "https://$ARGON_HOST/embed/$code",
                headers = mapOf(
                    "User-Agent" to RAI_UA,
                    "Accept-Language" to ARGON_AL,
                    "Accept" to "text/html,*/*;q=0.8",
                    "Referer" to "https://$CODEDEW_HOST/"
                )
            )
            val config = JuicyCodes.decodeFromHtml(embed.text)
            val m3u8 = config?.let {
                Regex(""""file"\s*:\s*"([^"]*\.m3u8)"""").find(it)?.groupValues?.get(1)
            }?.replace("\\/", "/")
            if (!m3u8.isNullOrBlank() && m3u8.startsWith("http")) {
                // the config file is an HLS playlist, a direct link makes the player choke on the playlist text
                callback(
                    newExtractorLink(
                        SOURCE,
                        "MultiQuality [$suffix]",
                        m3u8,
                        ExtractorLinkType.M3U8
                    ) {
                        this.quality = Qualities.Unknown.value
                        this.referer = "https://$ARGON_HOST/"
                        this.headers = mapOf(
                            "User-Agent" to RAI_UA,
                            "Accept" to "*/*",
                            "Accept-Language" to "en-US,en;q=0.9",
                            "Origin" to "https://$ARGON_HOST",
                            "Sec-Fetch-Site" to "cross-site",
                            "Sec-Fetch-Mode" to "cors",
                            "Sec-Fetch-Dest" to "empty"
                        )
                    }
                )
                found = true
            }
        } catch (_: Exception) {}
        return found
    }

    fun absorbSetCookies(jar: MutableMap<String, String>, response: NiceResponse) {
        for (raw in response.headers.values("set-cookie")) {
            val pair = raw.substringBefore(";").trim()
            val idx = pair.indexOf('=')
            if (idx > 0) jar[pair.substring(0, idx)] = pair.substring(idx + 1)
        }
    }

    fun cookieHeaderValue(jar: Map<String, String>): String {
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    suspend fun resolveArgonDownload(
        code: String,
        suffix: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        try {
            val jar = mutableMapOf<String, String>()
            RAICFStore.getCookies(ARGON_HOST)?.let { stored ->
                for (pair in stored.split("; ")) {
                    val idx = pair.indexOf('=')
                    if (idx > 0) jar[pair.substring(0, idx)] = pair.substring(idx + 1)
                }
            }

            val embedUrl = "https://$ARGON_HOST/embed/$code"
            val embed = raiGet(
                embedUrl,
                headers = mapOf(
                    "User-Agent" to RAI_UA,
                    "Accept-Language" to ARGON_AL,
                    "Referer" to "https://$CODEDEW_HOST/",
                    "Accept" to "text/html,*/*;q=0.8"
                )
            )
            absorbSetCookies(jar, embed)
            val embedJuicy = Regex(
                """window\.juicyData\s*=\s*(\{.*?\})\s*</script>""",
                RegexOption.DOT_MATCHES_ALL
            ).find(embed.text)?.groupValues?.get(1)
                ?.let { runCatching { parseJson<JuicyDataWrapper>(it) }.getOrNull() }
            val pingToken = embedJuicy?.data?.token
            val pingRoute = embedJuicy?.data?.routes?.ping
            if (!pingRoute.isNullOrBlank() && !pingToken.isNullOrBlank()) {
                val pingId = UUID.randomUUID().toString().replace("-", "")
                val ping = raiPostJson(
                    "https://$ARGON_HOST$pingRoute",
                    """{"_token":"$pingToken","__type":"dawn","pingID":"$pingId"}""",
                    headers = mapOf(
                        "User-Agent" to RAI_UA,
                        "Accept-Language" to ARGON_AL,
                        "Accept" to "*/*",
                        "Referer" to embedUrl,
                        "Origin" to "https://$ARGON_HOST",
                        "Cookie" to cookieHeaderValue(jar)
                    )
                )
                absorbSetCookies(jar, ping)
            }

            val dlUrl = "https://$ARGON_HOST/downlead/$code/"
            val dl = raiGet(
                dlUrl,
                headers = mapOf(
                    "User-Agent" to RAI_UA,
                    "Accept-Language" to ARGON_AL,
                    "Accept" to "text/html,*/*;q=0.8",
                    "Referer" to embedUrl,
                    "Cookie" to cookieHeaderValue(jar)
                )
            )
            absorbSetCookies(jar, dl)
            val wrapper = Regex(
                """window\.juicyData\s*=\s*(\{.*?\})\s*</script>""",
                RegexOption.DOT_MATCHES_ALL
            ).find(dl.text)?.groupValues?.get(1)
                ?.let { runCatching { parseJson<JuicyDataWrapper>(it) }.getOrNull() }
            val token = wrapper?.data?.token
            val route = wrapper?.data?.routes?.links
            if (token.isNullOrBlank() || route.isNullOrBlank()) return false
            val api = raiPostJson(
                "https://$ARGON_HOST$route",
                """{"captcha":null,"_token":"$token"}""",
                headers = mapOf(
                    "User-Agent" to RAI_UA,
                    "Accept-Language" to ARGON_AL,
                    "Accept" to "application/json",
                    "Referer" to dlUrl,
                    "Origin" to "https://$ARGON_HOST",
                    "X-Requested-With" to "XMLHttpRequest",
                    "Cookie" to cookieHeaderValue(jar)
                )
            )
            if (api.code != 200) {
                return false
            }
            val links = parseJson<ArgonLinks>(api.text)
            links.qualities?.forEach { q ->
                val link = q.link ?: return@forEach
                if (!link.startsWith("http")) return@forEach
                val label = q.label ?: "Download"
                val size = q.size?.let { " ($it)" } ?: ""
                callback(
                    newExtractorLink(
                        SOURCE,
                        "DLBeta $label$size [$suffix]",
                        link,
                        ExtractorLinkType.VIDEO
                    ) {
                        this.quality = qualityFromLabel(label)
                        this.referer = "https://$ARGON_HOST/"
                        this.headers = mapOf(
                            "User-Agent" to RAI_UA,
                            "Accept" to "*/*",
                            "Accept-Language" to "en-US,en;q=0.9",
                            "Origin" to "https://$ARGON_HOST"
                        )
                    }
                )
                found = true
            }
        } catch (_: Exception) {}
        return found
    }

    suspend fun emitPixelDrain(
        id: String,
        suffix: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        callback(
            newExtractorLink(
                SOURCE,
                "PixelDrain [$suffix]",
                "https://$PIXELDRAIN_HOST/api/file/$id",
                ExtractorLinkType.VIDEO
            ) {
                this.quality = Qualities.Unknown.value
                this.headers = mapOf("User-Agent" to RAI_UA)
            }
        )
        return true
    }

    fun pixelDrainId(url: String): String? {
        val m = Regex("""/(?:u|api/file)/([A-Za-z0-9]{6,12})""").find(url) ?: return null
        return m.groupValues[1]
    }

    suspend fun probeCode(url: String, timeoutMs: Long = 9_000L): Int? {
        return try {
            com.lagradost.cloudstream3.app.get(
                url,
                headers = mapOf(
                    "User-Agent" to RAI_UA,
                    "Range" to "bytes=0-1023"
                ),
                timeout = timeoutMs
            ).code
        } catch (_: Exception) {
            null
        }
    }

    suspend fun probeOk(url: String, timeoutMs: Long = 9_000L): Boolean {
        val code = probeCode(url, timeoutMs) ?: return false
        return code in 200..299
    }

    suspend fun resolveStreamBeta(
        id: String,
        suffix: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        try {
            val page = raiGet("https://$CODEDEW_HOST/streambeta/?url=" +
                java.net.URLEncoder.encode(id, "UTF-8"))
            if (page.code != 200) return false
            val m = Regex(
                """playerSources\s*=\s*(\[.*?\])\s*;""",
                RegexOption.DOT_MATCHES_ALL
            ).find(page.text) ?: return false
            val parsed = parseJson<List<StreamBetaLink>>(m.groupValues[1])
            if (parsed.isEmpty()) return false

            data class Mirror(val name: String, val url: String, val download: Boolean)
            val mirrors = mutableListOf<Mirror>()
            for (src in parsed) {
                val name = src.name ?: "Server"
                src.streamUrl?.takeIf { it.startsWith("http") }?.let {
                    mirrors.add(Mirror(name, it, false))
                }
                src.url?.takeIf { it.startsWith("http") }?.takeIf { !it.contains("mega.nz") }?.let { dl ->
                    val pdId = if (dl.contains("pixeldra")) pixelDrainId(dl) else null
                    val target = if (pdId != null) "https://$PIXELDRAIN_HOST/api/file/$pdId" else dl
                    if (mirrors.none { it.url == target }) {
                        mirrors.add(Mirror(name, target, true))
                    }
                }
            }
            if (mirrors.isEmpty()) return false

            // mirrors range from instant 410s to workers with multi second cold starts,
            // a short parallel check kills the dead ones without stalling on the slow ones
            val checked = coroutineScope {
                mirrors.map { mirror ->
                    async { mirror to probeCode(mirror.url, 6_000L) }
                }.awaitAll()
            }
            val emitted = mutableSetOf<String>()
            for ((mirror, code) in checked) {
                if (code != null && code >= 400) continue
                if (!emitted.add(mirror.url)) continue
                callback(
                    newExtractorLink(
                        SOURCE,
                        "WatchNow ${mirror.name}${if (mirror.download) " DL" else ""} [$suffix]",
                        mirror.url,
                        ExtractorLinkType.VIDEO
                    ) {
                        this.quality = Qualities.Unknown.value
                        this.headers = mapOf("User-Agent" to RAI_UA)
                    }
                )
                found = true
            }
        } catch (_: Exception) {}
        return found
    }

    var goFileTokenCache: String? = null
    var goFileTokenAt: Long = 0

    suspend fun goFileToken(): String? {
        val cached = goFileTokenCache
        if (cached != null && System.currentTimeMillis() - goFileTokenAt < 3_600_000L) {
            return cached
        }
        return try {
            val account = parseJson<GoFileAccount>(
                com.lagradost.cloudstream3.app.post(
                    "https://api.gofile.io/accounts",
                    headers = mapOf(
                        "User-Agent" to RAI_UA,
                        "Origin" to "https://gofile.io",
                        "Referer" to "https://gofile.io/"
                    ),
                    timeout = 20_000L
                ).text
            )
            val token = account.data?.token
            if (token.isNullOrBlank()) return null
            com.lagradost.cloudstream3.app.get(
                "https://api.gofile.io/accounts/website",
                headers = mapOf(
                    "User-Agent" to RAI_UA,
                    "Authorization" to "Bearer $token",
                    "Origin" to "https://gofile.io",
                    "Referer" to "https://gofile.io/"
                ),
                timeout = 20_000L
            )
            goFileTokenCache = token
            goFileTokenAt = System.currentTimeMillis()
            token
        } catch (_: Exception) {
            null
        }
    }

    fun goFileWt(token: String): String {
        val bucket = System.currentTimeMillis() / 14_400_000L
        val payload = "$RAI_UA::en-US::$token::$bucket::$GOFILE_WT_SECRET"
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun resolveGoFile(
        code: String,
        suffix: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        try {
            val token = goFileToken() ?: return false
            val wt = goFileWt(token)
            val content = parseJson<GoFileContent>(
                com.lagradost.cloudstream3.app.get(
                    "https://api.gofile.io/contents/$code?pageSize=100&sortField=name&sortDirection=1",
                    headers = mapOf(
                        "User-Agent" to RAI_UA,
                        "Authorization" to "Bearer $token",
                        "X-Website-Token" to wt,
                        "X-BL" to "en-US",
                        "Origin" to "https://gofile.io",
                        "Referer" to "https://gofile.io/"
                    ),
                    timeout = 25_000L
                ).text
            )
            if (content.status != "ok") {
                goFileTokenCache = null
                return false
            }
            content.data?.children.orEmpty().values.forEach { child ->
                val link = child.link ?: return@forEach
                if (!link.startsWith("http")) return@forEach
                val sizeMb = child.size?.let {
                    if (it > 0) " ${it / 1048576}MB" else ""
                } ?: ""
                callback(
                    newExtractorLink(
                        SOURCE,
                        "GoFile ${(child.name ?: "file").take(40)}$sizeMb [$suffix]",
                        link,
                        ExtractorLinkType.VIDEO
                    ) {
                        this.quality = qualityFromLabel(child.name ?: "")
                        this.headers = mapOf(
                            "User-Agent" to RAI_UA,
                            "Authorization" to "Bearer $token"
                        )
                    }
                )
                found = true
            }
        } catch (_: Exception) {}
        return found
    }

    suspend fun resolveMediaFire(
        url: String,
        suffix: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        try {
            val page = raiGet(url)
            if (page.code != 200) return false
            val direct = Regex("""href="(https://download[0-9a-z]*\.mediafire\.com/[^"]+)"""")
                .find(page.text)?.groupValues?.get(1)
            if (direct.isNullOrBlank()) return false
            callback(
                newExtractorLink(
                    SOURCE,
                    "MediaFire [$suffix]",
                    direct,
                    ExtractorLinkType.VIDEO
                ) {
                    this.quality = Qualities.Unknown.value
                    this.headers = mapOf("User-Agent" to RAI_UA)
                }
            )
            found = true
        } catch (_: Exception) {}
        return found
    }

    suspend fun resolveHubCloud(
        id: String,
        suffix: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        try {
            // ist is the domain the site links to but it drops connections in some
            // regions, mov serves the same drive files
            var page: NiceResponse? = null
            try {
                page = raiGet("https://$HUBCLOUD_HOST/drive/$id", timeoutMs = 15_000L)
            } catch (_: Exception) {}
            if (page == null || page.code != 200) {
                page = raiGet("https://$HUBCLOUD_ALT_HOST/drive/$id", timeoutMs = 15_000L)
            }
            val resolverUrl = Regex("""var\s+url\s*=\s*'([^']+)'""").find(page.text)?.groupValues?.get(1)
            if (resolverUrl.isNullOrBlank()) return false
            val res = raiGet(resolverUrl, mapOf("Referer" to "https://$HUBCLOUD_HOST/"))
            val body = res.text

            Regex("""<a[^>]*href="(https?://[^"]+)"[^>]*id="fsl"""").find(body)?.let { m ->
                val fsl = htmlUnescape(m.groupValues[1])
                if (fsl.startsWith("http") && !fsl.contains("hubcloud.cx/favicon")) {
                    callback(
                        newExtractorLink(
                            SOURCE,
                            "HubCloud FSL [$suffix]",
                            fsl,
                            ExtractorLinkType.VIDEO
                        ) {
                            this.quality = Qualities.Unknown.value
                            this.headers = mapOf("User-Agent" to RAI_UA)
                        }
                    )
                    found = true
                }
            }
            if (!found) {
                Regex("""href="(https?://[^"]*cloudflarestorage\.com/[^"]+)"""").find(body)?.let { m ->
                    callback(
                        newExtractorLink(
                            SOURCE,
                            "HubCloud FSL [$suffix]",
                            htmlUnescape(m.groupValues[1]),
                            ExtractorLinkType.VIDEO
                        ) {
                            this.quality = Qualities.Unknown.value
                            this.headers = mapOf("User-Agent" to RAI_UA)
                        }
                    )
                    found = true
                }
            }

            Regex("""https://pixel\.hubcloud\.ist/\?id=[^"'\s<>]+""").find(body)?.let { pixelMatch ->
                try {
                    var hopUrl: String? = pixelMatch.value
                    for (hop in 0 until 3) {
                        val current = hopUrl ?: break
                        val hopResp = raiGet(current, allowRedirects = false)
                        val loc = hopResp.headers["location"]
                        if (loc.isNullOrBlank()) break
                        val next: String = if (loc.startsWith("http")) loc
                        else "https://pixel.hubcloud.ist$loc"
                        hopUrl = next
                        if (next.contains("dl.php?link=")) {
                            val direct = android.net.Uri.decode(
                                next.substringAfter("dl.php?link=")
                            )
                            if (direct.startsWith("http")) {
                                callback(
                                    newExtractorLink(
                                        SOURCE,
                                        "HubCloud 10Gbps [$suffix]",
                                        direct,
                                        ExtractorLinkType.VIDEO
                                    ) {
                                        this.quality = Qualities.Unknown.value
                                        this.headers = mapOf("User-Agent" to RAI_UA)
                                    }
                                )
                                found = true
                            }
                            break
                        }
                    }
                } catch (_: Exception) {}
            }

            Regex("""https?://pixel(?:drain|dra)\.[a-z]+/u/([A-Za-z0-9]+)""")
                .findAll(body)
                .map { it.groupValues[1] }
                .distinct()
                .take(2)
                .forEach { pid ->
                    val api = "https://$PIXELDRAIN_HOST/api/file/$pid"
                    if (probeOk(api)) {
                        emitPixelDrain(pid, "$suffix mirror", callback)
                        found = true
                    }
                }
        } catch (_: Exception) {}
        return found
    }

    suspend fun emitResolvedPopupLink(
        resolved: RAIResolvedLink,
        callback: (ExtractorLink) -> Unit
    ) {
        when (resolved.kind) {
            "hls" -> {
                // the webview link is signed for the webview locale and 403s in the player, re-sign when possible
                val embedCode = resolved.pageUrl
                    ?.takeIf { it.contains("$ARGON_HOST/embed/") }
                    ?.substringAfter("/embed/")
                    ?.substringBefore("?")
                    ?.substringBefore("/")
                if (!embedCode.isNullOrBlank() && resolveArgon(embedCode, "WebView", callback)) {
                    return
                }
                callback(
                    newExtractorLink(
                        SOURCE,
                        "MultiQuality [WebView]",
                        resolved.url,
                        ExtractorLinkType.M3U8
                    ) {
                        this.quality = Qualities.Unknown.value
                        this.referer = "https://$ARGON_HOST/"
                        this.headers = mapOf(
                            "User-Agent" to RAI_UA,
                            "Accept-Language" to ARGON_AL,
                            "Origin" to "https://$ARGON_HOST"
                        )
                    }
                )
            }
            "pixeldrain" -> callback(
                newExtractorLink(
                    SOURCE,
                    "PixelDrain [WebView]",
                    resolved.url,
                    ExtractorLinkType.VIDEO
                ) {
                    this.quality = Qualities.Unknown.value
                    this.headers = mapOf("User-Agent" to RAI_UA)
                }
            )
            "pixeldrain_page" -> {
                val id = resolved.url.substringAfter("/u/").substringBefore("?").substringBefore("/")
                if (id.isNotBlank()) {
                    emitPixelDrain(id, "WebView", callback)
                }
            }
            "r2", "gvideo", "worker", "mediafire" -> callback(
                newExtractorLink(
                    SOURCE,
                    "Direct [WebView]",
                    resolved.url,
                    ExtractorLinkType.VIDEO
                ) {
                    this.quality = Qualities.Unknown.value
                    this.headers = mapOf("User-Agent" to RAI_UA)
                }
            )
        }
    }

    suspend fun resolveTarget(
        t: ResolvedTarget,
        label: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return when (t) {
            is ResolvedTarget.Argon -> resolveArgon(t.code, label, callback)
            is ResolvedTarget.ArgonDownload -> resolveArgonDownload(t.code, label, callback)
            is ResolvedTarget.StreamBeta -> resolveStreamBeta(t.id, label, callback)
            is ResolvedTarget.PixelDrain -> emitPixelDrain(t.id, label, callback)
            is ResolvedTarget.HubCloud -> resolveHubCloud(t.id, label, callback)
            is ResolvedTarget.GoFile -> resolveGoFile(t.code, label, callback)
            is ResolvedTarget.MediaFire -> resolveMediaFire(t.url, label, callback)
            is ResolvedTarget.Mega -> {
                false
            }
            is ResolvedTarget.Archive -> {
                var emitted = false
                try {
                    val resp = raiGet(t.url)
                    parseArchiveEpisodes(resp.text).take(3).forEach { (_, epUrl) ->
                        try {
                            val t2 = CodedewResolver.resolveUrl(epUrl)
                            if (resolveTarget(t2, label, callback)) emitted = true
                        } catch (_: Exception) {}
                    }
                } catch (_: Exception) {}
                emitted
            }
            is ResolvedTarget.Direct -> {
                callback(
                    newExtractorLink(
                        SOURCE,
                        "Direct [$label]",
                        t.url,
                        ExtractorLinkType.VIDEO
                    ) {
                        this.quality = Qualities.Unknown.value
                        this.headers = mapOf("User-Agent" to RAI_UA)
                    }
                )
                true
            }
        }
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val variants = try {
            parseJson<RAIEpisodeData>(data).v
        } catch (_: Exception) {
            listOf(RAIVariant("Default", data))
        }.filter { it.u.isNotBlank() }

        if (variants.isEmpty()) return false

        // each variant sits on a different host, a dead one must not stall the others
        val lock = Any()
        var any = false
        coroutineScope {
            variants.forEach { v ->
                launch {
                    try {
                        if (resolveTarget(CodedewResolver.resolveUrl(v.u), v.n) { link ->
                                synchronized(lock) { callback(link) }
                            }) any = true
                    } catch (_: Exception) {}
                }
            }
        }

        if (!any) {
            val popup = showRAIResolverPopupAndWait(variants.first().u)
            if (popup != null) {
                emitResolvedPopupLink(popup, callback)
                any = true
            }
        }
        return any
    }

}
