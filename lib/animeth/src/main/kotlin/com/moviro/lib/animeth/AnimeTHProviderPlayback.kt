package com.moviro.lib.animeth

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import com.lagradost.api.Log
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.delay
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.net.URLEncoder




    class EpItem(val epId: String, val name: String, val num: Int)


class AnimeTHProviderPlayback {
    var mainUrl: String = ""
    var name: String = ""
    fun fixUrl(url: String): String = java.net.URI(mainUrl.trimEnd('/') + "/").resolve(url).toString()
    val TAG = "AnimeTH"

    val mapper = ObjectMapper().registerKotlinModule()

    companion object {
        const val UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        const val STREAM_BASE = "https://streaming.tonytonychopper.com"
        const val FILE_BASE = "https://anime.tonytonychopper.net"

        const val MARKER_DUB = "dub"
        const val MARKER_SUB = "sub"

        val DUB_WORDS = listOf("พากย์ไทย", "เสียงไทย")
        val SUB_WORDS = listOf("ซับไทย", "บรรยายไทย")
        val NAME_SUFFIXES = DUB_WORDS + SUB_WORDS
        val CATEGORY_LANG = mapOf(
            "พากย์ไทย" to MARKER_DUB,
            "ซับไทย" to MARKER_SUB,
            "อนิเมะจีนซับไทย" to MARKER_SUB,
        )

        const val SECTION_LATEST = "อนิเมะอัพเดต"
        const val SECTION_REVIEWED = "อนิเมะรีวิวเยอะสุด"

        const val MIN_COUNTERPART_SCORE = 0.55

        val EP_ID_REGEX = Regex("""watch/([A-Za-z0-9]+)(?:\.html)?/?(?:[?#].*)?$""")

        val EP_NUM_REGEX = Regex("""ตอนที่[\s_]*(\d+)""")
        val FILE_ID_REGEX = Regex("""anime\.tonytonychopper\.net/v2/([A-Za-z0-9]+)""")
        val RX_PLAYBACK_SID = Regex("""playback/v/([A-Za-z0-9]+)/""")

        val CLEAN_WORDS = listOf(
            "(Thai)", "อัพเดตตอนล่าสุด", "อัพเดตล่าสุด", "อัพเดตทุกตอน", "รวมทุกภาค", "ครบทุกตอน"
        )

        val RX_THAI_WORD = Regex("""thai""", RegexOption.IGNORE_CASE)
        val RX_GROUPS = Regex("""\([^)]*\)|\[[^\]]*\]|\{[^}]*\}""")
        val RX_ORDINAL_SEASON = Regex("""(\d+)(st|nd|rd|th)\s+season""", RegexOption.IGNORE_CASE)
        val RX_SEASON_EN = Regex("""season\s*(\d+)""", RegexOption.IGNORE_CASE)
        val RX_SEASON_TH = Regex("""ภาค\s*(\d+)""")
        val RX_SEASON_ALT_TH = Regex("""ซีซั่น\s*(\d+)(\s*-\s*\d+)?""")
        val RX_YEAR_TH = Regex("""ปี\s*(\d+)(\s*-\s*\d+)?""")
        val RX_PART_EN = Regex("""part\s*(\d+)""", RegexOption.IGNORE_CASE)
        val RX_DASH_BANG = Regex("""[-!]""")
        val RX_SEASON_TOKEN = Regex("""(?:^|\s)([sp]\d+)(?:$|\s)""")

        fun similarity(a: String, b: String): Double {
            val ta = a.split(" ").filter { it.isNotBlank() }.toSet()
            val tb = b.split(" ").filter { it.isNotBlank() }.toSet()
            if (ta.isEmpty() || tb.isEmpty()) return 0.0
            return ta.intersect(tb).size.toDouble() / ta.union(tb).size
        }

        fun seasonToken(cleaned: String): String? {
            return RX_SEASON_TOKEN.find(cleaned)?.groupValues?.get(1)
        }

        fun cleanTitle(raw: String): String {
            var t = raw
            for (w in NAME_SUFFIXES) t = t.replace(w, " ")
            for (w in CLEAN_WORDS) t = t.replace(w, " ")
            t = RX_THAI_WORD.replace(t, " ")
            t = RX_GROUPS.replace(t, " ")
            t = RX_ORDINAL_SEASON.replace(t, "s$1")
            t = RX_SEASON_EN.replace(t, "s$1")
            t = RX_SEASON_TH.replace(t, "s$1")
            t = RX_SEASON_ALT_TH.replace(t, "s$1")
            t = RX_YEAR_TH.replace(t, "p$1")
            t = RX_PART_EN.replace(t, "p$1")
            t = RX_DASH_BANG.replace(t, " ")
            return t.split(" ").filter { it.isNotBlank() }.joinToString(" ").lowercase()
        }
    }

