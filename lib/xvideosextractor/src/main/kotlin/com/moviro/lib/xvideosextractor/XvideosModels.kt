package com.moviro.lib.xvideosextractor

/** The four sexual-orientation modes the public site supports (aliases included). */
enum class XvideosMode(
    val id: String,
    val label: String,
    val homePath: String,
    /**
     * Whether the site's `/switch-sexual-orientation/<mode>/<from>` endpoint
     * accepts this mode. Verified on 11 Dec 2026: straight, gay and trans answer
     * 302 while lesbian answers 404 — Lesbian is a tag listing (`/tags/lesbian`),
     * not a site orientation.
     */
    val switchesOrientation: Boolean,
) {
    STRAIGHT("straight", "Straight", "/", true),
    GAY("gay", "Gay", "/gay", true),
    LESBIAN("lesbian", "Lesbian", "/tags/lesbian", false),
    TRANS("trans", "Trans", "/trans", true),
    ;

    /**
     * Listing path for a 1-based CloudStream page. The home listing starts at `/`
     * and continues at `/new/<n>`, so its page index differs from `/gay/<n>` and
     * `/tags/lesbian/<n>`, which start at 1.
     */
    fun pagePath(page: Int): String {
        val safePage = page.coerceAtLeast(1)
        if (safePage == 1) return homePath
        return when (this) {
            STRAIGHT -> "/new/${safePage - 1}"
            else -> "$homePath/${safePage - 1}"
        }
    }

    companion object {
        private val aliases = mapOf(
            "hetero" to STRAIGHT,
            "str" to STRAIGHT,
            "default" to STRAIGHT,
            "normal" to STRAIGHT,
            "homosexual" to GAY,
            "lez" to LESBIAN,
            "lesbi" to LESBIAN,
            "shemale" to TRANS,
            "tranny" to TRANS,
            "transgender" to TRANS,
        )

        fun fromId(value: String?): XvideosMode {
            val normalized = value?.trim()?.lowercase()?.replace(Regex("[\\s_-]+"), "").orEmpty()
            return entries.firstOrNull { it.id == normalized }
                ?: aliases[normalized]
                ?: STRAIGHT
        }
    }
}

data class XvideosListingItem(
    val eid: String,
    val numericId: Long?,
    val url: String,
    val title: String,
    val thumbnail: String?,
    val duration: String?,
    val durationSeconds: Int?,
    val views: Long?,
    val uploader: String?,
    val videoPreview: String? = null,
)

data class XvideosListing(
    val items: List<XvideosListingItem>,
    val page: Int,
    val totalPages: Int?,
    val hasNext: Boolean,
)

data class XvideosPagination(
    val page: Int,
    val totalPages: Int?,
    val nextPageUrl: String?,
) {
    val hasNext: Boolean get() = nextPageUrl != null
}

data class XvideosHlsVariant(
    val url: String,
    val quality: String,
    val height: Int?,
    val bandwidth: Long?,
)

data class XvideosStreams(
    val hlsUrl: String?,
    val hlsVariants: List<XvideosHlsVariant>,
    val mp4High: String?,
    val mp4Low: String?,
) {
    val isEmpty: Boolean get() = hlsUrl.isNullOrBlank() && mp4High.isNullOrBlank() && mp4Low.isNullOrBlank()
}

data class XvideosPlayerConfig(
    val title: String?,
    val eid: String?,
    val uploader: String?,
    val numericId: Long?,
    val thumbnail: String?,
    val mp4Low: String?,
    val mp4High: String?,
    val hls: String?,
)

data class XvideosVideoDetail(
    val url: String,
    val title: String,
    val description: String?,
    val durationSeconds: Int?,
    val thumbnail: String?,
    val uploader: String?,
    val views: Long?,
    val tags: List<String>,
    val eid: String?,
    val numericId: Long?,
    val player: XvideosPlayerConfig,
    val streams: XvideosStreams,
    val related: List<XvideosListingItem>,
)
