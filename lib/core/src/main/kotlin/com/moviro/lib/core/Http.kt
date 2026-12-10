package com.moviro.lib.core

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.lagradost.cloudstream3.CloudStreamApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import okhttp3.Call
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

val applicationContext get() = requireNotNull(CloudStreamApp.context) { "CloudStream application context is unavailable" }
val commonEmptyHeaders: Headers = Headers.Builder().build()
val jsonInstance = jacksonObjectMapper().configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

object StreamJson {
    inline fun <reified T> decodeFromString(value: String): T = jsonInstance.readValue(value)
}

fun getRequest(url: String, headers: Headers = commonEmptyHeaders): Request = Request.Builder().url(url).headers(headers).get().build()
fun getRequest(url: HttpUrl, headers: Headers = commonEmptyHeaders): Request = getRequest(url.toString(), headers)
fun postRequest(url: String, headers: Headers = commonEmptyHeaders, body: RequestBody = "".toRequestBody()): Request =
    Request.Builder().url(url).headers(headers).post(body).build()
fun postRequest(url: HttpUrl, headers: Headers = commonEmptyHeaders, body: RequestBody = "".toRequestBody()): Request = postRequest(url.toString(), headers, body)
suspend fun Call.await(): Response = withContext(Dispatchers.IO) { execute() }
suspend fun Call.awaitSuccess(): Response = await().also {
    if (!it.isSuccessful) { val code = it.code; it.close(); throw IOException("Stream request failed: HTTP $code") }
}
fun Response.bodyString(): String = use { it.body?.string().orEmpty() }
fun Response.asJsoup(): Document = use { Jsoup.parse(it.body?.string().orEmpty(), it.request.url.toString()) }
fun Response.useAsJsoup(): Document = asJsoup()
inline fun <reified T> String.parseAs(): T = StreamJson.decodeFromString(this)
inline fun <reified T> Response.parseAs(): T = bodyString().parseAs()
fun Any.toJsonRequestBody(): RequestBody = (when (this) {
    is String -> this
    is org.json.JSONObject -> toString()
    else -> jsonInstance.writeValueAsString(this)
}).toRequestBody("application/json; charset=utf-8".toMediaType())
fun String.toJsonBody(): RequestBody = toJsonRequestBody()
fun OkHttpClient.get(url: String, headers: Headers = commonEmptyHeaders, cacheControl: okhttp3.CacheControl? = null, ensureSuccess: Boolean = true): Response {
    val request = getRequest(url, headers).newBuilder().apply { cacheControl?.let { cacheControl(it) } }.build()
    return newCall(request).execute().checked(ensureSuccess)
}
fun OkHttpClient.get(url: HttpUrl, headers: Headers = commonEmptyHeaders, cacheControl: okhttp3.CacheControl? = null, ensureSuccess: Boolean = true): Response = get(url.toString(), headers, cacheControl, ensureSuccess)
private fun Response.checked(ensureSuccess: Boolean): Response = also {
    if (ensureSuccess && !isSuccessful) { val status = code; close(); throw IOException("Stream request failed: HTTP $status") }
}
fun OkHttpClient.post(url: String, headers: Headers = commonEmptyHeaders, body: RequestBody, ensureSuccess: Boolean = true): Response = newCall(postRequest(url, headers, body)).execute().checked(ensureSuccess)
object UrlUtils {
    fun fixUrl(url: String, baseUrl: String = "https://localhost/"): String = com.moviro.lib.core.fixUrl(url, baseUrl)
}
fun String.decodeHex(): ByteArray {
    require(length % 2 == 0) { "Invalid hexadecimal stream data length" }
    return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 255) }
fun rc4(key: ByteArray, input: ByteArray): ByteArray = Cipher.getInstance("RC4").run {
    init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "RC4")); doFinal(input)
}
fun String.unescapeUnicode(): String = Regex("\\\\u([0-9a-fA-F]{4})").replace(this) { it.groupValues[1].toInt(16).toChar().toString() }
fun <T, R : Any> Iterable<T>.parallelMapNotNullBlocking(transform: (T) -> R?): List<R> =
    kotlinx.coroutines.runBlocking(Dispatchers.IO) {
        map { value -> async { transform(value) } }.awaitAll().filterNotNull()
    }
suspend fun <T, R> Iterable<T>.parallelCatchingFlatMap(transform: suspend (T) -> List<R>): List<R> =
    kotlinx.coroutines.coroutineScope {
        map { value -> async {
            try { transform(value) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        } }.awaitAll().flatten()
    }

/** Resolve relative URLs without re-encoding signed absolute URLs. */
fun fixUrl(url: String, baseUrl: String): String = when {
    url.startsWith("https://", true) || url.startsWith("http://", true) || url.startsWith("file:", true) -> url
    else -> okhttp3.HttpUrl.Companion.run { baseUrl.toHttpUrlOrNull()?.resolve(url)?.toString() } ?: java.net.URI(baseUrl).resolve(url).toString()
}

fun OkHttpClient.post(url: HttpUrl, headers: Headers = commonEmptyHeaders, body: RequestBody): Response = post(url.toString(), headers, body)

/** Per-extraction defaults preserve explicit host headers and the caller's cookie jar. */
fun withReferer(client: OkHttpClient, referer: String?): OkHttpClient = if (referer.isNullOrBlank()) client else client.newBuilder()
    .addInterceptor { chain ->
        val request = chain.request()
        chain.proceed(if (request.header("Referer").isNullOrBlank()) request.newBuilder().header("Referer", referer).build() else request)
    }.build()
