package com.moviro.lib.majorplay

import android.util.Log
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.nicehttp.JsonAsString
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Adds MajorPlay/Pentos's short-lived master token to every playlist, init-map and segment request
 * in the token's path scope, regardless of the CDN hostname. It can renew the token through the
 * source site's claim/redeem API when a token expires or the CDN returns 401/403.
 *
 * The host provider is responsible for obtaining the session metadata (usually from the page's
 * own player) and registering it with [registerSession]. This resolver owns only MajorPlay's
 * signed-HLS protocol; it does not assume how any source site obtains its session or Turnstile
 * result.
 */
class MajorPlayStreamResolver {
    private class StreamSession(
        masterUrl: HttpUrl,
        var claim: String?,
        var redeemUrl: String?,
        var renewalToken: String?,
        var progressToken: String?,
        val userAgent: String?,
        val cookie: String?,
        val sourceOrigin: String,
        val sourceReferer: String,
    ) {
        @Volatile var pathPrefix: String = masterUrl.encodedPath.substringBeforeLast("/") + "/"
        @Volatile var query: String = masterUrl.encodedQuery.orEmpty()
        @Volatile var lastRefreshAt = 0L
        val canRefresh get() = claim != null || renewalToken != null

        /** Expiry is encoded in the signed `t` query, when present. */
        val expiresAt: Long
            get() = MajorPlayUrlSigner.expiryEpochSeconds(query)

        fun covers(url: HttpUrl) = MajorPlayUrlSigner.covers(pathPrefix, url)
        fun sign(request: Request, withQuery: String) = MajorPlayUrlSigner.addQuery(request, withQuery)
    }

    private val sessions = ConcurrentHashMap<String, StreamSession>()

    /**
     * Associate a returned master HLS URL with its renewal credentials.
     *
     * [sourceOrigin] and [sourceReferer] must be the source site's origin and player-page URL;
     * they are used only for same-site claim/redeem requests. Never log or persist [data].
     */
    fun registerSession(
        streamUrl: String,
        data: JSONObject?,
        userAgent: String?,
        cookie: String?,
        sourceOrigin: String,
        sourceReferer: String,
    ) {
        val master = streamUrl.toHttpUrlOrNull() ?: return
        sessions[streamUrl] = StreamSession(
            masterUrl = master,
            claim = data?.optString("claim")?.ifBlank { null },
            redeemUrl = data?.optString("redeemUrl")?.ifBlank { null },
            renewalToken = data?.optString("renewalToken")?.ifBlank { null },
            progressToken = data?.optString("progressToken")?.ifBlank { null },
            userAgent = userAgent,
            cookie = cookie,
            sourceOrigin = sourceOrigin.trimEnd('/'),
            sourceReferer = sourceReferer,
        )
    }

    /** Return the OkHttp interceptor for a registered master playlist. */
    fun getVideoInterceptor(extractorLink: ExtractorLink): Interceptor? {
        val session = sessions[extractorLink.url] ?: run {
            val master = extractorLink.url.toHttpUrlOrNull() ?: return null
            StreamSession(master, null, null, null, null, null, null, "", "")
        }
        if (session.query.isBlank()) return null
        return Interceptor { chain -> interceptStream(chain, session) }
    }

    private fun interceptStream(chain: Interceptor.Chain, session: StreamSession): Response {
        val request = chain.request()
        if (!session.covers(request.url)) return chain.proceed(request)
        if (session.canRefresh && session.expiresAt - nowSec() < TOKEN_REFRESH_MARGIN_SEC) {
            refreshStreamToken(session, usedQuery = null)
        }
        val used = session.query
        val response = chain.proceed(session.sign(request, used))
        if (response.code != 401 && response.code != 403) return response
        Log.d(TAG, "stream request refused (${response.code}): ${request.url.encodedPath}")
        if (!session.canRefresh || !refreshStreamToken(session, usedQuery = used)) return response
        response.close()
        return chain.proceed(session.sign(request, session.query))
    }

