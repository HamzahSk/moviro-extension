package com.moviro.lib.xvideosextractor

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Cookie scope kept for one XVideos session. `Set-Cookie` headers are fed in one
 * line at a time: attributes are split on `;` only, so the comma inside
 * `Expires=Fri, 12 Mar 2027 ...` never splits the cookie.
 */
data class XvideosCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String,
    val expiresAt: Long,
    val secure: Boolean,
    val httpOnly: Boolean,
)

class XvideosCookieJar {
    private val cookies = LinkedHashMap<String, XvideosCookie>()

    fun has(name: String, now: Long = System.currentTimeMillis()): Boolean =
        cookies.values.any { it.name == name && it.value.isNotBlank() && !it.isExpired(now) }

    fun isEmpty(): Boolean = cookies.isEmpty()

    fun snapshot(now: Long = System.currentTimeMillis()): List<XvideosCookie> =
        cookies.values.filter { !it.isExpired(now) }

    fun headerFor(url: String, now: Long = System.currentTimeMillis()): String {
        val target = url.toHttpUrlOrNull() ?: return ""
        val host = target.host.lowercase()
        val path = target.encodedPath.ifBlank { "/" }
        val secure = target.isHttps
        return cookies.values.asSequence()
            .filter { !it.isExpired(now) }
            .filter { it.value.isNotBlank() }
            .filter { host == it.domain || host.endsWith(".${it.domain}") }
            .filter { path == it.path || path.startsWith(if (it.path.endsWith("/")) it.path else "${it.path}/") }
            .filter { !it.secure || secure }
            .joinToString("; ") { "${it.name}=${it.value}" }
    }

    fun absorb(setCookie: String, requestUrl: String, now: Long = System.currentTimeMillis()) {
        val parts = setCookie.split(';')
        val pair = parts.firstOrNull()?.trim().orEmpty()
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
                "domain" -> attrValue.removePrefix(".").trim().lowercase().takeIf { it.isNotEmpty() }?.let { domain = it }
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
        cookies[key] = XvideosCookie(name, value, domain, path, expiresAt, secure, httpOnly)
    }

    fun absorbAll(setCookieLines: Iterable<String>, requestUrl: String, now: Long = System.currentTimeMillis()) {
        setCookieLines.forEach { absorb(it, requestUrl, now) }
    }

    fun clear() = cookies.clear()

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

    companion object {
        fun parse(serialized: String?): XvideosCookieJar {
            val jar = XvideosCookieJar()
            serialized?.lineSequence()?.forEach { line ->
                if (line.isBlank()) return@forEach
                val fields = line.split('\t')
                if (fields.size < 7) return@forEach
                val name = decode(fields[0])
                val value = decode(fields[1])
                val domain = decode(fields[2])
                val path = decode(fields[3])
                if (name.isBlank() || domain.isBlank() || path.isBlank()) return@forEach
                jar.cookies["$name|$domain|$path"] = XvideosCookie(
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
        private fun decode(value: String): String = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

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

private fun XvideosCookie.isExpired(now: Long = System.currentTimeMillis()): Boolean = expiresAt <= now