    fun siteHeaders(referer: String? = null, xhr: Boolean = false): Map<String, String> {
        val h = linkedMapOf("User-Agent" to UA, "Accept" to "*/*")
        if (xhr) h["X-Requested-With"] = "XMLHttpRequest"
        if (referer != null) h["Referer"] = referer
        return h
    }

    suspend fun resolve(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val payload = runCatching { mapper.readTree(data) }.getOrNull() ?: return false
        val epId = payload.path("epId").asText("")
        if (epId.isBlank()) return false
        val label = if (payload.path("lang").asText(MARKER_SUB) == MARKER_DUB) "DUB" else "SUB"

        val fileId = resolveFileId(epId) ?: return false
        val masterUrl = "$FILE_BASE/file2/$fileId/"

        var master = fetchMaster(fileId)
        if (!master.startsWith("#EXTM3U")) {
            delay(1500)
            master = fetchMaster(fileId)
        }
        if (!master.startsWith("#EXTM3U")) {
            Log.d(TAG, "master playlist unavailable for $epId")
            return false
        }

        val linkName = "AnimeTH $label"
        val playHeaders = mapOf(
            "User-Agent" to UA,
            "Referer" to "$FILE_BASE/v2/$fileId",
            "Accept" to "*/*",
        )
        return try {
            val links = M3u8Helper.generateM3u8(linkName, masterUrl, "$FILE_BASE/", headers = playHeaders)
            if (links.isEmpty()) throw IllegalStateException("empty master")
            links.forEach(callback)
            true
        } catch (e: Exception) {
            Log.d(TAG, "m3u8 parse failed for $epId: ${e.message}")
            callback.invoke(
                newExtractorLink(
                    linkName,
                    "$label HLS (Adaptive)",
                    masterUrl,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.referer = "$FILE_BASE/v2/$fileId"
                    this.headers = playHeaders
                    this.quality = Qualities.Unknown.value
                }
            )
            true
        }
    }

    suspend fun resolveFileId(epId: String): String? {
        return runCatching {
            val baseJs = app.get(
                "$mainUrl/base/$epId/",
                headers = siteHeaders("$mainUrl/watch/$epId.html")
            ).text
            val sid = RX_PLAYBACK_SID.find(baseJs)?.groupValues?.get(1)
                ?: return@runCatching null
            delay(400)
            val page = app.get(
                "$STREAM_BASE/playback/v/$sid/",
                headers = siteHeaders("$mainUrl/")
            ).text
            FILE_ID_REGEX.find(page)?.groupValues?.get(1)
        }.onFailure { Log.d(TAG, "resolve failed for $epId: ${it.message}") }.getOrNull()
    }

    suspend fun fetchMaster(fileId: String): String {
        return runCatching {
            app.get(
                "$FILE_BASE/file2/$fileId/",
                headers = siteHeaders("$FILE_BASE/v2/$fileId"),
                timeout = 20_000L
            ).text
        }.getOrDefault("")
    }


}
