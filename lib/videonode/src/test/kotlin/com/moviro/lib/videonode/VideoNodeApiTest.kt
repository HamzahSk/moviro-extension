package com.moviro.lib.videonode

import com.lagradost.cloudstream3.utils.Qualities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoNodeApiTest {
    @Test fun parsesIframe3RefAndDropsQuery() {
        val ref = VideoNodeApi.parseRef("https://videonode.de/iframe3/p2p/2mUBBmhmPEAKpgUEf8yPYg?v=1")
        assertEquals("https://videonode.de", ref?.origin)
        assertEquals("p2p", ref?.host)
        assertEquals("2mUBBmhmPEAKpgUEf8yPYg", ref?.id)
    }

    @Test fun parsesMobileCastRefAndProtocolRelativeUrl() {
        assertEquals("cast", VideoNodeApi.parseRef("https://videonode.de/mobile/cast/AbC123_-x")?.host)
        assertEquals("hydrax", VideoNodeApi.parseRef("//videonode.de/iframe3/hydrax/E_vdW8g")?.host)
    }

    @Test fun rejectsForeignAndBlankUrls() {
        assertNull(VideoNodeApi.parseRef("https://example.com/watch/abc"))
        assertNull(VideoNodeApi.parseRef(""))
        assertNull(VideoNodeApi.parseRef("https://videonode.de/iframe3/p2p/"))
    }

    @Test fun playCdnSlugDropsCacheBusterQuery() {
        assertEquals(
            "MjFmZjBjY2E2ZWFmM2YyMaR7QSxnc7w",
            VideoNodeApi.playCdnSlug("https://playcdn.de/MjFmZjBjY2E2ZWFmM2YyMaR7QSxnc7w?cb=3"),
        )
        assertEquals("xyz_1-2", VideoNodeApi.playCdnSlug("https://playcdn.de/a/b/xyz_1-2"))
    }

    @Test fun classifiesEmbedBranches() {
        assertEquals(EmbedKind.PLAYCDN, VideoNodeApi.classifyEmbed("https://playcdn.de/abc?cb=3", "p2p"))
        assertEquals(EmbedKind.PLAYCDN, VideoNodeApi.classifyEmbed("https://stream.playcdn.de/x", "cast"))
        assertEquals(EmbedKind.HYDRAX_ABYSS, VideoNodeApi.classifyEmbed("https://abyssplayer.com/v/abc", "hydrax"))
        assertEquals(EmbedKind.HYDRAX_ABYSS, VideoNodeApi.classifyEmbed("https://playhydrax.com/v/abc", "cast"))
        assertEquals(EmbedKind.DIRECT_HLS, VideoNodeApi.classifyEmbed("https://cdn.example/master.m3u8?sig=1", "cast"))
        assertEquals(EmbedKind.SPA, VideoNodeApi.classifyEmbed("https://embed.example/watch/abc", "cast"))
        assertEquals(EmbedKind.UNKNOWN, VideoNodeApi.classifyEmbed("not a url", "p2p"))
    }

    @Test fun qualityComesFromVariantFilenameOnly() {
        // Shape of the live P2P verify response: a single 480p variant playlist.
        assertEquals(
            Qualities.P480.value,
            VideoNodeApi.qualityFromFileUrl("https://stream.playcdn.de/playlist/462b47af1eff1f1f2073692943e44359/2/480.m3u8?x=1"),
        )
        assertEquals(Qualities.P720.value, VideoNodeApi.qualityFromFileUrl("https://cdn.example/hls/720.m3u8"))
        assertEquals(Qualities.Unknown.value, VideoNodeApi.qualityFromFileUrl("https://cdn.example/hls/master.m3u8"))
        assertEquals(Qualities.Unknown.value, VideoNodeApi.qualityFromFileUrl("https://cdn.example/hls/playlist.m3u8?x=720"))
    }

    @Test fun originAndHostExtraction() {
        assertEquals("https://videonode.de", VideoNodeApi.originOf("https://videonode.de/iframe3/p2p/x?v=1"))
        assertEquals("playcdn.de", VideoNodeApi.hostOf("https://playcdn.de/abc"))
        assertNull(VideoNodeApi.hostOf("not a url"))
    }
}
