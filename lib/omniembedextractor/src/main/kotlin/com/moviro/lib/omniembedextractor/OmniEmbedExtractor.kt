package com.moviro.lib.omniembedextractor

import com.moviro.lib.amazonextractor.AmazonExtractor
import com.moviro.lib.bloggerextractor.BloggerExtractor
import com.moviro.lib.buzzheavierextractor.BuzzheavierExtractor
import com.moviro.lib.doodextractor.DoodExtractor
import com.moviro.lib.fastreamextractor.FastreamExtractor
import com.moviro.lib.filemoonextractor.FilemoonExtractor
import com.moviro.lib.fusevideoextractor.FusevideoExtractor
import com.moviro.lib.kwikextractor.KwikExtractor
import com.moviro.lib.luluextractor.LuluExtractor
import com.moviro.lib.mixdropextractor.MixDropExtractor
import com.moviro.lib.mp4uploadextractor.Mp4uploadExtractor
import com.moviro.lib.okruextractor.OkruExtractor
import com.moviro.lib.pixeldrainextractor.PixelDrainExtractor
import com.moviro.lib.rumbleextractor.RumbleExtractor
import com.moviro.lib.sendvidextractor.SendvidExtractor
import com.moviro.lib.sibnetextractor.SibnetExtractor
import com.moviro.lib.streamdavextractor.StreamDavExtractor
import com.moviro.lib.streamhubextractor.StreamHubExtractor
import com.moviro.lib.streamlareextractor.StreamlareExtractor
import com.moviro.lib.streamplayextractor.StreamPlayExtractor
import com.moviro.lib.streamsilkextractor.StreamSilkExtractor
import com.moviro.lib.streamtapeextractor.StreamTapeExtractor
import com.moviro.lib.streamupextractor.StreamupExtractor
import com.moviro.lib.streamwishextractor.StreamWishExtractor
import com.moviro.lib.upstreamextractor.UpstreamExtractor
import com.moviro.lib.uqloadextractor.UqloadExtractor
import com.moviro.lib.vidbomextractor.VidBomExtractor
import com.moviro.lib.vidguardextractor.VidGuardExtractor
import com.moviro.lib.vidhideextractor.VidHideExtractor
import com.moviro.lib.vidmolyextractor.VidMolyExtractor
import com.moviro.lib.vidoextractor.VidoExtractor
import com.moviro.lib.vkextractor.VkExtractor
import com.moviro.lib.voeextractor.VoeExtractor
import com.moviro.lib.vudeoextractor.VudeoExtractor
import com.moviro.lib.core.MediaTrack
import com.moviro.lib.core.StreamResult
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.OkHttpClient

private const val TAG = "OmniEmbedExtractor"
private const val USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36"

private enum class EmbedType {
    OKRU,
    VK,
    DOOD,
    STREAMTAPE,
    MP4UPLOAD,
    STREAMWISH,
    FILEMOON,
    KWIK,

    // Tier 1: Simple extractors
    VOE,
    STREAMLARE,
    STREAMHUB,
    VIDGUARD,
    SENDVID,
    STREAMDAV,
    STREAMSILK,
    VIDO,
    VUDEO,
    UPSTREAM,
    SIBNET,
    RUMBLE,
    AMAZON,
    FUSEVIDEO,
    LULU,
    BUZZHEAVIER,
    FASTREAM,
    VIDBOM,
    PIXELDRAIN,
    MIXDROP,

    // Tier 2: Suspend extractors
    VIDMOLY,
    VIDHIDE,
    STREAMPLAY,
    STREAMUP,
    UQLOAD,
    BLOGGER,
    UNKNOWN,
}

