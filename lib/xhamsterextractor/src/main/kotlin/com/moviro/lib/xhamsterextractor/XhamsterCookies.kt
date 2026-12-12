package com.moviro.lib.xhamsterextractor

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * One cookie with its scope. xhamster.com sets cookies on `.xhamster.com` and on
 * `www.xhamster.com`; CDN hosts must never receive them, so every cookie keeps
 * its domain/path and [XhamsterCookieJar.headerFor] filters by target host.
 */
data class XhamsterCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String,
    val expiresAt: Long,
    val secure: Boolean,
    val httpOnly: Boolean,
)

class XhamsterCookieJar {
    private val cookies = LinkedHashMap<String, XhamsterCookie>()

    /**
     * Cookies usable for [url]. Only xhamster.com hosts qualify: media lives on
     * xhcdn.com/ahcdn.com and has no business seeing the site session.
     */
    fun headerFor(url: String, now: Long = System.currentTimeMillis()): String {
        val target = url.toHttpUrlOrNull() ?: return ""
        if (!XhamsterUrls.isSiteUrl(url)) return ""
        val host = target.host.lowercase()
        val path = target.encodedPath.ifBlank { "/" }
        return cookies.values.asSequence()
            .filter { !it.isExpired(now) && it.value.isNotBlank() }
            .filter { host == it.domain || host.endsWith(".${it.domain}") }
            .filter { path == it.path || path.startsWith(if (it.path.endsWith("/")) it.path else "${it.path}/") }
            .filter { !it.secure || target.isHttps }
            .joinToString("; ") { "${it.name}=${it.value}" }
    }

    fun get(name: String, now: Long = System.currentTimeMillis()): String? =
        cookies.values.firstOrNull { it.name == name && !it.isExpired(now) }?.value

    fun has(name: String, now: Long = System.currentTimeMillis()): Boolean =
        get(name, now) != null

    /** Sets/replaces a host-scoped cookie, used for the mode preference. */
    fun set(name: String, value: String, host: String = "xhamster.com", path: String = "/") {
        if (value.isBlank()) {
            cookies.remove("$name|$host|$path")
            return
        }
        cookies["$name|$host|$path"] = XhamsterCookie(
            name = name,
            value = value,
            domain = host,
            path = path,
            expiresAt = Long.MAX_VALUE,
            secure = false,
            httpOnly = false,
        )
    }

    fun absorb(setCookieLine: String, requestUrl: String, now: Long = System.currentTimeMillis()) {
        val line = setCookieLine.trim()
        if (line.isEmpty()) return
        // Header values are split on ';' only: the comma in `Expires=..., ...` is not a separator.
        val parts = line.split(';')
        val pair = parts.first().trim()
        val separator = pair.indexOf('=')
        if (separator <= 0) return
        val name = pair.substring(0, separator).trim()
        if (name.isEmpty()) return
        val value = pair.substring(separator + 1).trim()

        val target = requestUrl.toHttpUrlOrNull()
        val requestHost = target?.host?.lowercase().orEmpty()
        var domain = requestHost
        var path = target?.encodedPath?.substringBeforeLast('/')?.ifBlank { "/" } ?: "/"
        var expiresAt = Long.MAX_VALUE
        var maxAge: Long? = null
        var secure = false
        var httpOnly = false

        for (raw in parts.drop(1)) {
            val attribute = raw.trim()
            val index = attribute.indexOf('=')
            val key = (if (index >= 0) attribute.substring(0, index) else attribute).trim().lowercase()
            val attrValue = if (index >= 0) attribute.substring(index + 1).trim() else ""
            when (key) {
                "domain" -> attrValue.removePrefix(".").trim().lowercase()
                    .takeIf { it.isNotEmpty() }?.let { domain = it }
                "path" -> if (attrValue.startsWith("/")) path = attrValue
                "expires" -> parseCookieDate(attrValue)?.let { expiresAt = it }
                "max-age" -> attrValue.toLongOrNull()?.let { maxAge = it }
                "secure" -> secure = true
                "httponly" -> httpOnly = true
            }
        }
        maxAge?.let { expiresAt = now + it * 1000L }

        val key = "$name|$domain|$path"
        if (value.isEmpty() || expiresAt <= now) {
            cookies.remove(key)
            return
        }
        cookies[key] = XhamsterCookie(name, value, domain, path, expiresAt, secure, httpOnly)
    }

    fun absorbAll(setCookieLines: Iterable<String>, requestUrl: String, now: Long = System.currentTimeMillis()) {
        setCookieLines.forEach { absorb(it, requestUrl, now) }
    }

    /** Line-based serialisation so `SharedPreferences` never has to split cookies on commas. */
    fun serialize(): String = cookies.values.joinToString("\n") { cookie ->
        listOf(
            encode(cookie.name),
            encode(cookie.value),
            encode(cookie.domain),
            encode(cookie.path),
            cookie.expiresAt.toString(),
            if (cookie.secure) "1" else "0",
            if (cookie.httpOnly) "1" else "0",
        ).joinToString("\t")
    }

    fun snapshot(now: Long = System.currentTimeMillis()): List<XhamsterCookie> =
        cookies.values.filter { !it.isExpired(now) }

    fun clear() = cookies.clear()

    companion object {
        fun parse(serialized: String?): XhamsterCookieJar {
            val jar = XhamsterCookieJar()
            serialized?.lineSequence()?.forEach { line ->
                if (line.isBlank()) return@forEach
                val fields = line.split('\t')
                if (fields.size < 7) return@forEach
                val name = decode(fields[0])
                val value = decode(fields[1])
                val domain = decode(fields[2])
                val path = decode(fields[3])
                if (name.isBlank() || domain.isBlank() || path.isBlank()) return@forEach
                jar.cookies["$name|$domain|$path"] = XhamsterCookie(
                    name = name,
                    value = value,
                    domain = domain,
                    path = path,
                    expiresAt = fields[4].toLongOrNull() ?: Long.MAX_VALUE,
                    secure = fields[5] == "1",
                    httpOnly = fields[6] == "1",
                )
            }
            return jar
        }

        private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
        private fun decode(value: String): String =
            runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

        private val DATE_FORMATS = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd-MMM-yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "dd MMM yyyy HH:mm:ss zzz",
        )

        fun parseCookieDate(value: String): Long? {
            val text = value.trim()
            if (text.isEmpty()) return null
            return DATE_FORMATS.firstNotNullOfOrNull { pattern ->
                runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("GMT")
                        isLenient = true
                    }.parse(text)?.time
                }.getOrNull()
            }
        }
    }
}

private fun XhamsterCookie.isExpired(now: Long): Boolean = expiresAt <= now
