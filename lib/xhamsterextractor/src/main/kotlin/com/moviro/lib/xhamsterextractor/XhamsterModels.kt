package com.moviro.lib.xhamsterextractor

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Content modes exposed by xhamster.com. The site keeps the preference in the
 * `x_content_preference_index` cookie *and* in the path prefix; both have to
 * match, otherwise a stale cookie can leak the previous mode into the response.
 */
enum class XhamsterMode(
    val id: String,
    val label: String,
    /** Value of the `x_content_preference_index` cookie. */
    val cookieValue: String,
    /** Path prefix for listings and search (`""` for the straight site). */
    val path: String,
) {
    STRAIGHT("straight", "Straight", "straight", ""),
    GAY("gay", "Gay", "gay", "/gay"),
    SHEMALE("shemale", "Transgender", "shemale", "/shemale"),
    ;

    /** `https://xhamster.com`, `https://xhamster.com/gay`, ... */
    val baseUrl: String get() = XhamsterUrls.SITE + path

    companion object {
        private val aliases = mapOf(
            "hetero" to STRAIGHT,
            "heteroseksual" to STRAIGHT,
            "normal" to STRAIGHT,
            "str" to STRAIGHT,
            "default" to STRAIGHT,
            "homo" to GAY,
            "homoseksual" to GAY,
            "homosexual" to GAY,
            "trans" to SHEMALE,
            "transgender" to SHEMALE,
            "transsexual" to SHEMALE,
            "tranny" to SHEMALE,
            "ladyboy" to SHEMALE,
        )

        fun fromId(value: String?): XhamsterMode {
            val normalized = value?.trim()?.lowercase()?.replace(Regex("[\\s_-]+"), "").orEmpty()
            return entries.firstOrNull { it.id == normalized }
                ?: aliases[normalized]
                ?: STRAIGHT
        }

        /** Orientation of a video/detail URL (`/gay/videos/...` belongs to gay mode). */
        fun inferFromUrl(url: String?): XhamsterMode {
            val path = url?.toHttpUrlOrNull()?.encodedPath
                ?: url.orEmpty().substringAfter("xhamster.com", "")
            return when {
                path.startsWith("/gay/") || path == "/gay" -> GAY
                path.startsWith("/shemale/") || path == "/shemale" -> SHEMALE
                else -> STRAIGHT
            }
        }
    }
}

object XhamsterUrls {
    const val SITE = "https://xhamster.com"
    const val USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Cookie the site sets on the first visit; sending it skips the consent banner. */
    const val CONSENT_COOKIE =
        "cookie_accept_v2=%7B%22e%22%3A1%2C%22f%22%3A1%2C%22t%22%3A1%2C%22a%22%3A1%7D"

    /**
     * Fresh-videos listing. The site paginates listings as a path suffix
     * (`/newest/2`, `/gay/newest/2`); `?page=N` is ignored by the server and
     * returns page 1 again, so it is never used here.
     */
    fun listingUrl(mode: XhamsterMode, page: Int, path: String = "/"): String {
        val safePage = page.coerceAtLeast(1)
        val base = SITE + mode.path
        val suffix = when {
            path.isBlank() || path == "/" -> "/newest"
            path.startsWith("/") -> path
            else -> "/$path"
        }
        val url = (base + suffix).trimEnd('/')
        return if (safePage > 1) "$url/$safePage" else url
    }

    fun searchUrl(mode: XhamsterMode, query: String, page: Int = 1, sort: String? = null): String {
        // Encode the whole query as one path segment: spaces become %20 and `&`/`#`/`?`
        // stay inside the segment instead of turning into query or fragment markers.
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        val builder = "${mode.baseUrl}/search/$encoded".toHttpUrlOrNull()!!.newBuilder()
        if (page > 1) builder.addQueryParameter("page", page.toString())
        if (!sort.isNullOrBlank()) builder.addQueryParameter("sort", sort)
        return builder.build().toString()
    }

    fun videoUrl(hashOrId: String, mode: XhamsterMode = XhamsterMode.STRAIGHT): String =
        "${mode.baseUrl}/videos/${hashOrId.trim()}"

    fun relatedApiUrl(id: String): String =
        "$SITE/api/front/player/video-list/${encodeSegment(id)}?preferredLang=en"

    private fun encodeSegment(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** True when the URL is a public xhamster.com page (mirror hosts are not supported). */
    fun isSiteUrl(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "https" && parsed.scheme != "http") return false
        val host = parsed.host.lowercase()
        return host == "xhamster.com" ||
            host.endsWith(".xhamster.com") ||
            Regex("""^xhamster\d+\.(com|desi|one)$""").matches(host)
    }

    fun videoPathFrom(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        val path = parsed.encodedPath
        return when {
            path.startsWith("/videos/") || path.startsWith("/embed/") || path.endsWith("/xembed.php") -> path
            else -> null
        }
    }
}

data class XhamsterListingItem(
    val eid: String,
    val url: String,
    val title: String,
    val thumbnail: String? = null,
    val durationSeconds: Int? = null,
    val views: Long? = null,
    val uploader: String? = null,
    val quality: String? = null,
    /** Validated catalogue video only; upstream SearchResponse cannot transport it yet. */
    val videoPreview: String? = null,
)

data class XhamsterListing(
    val items: List<XhamsterListingItem>,
    val page: Int,
    val hasNext: Boolean,
    val nextPageUrl: String? = null,
)

enum class XhamsterStreamType { HLS, MP4 }

data class XhamsterStream(
    val url: String,
    val type: XhamsterStreamType,
    val quality: String,
    val label: String,
    val height: Int? = null,
    val source: String = "xplayer",
) {
    /** Height parsed from the label/quality when the site did not give one. */
    val resolvedHeight: Int?
        get() = height ?: Regex("""(\d{3,4})""").find(quality)?.groupValues?.get(1)?.toIntOrNull()
}

data class XhamsterHlsVariant(
    val url: String,
    val quality: String,
    val height: Int?,
    val bandwidth: Long?,
    val codecs: String? = null,
)

data class XhamsterVideoDetail(
    val url: String,
    val idHash: String?,
    val numericId: String?,
    val title: String,
    val description: String? = null,
    val durationSeconds: Int? = null,
    val thumbnail: String? = null,
    val previewThumbnail: String? = null,
    val views: Long? = null,
    val uploadedAgo: String? = null,
    val orientation: String? = null,
    val tags: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val pornstars: List<String> = emptyList(),
    val uploader: String? = null,
    val uploaderUrl: String? = null,
    val streams: List<XhamsterStream> = emptyList(),
    val hlsVariants: List<XhamsterHlsVariant> = emptyList(),
    val related: List<XhamsterListingItem> = emptyList(),
    /** Page-declared download template; kept for diagnostics, never used as a playback link. */
    val downloadUrl: String? = null,
)