private val EMBED_DOMAIN_MAP = mapOf(
    // VK-family
    "ok.ru" to EmbedType.OKRU,
    "vk.com" to EmbedType.VK,
    // Doodstream
    "doodstream.com" to EmbedType.DOOD,
    "dood.wf" to EmbedType.DOOD,
    "doodstream" to EmbedType.DOOD,
    // Streamtape
    "streamtape.com" to EmbedType.STREAMTAPE,
    "streamtape.net" to EmbedType.STREAMTAPE,
    // Mp4Upload
    "mp4upload.com" to EmbedType.MP4UPLOAD,
    // StreamWish (+ mirrors)
    "streamwish.com" to EmbedType.STREAMWISH,
    "niramirus.com" to EmbedType.STREAMWISH,
    "medixiru.com" to EmbedType.STREAMWISH,
    // Filemoon
    "filemoon.sx" to EmbedType.FILEMOON,
    "filemoon.to" to EmbedType.FILEMOON,
    // Kwik
    "kwik.cx" to EmbedType.KWIK,
    // Tier 1: Simple extractors
    "voe.sx" to EmbedType.VOE,
    "voe.to" to EmbedType.VOE,
    "voe.sg" to EmbedType.VOE,
    "voe.pm" to EmbedType.VOE,
    "voe.sh" to EmbedType.VOE,
    "voe.st" to EmbedType.VOE,
    "voe.cloud" to EmbedType.VOE,
    "streamlare.com" to EmbedType.STREAMLARE,
    "slwatch.co" to EmbedType.STREAMLARE,
    "streamhub.gg" to EmbedType.STREAMHUB,
    "vidguard.app" to EmbedType.VIDGUARD,
    "vidguard.io" to EmbedType.VIDGUARD,
    "vgf.play" to EmbedType.VIDGUARD,
    "sendvid.com" to EmbedType.SENDVID,
    "streamdav.com" to EmbedType.STREAMDAV,
    "streamsilk.com" to EmbedType.STREAMSILK,
    "vido.lol" to EmbedType.VIDO,
    "vidoza.net" to EmbedType.VIDO,
    "vudeo.co" to EmbedType.VUDEO,
    "upstream.to" to EmbedType.UPSTREAM,
    "sibnet.ru" to EmbedType.SIBNET,
    "rumble.com" to EmbedType.RUMBLE,
    "amazon.com" to EmbedType.AMAZON,
    "fusevideo.com" to EmbedType.FUSEVIDEO,
    "luluvdo.com" to EmbedType.LULU,
    "buzzheavier.com" to EmbedType.BUZZHEAVIER,
    "fastream.to" to EmbedType.FASTREAM,
    "vidbom.com" to EmbedType.VIDBOM,
    "vidbem.com" to EmbedType.VIDBOM,
    "vidbm.com" to EmbedType.VIDBOM,
    "vedpom.com" to EmbedType.VIDBOM,
    "pixeldrain.com" to EmbedType.PIXELDRAIN,
    "mixdrop.ag" to EmbedType.MIXDROP,
    "mixdrop.co" to EmbedType.MIXDROP,
    "mixdrop.to" to EmbedType.MIXDROP,
    // Tier 2: Suspend extractors
    "vidmoly.to" to EmbedType.VIDMOLY,
    "vidmoly.biz" to EmbedType.VIDMOLY,
    "vidhide.com" to EmbedType.VIDHIDE,
    "streamplay.co.in" to EmbedType.STREAMPLAY,
    "streamup.cc" to EmbedType.STREAMUP,
    "uqload.co" to EmbedType.UQLOAD,
    "uqload.is" to EmbedType.UQLOAD,
    "blogger.com" to EmbedType.BLOGGER,
    "bp.blogspot.com" to EmbedType.BLOGGER,
)

