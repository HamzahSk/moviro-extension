package com.moviro

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.CancellationException
import java.net.URI

/** Both catalogue protocols share one published provider and preserve saved links. */
class TopcimaProvider(private val current: MainAPI, private val legacy: MainAPI) : MainAPI() {
    override var name = "Topcima"
    override var mainUrl: String
        get() = current.mainUrl
        set(value) { current.mainUrl = value }
    override var lang = "ar"
    override val hasMainPage = true
    override val hasDownloadSupport = current.hasDownloadSupport || legacy.hasDownloadSupport
    override val usesWebView = true
    override val supportedTypes = current.supportedTypes + legacy.supportedTypes
    override val getMainPageTimeoutMs = maxOf(current.getMainPageTimeoutMs ?: 30_000L, legacy.getMainPageTimeoutMs ?: 30_000L)
    override val searchTimeoutMs = maxOf(current.searchTimeoutMs ?: 30_000L, legacy.searchTimeoutMs ?: 30_000L)
    override val loadTimeoutMs = maxOf(current.loadTimeoutMs ?: 30_000L, legacy.loadTimeoutMs ?: 30_000L)
    override val loadLinksTimeoutMs = maxOf(current.loadLinksTimeoutMs ?: 30_000L, legacy.loadLinksTimeoutMs ?: 30_000L)

    private fun sections(api: MainAPI, prefix: String): List<MainPageData> =
        api.mainPage.ifEmpty { listOf(MainPageData(name = api.name, data = "", horizontalImages = false)) }
            .map { it.copy(name = "${it.name} ($prefix)", data = "$prefix::${it.data}") }

    override val mainPage get() = sections(current, "current") + sections(legacy, "legacy")

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        val api = if (request.data.startsWith("legacy::")) legacy else current
        return api.getMainPage(page, request.copy(data = request.data.substringAfter("::", request.data)))
    }

    override suspend fun search(query: String): List<SearchResponse> = search(query, 1).items

    override suspend fun search(query: String, page: Int): SearchResponseList {
        val first = attempt {
            if (page == 1) newSearchResponseList(current.search(query).orEmpty(), false) else newSearchResponseList(emptyList(), false)
        }
        val old = if (page == 1) attempt { legacy.search(query) }.orEmpty() else emptyList()
        val items = first?.items.orEmpty() + old
        return newSearchResponseList(items.distinctBy { it.url }, first?.hasNext ?: false)
    }

    override suspend fun load(url: String): LoadResponse? {
        val oldHost = runCatching { URI(legacy.mainUrl).host }.getOrNull()
        val inputHost = runCatching { URI(url).host }.getOrNull()
        val preferred = if (inputHost != null && inputHost == oldHost) legacy else current
        val fallback = if (preferred === legacy) current else legacy
        return attempt { preferred.load(url) } ?: fallback.load(url)
    }

    override suspend fun loadLinks(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        var found = false
        val capture: (ExtractorLink) -> Unit = { found = true; callback(it) }
        attempt { current.loadLinks(data, isCasting, subtitleCallback, capture) }
        if (!found) legacy.loadLinks(data, isCasting, subtitleCallback, capture)
        return found
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