    /**
     * Requests can run in parallel, so only one refreshes. If another request has already replaced
     * the token, the caller can retry with that token without redeeming again.
     */
    private fun refreshStreamToken(session: StreamSession, usedQuery: String?): Boolean = synchronized(session) {
        if (usedQuery != null && session.query != usedQuery) return@synchronized true
        if (usedQuery == null && session.expiresAt - nowSec() >= TOKEN_REFRESH_MARGIN_SEC) return@synchronized true
        if (nowSec() - session.lastRefreshAt < REFRESH_RETRY_WINDOW_SEC) return@synchronized false
        session.lastRefreshAt = nowSec()
        val newUrl = runCatching { runBlocking { redeemStream(session) } }
            .onFailure { Log.d(TAG, "token refresh failed: $it") }
            .getOrNull()
            ?.toHttpUrlOrNull()
        if (newUrl == null) {
            Log.d(TAG, "token refresh gave no stream URL")
            return@synchronized false
        }
        val newPrefix = newUrl.encodedPath.substringBeforeLast("/") + "/"
        if (newPrefix != session.pathPrefix) Log.d(TAG, "stream token refresh moved path scope")
        session.pathPrefix = newPrefix
        session.query = newUrl.encodedQuery.orEmpty()
        Log.d(TAG, "stream token refreshed, expires at ${session.expiresAt}")
        true
    }

    private suspend fun redeemStream(session: StreamSession): String? {
        session.claim?.let { claim -> postRedeem(session, claim)?.let { return it } }
        // The claim expired: renew it, then redeem the resulting claim.
        val renewal = session.renewalToken ?: return null
        val payload = JSONObject().put("renewalToken", renewal)
        session.progressToken?.let { payload.put("progressToken", it) }
        val response = app.post(
            "${session.sourceOrigin}/api/watch/session/refresh-claim",
            headers = sessionHeaders(session, withCookie = true),
            json = JsonAsString(payload.toString()),
        )
        val json = runCatching { JSONObject(response.text) }.getOrNull()
            ?.takeIf { it.optString("kind") == "pentos" && it.optString("claim").isNotBlank() }
        if (json == null) {
            Log.d(TAG, "claim renewal refused (${response.code})")
            return null
        }
        val claim = json.optString("claim")
        json.optString("renewalToken").ifBlank { null }?.let { session.renewalToken = it }
        json.optString("progressToken").ifBlank { null }?.let { session.progressToken = it }
        json.optString("redeemUrl").ifBlank { null }?.let { session.redeemUrl = it }
        return postRedeem(session, claim)
    }

    private suspend fun postRedeem(session: StreamSession, claim: String): String? {
        val raw = session.redeemUrl.orEmpty()
        val external = raw.startsWith("http", ignoreCase = true)
        val url = when {
            external -> raw
            raw.isNotBlank() -> session.sourceOrigin + (if (raw.startsWith("/api")) "" else "/api") + raw
            else -> "${session.sourceOrigin}/api/watch/session/redeem"
        }
        val response = app.post(
            url,
            headers = sessionHeaders(session, withCookie = !external),
            json = JsonAsString(JSONObject().put("claim", claim).put("mode", "browser").toString()),
        )
        if (!response.isSuccessful) {
            Log.d(TAG, "redeem refused (${response.code})")
            return null
        }
        return runCatching { JSONObject(response.text).optString("url") }.getOrNull()?.ifBlank { null }
    }

    private fun sessionHeaders(session: StreamSession, withCookie: Boolean): Map<String, String> {
        val headers = mutableMapOf(
            "Accept" to "application/json",
            "Content-Type" to "application/json",
            "Origin" to session.sourceOrigin,
            "Referer" to session.sourceReferer,
        )
        session.userAgent?.let { headers["User-Agent"] = it }
        if (withCookie) session.cookie?.let { headers["Cookie"] = it }
        return headers
    }

    private fun nowSec() = System.currentTimeMillis() / 1000

    private companion object {
        const val TAG = "MajorPlay"
        const val TOKEN_REFRESH_MARGIN_SEC = 120L
        const val REFRESH_RETRY_WINDOW_SEC = 15L
    }
}

/** Pure URL handling for MajorPlay's path-scoped signed query. */
internal object MajorPlayUrlSigner {
    fun covers(pathPrefix: String, url: HttpUrl): Boolean =
        url.encodedPath.startsWith(pathPrefix) && url.queryParameter("t") == null

    fun addQuery(request: Request, withQuery: String): Request {
        val url = request.url
        val builder = url.newBuilder()
        withQuery.split('&').forEach { pair ->
            val key = pair.substringBefore('=')
            if (key.isNotBlank() && url.queryParameter(key) == null) {
                builder.addEncodedQueryParameter(key, pair.substringAfter('=', ""))
            }
        }
        return request.newBuilder().url(builder.build()).build()
    }

    fun expiryEpochSeconds(query: String): Long {
        val decoded = runCatching { URLDecoder.decode(query, Charsets.UTF_8.name()) }.getOrDefault(query)
        return Regex("""/\.(\d{9,11})-""").find(decoded)?.groupValues?.get(1)?.toLongOrNull() ?: Long.MAX_VALUE
    }
}