/**
 * Universal embed video extractor that detects the embed domain from a URL and
 * delegates to the appropriate per-host extractor.
 *
 * Supported embed domains:
 * - ok.ru, vk.com → OkruExtractor / VkExtractor
 * - doodstream.*, dood.wf → DoodExtractor
 * - streamtape.com, streamtape.net → StreamTapeExtractor
 * - mp4upload.com → Mp4uploadExtractor
 * - streamwish.com, niramirus.com, medixiru.com → StreamWishExtractor
 * - filemoon.sx, filemoon.to → FilemoonExtractor
 * - kwik.cx → KwikExtractor
 * - voe.sx, voe.to, etc. → VoeExtractor
 * - streamlare.com, slwatch.co → StreamlareExtractor
 * - streamhub.gg → StreamHubExtractor
 * - vidguard.app, vidguard.io → VidGuardExtractor
 * - sendvid.com → SendvidExtractor
 * - streamdav.com → StreamDavExtractor
 * - streamsilk.com → StreamSilkExtractor
 * - vido.lol, vidoza.net → VidoExtractor
 * - vudeo.co → VudeoExtractor
 * - upstream.to → UpstreamExtractor
 * - sibnet.ru → SibnetExtractor
 * - rumble.com → RumbleExtractor
 * - amazon.com → AmazonExtractor
 * - fusevideo.com → FusevideoExtractor
 * - luluvdo.com → LuluExtractor
 * - buzzheavier.com → BuzzheavierExtractor
 * - fastream.to → FastreamExtractor
 * - vidbom.com, vidbem.com, vidbm.com, vedpom.com → VidBomExtractor
 * - pixeldrain.com → PixelDrainExtractor
 * - mixdrop.ag, mixdrop.co, mixdrop.to → MixDropExtractor
 * - vidmoly.to, vidmoly.biz → VidMolyExtractor
 * - vidhide.com → VidHideExtractor
 * - streamplay.co.in → StreamPlayExtractor
 * - streamup.cc → StreamupExtractor
 * - uqload.co, uqload.is → UqloadExtractor
 * - blogger.com, bp.blogspot.com → BloggerExtractor
 */
class OmniEmbedExtractor(
    private val client: OkHttpClient = com.moviro.lib.core.extractorClient,
    private val headers: Headers = com.moviro.lib.core.commonEmptyHeaders,
) : com.moviro.lib.core.StreamExtractor() {
    override val name = "OmniEmbed"
    override val mainUrl = ""
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        OmniEmbedExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).extractVideos(url, "", emptyList())

    // Lazy-initialized per-host extractors
    // Original extractors
    private val okruExtractor by lazy { OkruExtractor(client, headers) }
    private val vkExtractor by lazy { VkExtractor(client, headers) }
    private val doodExtractor by lazy { DoodExtractor(client) }
    private val streamtapeExtractor by lazy { StreamTapeExtractor(client) }
    private val mp4uploadExtractor by lazy { Mp4uploadExtractor(client) }
    private val streamwishExtractor by lazy { StreamWishExtractor(client, headers) }
    private val filemoonExtractor by lazy { FilemoonExtractor(client) }
    private val kwikExtractor by lazy { KwikExtractor(client, headers) }

    // Tier 1: Simple extractors
    private val voeExtractor by lazy { VoeExtractor(client, headers) }
    private val streamlareExtractor by lazy { StreamlareExtractor(client) }
    private val streamHubExtractor by lazy { StreamHubExtractor(client) }
    private val vidGuardExtractor by lazy { VidGuardExtractor(client) }
    private val sendvidExtractor by lazy { SendvidExtractor(client, headers) }
    private val streamDavExtractor by lazy { StreamDavExtractor(client) }
    private val streamSilkExtractor by lazy { StreamSilkExtractor(client, headers) }
    private val vidoExtractor by lazy { VidoExtractor(client) }
    private val vudeoExtractor by lazy { VudeoExtractor(client) }
    private val upstreamExtractor by lazy { UpstreamExtractor(client) }
    private val sibnetExtractor by lazy { SibnetExtractor(client) }
    private val rumbleExtractor by lazy { RumbleExtractor(client, headers) }
    private val amazonExtractor by lazy { AmazonExtractor(client) }
    private val fusevideoExtractor by lazy { FusevideoExtractor(client, headers) }
    private val luluExtractor by lazy { LuluExtractor(client, headers) }
    private val buzzheavierExtractor by lazy { BuzzheavierExtractor(client, headers) }
    private val fastreamExtractor by lazy { FastreamExtractor(client, headers) }
    private val vidBomExtractor by lazy { VidBomExtractor(client) }
    private val pixelDrainExtractor by lazy { PixelDrainExtractor() }
    private val mixDropExtractor by lazy { MixDropExtractor(client) }

    // Tier 2: Suspend extractors (use runBlocking)
    private val vidMolyExtractor by lazy { VidMolyExtractor(client, headers) }
    private val vidHideExtractor by lazy { VidHideExtractor(client, headers) }
    private val streamPlayExtractor by lazy { StreamPlayExtractor(client, headers) }
    private val streamupExtractor by lazy { StreamupExtractor(client) }
    private val uqloadExtractor by lazy { UqloadExtractor(client) }
    private val bloggerExtractor by lazy { BloggerExtractor(client) }

    /**
     * Detect the embed type from a URL and extract videos.
     *
     * @param embedUrl the third-party embed URL
     * @param qualityLabel the quality label prefix for the extracted videos
     * @param subtitles subtitle tracks to attach to the extracted videos
     * @return a list of [StreamResult] objects, or empty if extraction fails
     */
    fun extractVideos(
        embedUrl: String,
        qualityLabel: String,
        subtitles: List<MediaTrack>,
    ): List<StreamResult> {
        val embedType = detectEmbedType(embedUrl)

        return try {
            when (embedType) {
                // Original extractors
                EmbedType.OKRU -> extractFromOkru(embedUrl, qualityLabel)
                EmbedType.VK -> extractFromVk(embedUrl, qualityLabel)
                EmbedType.DOOD -> extractFromDood(embedUrl, qualityLabel)
                EmbedType.STREAMTAPE -> extractFromStreamtape(embedUrl, qualityLabel)
                EmbedType.MP4UPLOAD -> extractFromMp4upload(embedUrl, qualityLabel)
                EmbedType.STREAMWISH -> extractFromStreamwish(embedUrl, qualityLabel)
                EmbedType.FILEMOON -> extractFromFilemoon(embedUrl, qualityLabel)
                EmbedType.KWIK -> extractFromKwik(embedUrl, qualityLabel, subtitles)
                // Tier 1: Simple extractors
                EmbedType.VOE -> extractFromVoe(embedUrl, qualityLabel)
                EmbedType.STREAMLARE -> extractFromStreamlare(embedUrl, qualityLabel)
                EmbedType.STREAMHUB -> extractFromStreamhub(embedUrl, qualityLabel)
                EmbedType.VIDGUARD -> extractFromVidguard(embedUrl, qualityLabel)
                EmbedType.SENDVID -> extractFromSendvid(embedUrl, qualityLabel)
                EmbedType.STREAMDAV -> extractFromStreamdav(embedUrl, qualityLabel)
                EmbedType.STREAMSILK -> extractFromStreamsilk(embedUrl, qualityLabel)
                EmbedType.VIDO -> extractFromVido(embedUrl, qualityLabel)
                EmbedType.VUDEO -> extractFromVudeo(embedUrl, qualityLabel)
                EmbedType.UPSTREAM -> extractFromUpstream(embedUrl, qualityLabel)
                EmbedType.SIBNET -> extractFromSibnet(embedUrl, qualityLabel)
                EmbedType.RUMBLE -> extractFromRumble(embedUrl, qualityLabel)
                EmbedType.AMAZON -> extractFromAmazon(embedUrl, qualityLabel)
                EmbedType.FUSEVIDEO -> extractFromFusevideo(embedUrl, qualityLabel)
                EmbedType.LULU -> extractFromLulu(embedUrl, qualityLabel)
                EmbedType.BUZZHEAVIER -> extractFromBuzzheavier(embedUrl, qualityLabel)
                EmbedType.FASTREAM -> extractFromFastream(embedUrl, qualityLabel)
                EmbedType.VIDBOM -> extractFromVidbom(embedUrl)
                EmbedType.PIXELDRAIN -> extractFromPixeldrain(embedUrl, qualityLabel)
                EmbedType.MIXDROP -> extractFromMixdrop(embedUrl, qualityLabel)
                // Tier 2: Suspend extractors
                EmbedType.VIDMOLY -> extractFromVidmoly(embedUrl, qualityLabel)
                EmbedType.VIDHIDE -> extractFromVidhide(embedUrl, qualityLabel)
                EmbedType.STREAMPLAY -> extractFromStreamplay(embedUrl, qualityLabel)
                EmbedType.STREAMUP -> extractFromStreamup(embedUrl, qualityLabel)
                EmbedType.UQLOAD -> extractFromUqload(embedUrl, qualityLabel)
                EmbedType.BLOGGER -> extractFromBlogger(embedUrl, qualityLabel, subtitles)
                EmbedType.UNKNOWN -> {

                    emptyList()
                }
            }
        } catch (e: Exception) {

            emptyList()
        }
    }

    private fun detectEmbedType(url: String): EmbedType {
        val host = try {
            java.net.URI(url).host?.lowercase() ?: ""
        } catch (_: Exception) {
            url.substringAfter("://").substringBefore("/").substringBefore("?").lowercase()
        }

        for ((domain, type) in EMBED_DOMAIN_MAP) {
            if (host == domain || host.endsWith(".$domain")) {
                return type
            }
        }
        return EmbedType.UNKNOWN
    }

    // ============================== Original extractors ==============================

    // ============================== OKRU ==============================

    private fun extractFromOkru(embedUrl: String, qualityLabel: String): List<StreamResult> = runBlocking {
        okruExtractor.resolveStreams(embedUrl, prefix = qualityLabel)
    }

    // ============================== VK ==============================

    private fun extractFromVk(embedUrl: String, qualityLabel: String): List<StreamResult> = runBlocking {
        vkExtractor.resolveStreams(embedUrl, prefix = qualityLabel)
    }

    // ============================== DOODSTREAM ==============================

    private fun extractFromDood(embedUrl: String, qualityLabel: String): List<StreamResult> = doodExtractor.resolveStreams(embedUrl, quality = qualityLabel)

    // ============================== STREAMTAPE ==============================

    private fun extractFromStreamtape(embedUrl: String, qualityLabel: String): List<StreamResult> = streamtapeExtractor.resolveStreams(embedUrl, quality = qualityLabel)

    // ============================== MP4UPLOAD ==============================

    private fun extractFromMp4upload(embedUrl: String, qualityLabel: String): List<StreamResult> {
        val mp4Headers = Headers.Builder()
            .set("Referer", "https://mp4upload.com/")
            .build()
        return mp4uploadExtractor.resolveStreams(embedUrl, mp4Headers, prefix = qualityLabel)
    }

    // ============================== STREAMWISH ==============================

    private fun extractFromStreamwish(embedUrl: String, qualityLabel: String): List<StreamResult> = runBlocking {
        streamwishExtractor.resolveStreams(embedUrl, prefix = qualityLabel)
    }

    // ============================== FILEMOON ==============================

    private fun extractFromFilemoon(embedUrl: String, qualityLabel: String): List<StreamResult> {
        val fmHeaders = Headers.Builder()
            .set("Referer", embedUrl)
            .set("User-Agent", USER_AGENT)
            .build()
        return filemoonExtractor.resolveStreams(embedUrl, prefix = "$qualityLabel ", headers = fmHeaders)
    }

    // ============================== KWIK ==============================

    private fun extractFromKwik(
        embedUrl: String,
        qualityLabel: String,
        subtitles: List<MediaTrack>,
    ): List<StreamResult> = kwikExtractor.resolveStreams(
        url = embedUrl,
        prefix = qualityLabel,
        subtitleList = subtitles,
    )

    // ============================== Tier 1: Simple extractors ==============================

    // ============================== VOE ==============================

    private fun extractFromVoe(embedUrl: String, qualityLabel: String): List<StreamResult> = voeExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== STREAMLARE ==============================

    private fun extractFromStreamlare(embedUrl: String, qualityLabel: String): List<StreamResult> = streamlareExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== STREAMHUB ==============================

    private fun extractFromStreamhub(embedUrl: String, qualityLabel: String): List<StreamResult> = streamHubExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== VIDGUARD ==============================

    private fun extractFromVidguard(embedUrl: String, qualityLabel: String): List<StreamResult> = vidGuardExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== SENDVID ==============================

    private fun extractFromSendvid(embedUrl: String, qualityLabel: String): List<StreamResult> = sendvidExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== STREAMDAV ==============================

    private fun extractFromStreamdav(embedUrl: String, qualityLabel: String): List<StreamResult> = streamDavExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== STREAMSILK ==============================

    private fun extractFromStreamsilk(embedUrl: String, qualityLabel: String): List<StreamResult> = streamSilkExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== VIDO ==============================

    private fun extractFromVido(embedUrl: String, qualityLabel: String): List<StreamResult> = vidoExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== VUDEO ==============================

    private fun extractFromVudeo(embedUrl: String, qualityLabel: String): List<StreamResult> = vudeoExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== UPSTREAM ==============================

    private fun extractFromUpstream(embedUrl: String, qualityLabel: String): List<StreamResult> = upstreamExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== SIBNET ==============================

    private fun extractFromSibnet(embedUrl: String, qualityLabel: String): List<StreamResult> = sibnetExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== RUMBLE ==============================

    private fun extractFromRumble(embedUrl: String, qualityLabel: String): List<StreamResult> = rumbleExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== AMAZON ==============================

    private fun extractFromAmazon(embedUrl: String, qualityLabel: String): List<StreamResult> = amazonExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== FUSEVIDEO ==============================

    private fun extractFromFusevideo(embedUrl: String, qualityLabel: String): List<StreamResult> = fusevideoExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== LULU ==============================

    private fun extractFromLulu(embedUrl: String, qualityLabel: String): List<StreamResult> = luluExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== BUZZHEAVIER ==============================

    private fun extractFromBuzzheavier(embedUrl: String, qualityLabel: String): List<StreamResult> = buzzheavierExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== FASTREAM ==============================

    private fun extractFromFastream(embedUrl: String, qualityLabel: String): List<StreamResult> = fastreamExtractor.resolveStreams(embedUrl, prefix = "$qualityLabel ")

    // ============================== VIDBOM ==============================

    private fun extractFromVidbom(embedUrl: String): List<StreamResult> = vidBomExtractor.resolveStreams(embedUrl)

    // ============================== PIXELDRAIN ==============================

    private fun extractFromPixeldrain(embedUrl: String, qualityLabel: String): List<StreamResult> = pixelDrainExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== MIXDROP ==============================

    private fun extractFromMixdrop(embedUrl: String, qualityLabel: String): List<StreamResult> = mixDropExtractor.resolveStreams(embedUrl, prefix = qualityLabel)

    // ============================== Tier 2: Suspend extractors ==============================

    // ============================== VIDMOLY ==============================

    private fun extractFromVidmoly(embedUrl: String, qualityLabel: String): List<StreamResult> = runBlocking {
        vidMolyExtractor.resolveStreams(embedUrl, prefix = qualityLabel)
    }

    // ============================== VIDHIDE ==============================

    private fun extractFromVidhide(embedUrl: String, qualityLabel: String): List<StreamResult> = runBlocking {
        vidHideExtractor.resolveStreams(embedUrl, videoNameGen = { quality -> "$qualityLabel VidHide - $quality" })
    }

    // ============================== STREAMPLAY ==============================

    private fun extractFromStreamplay(embedUrl: String, qualityLabel: String): List<StreamResult> = runBlocking {
        streamPlayExtractor.resolveStreams(embedUrl, prefix = qualityLabel)
    }

    // ============================== STREAMUP ==============================

    private fun extractFromStreamup(embedUrl: String, qualityLabel: String): List<StreamResult> = runBlocking {
        streamupExtractor.getStreamsFromUrl(embedUrl, headers, qualityLabel)
    }

    // ============================== UQLOAD ==============================

    private fun extractFromUqload(embedUrl: String, qualityLabel: String): List<StreamResult> = runBlocking {
        uqloadExtractor.resolveStreams(embedUrl, prefix = qualityLabel)
    }

    // ============================== BLOGGER ==============================

    private fun extractFromBlogger(
        embedUrl: String,
        qualityLabel: String,
        subtitles: List<MediaTrack>,
    ): List<StreamResult> = runBlocking {
        bloggerExtractor.resolveStreams(embedUrl, headers, suffix = qualityLabel)
    }
}
