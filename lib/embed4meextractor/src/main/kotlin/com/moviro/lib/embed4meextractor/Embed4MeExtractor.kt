package com.moviro.lib.embed4meextractor

import com.fasterxml.jackson.databind.node.ValueNode

import com.fasterxml.jackson.databind.node.ArrayNode

import com.fasterxml.jackson.databind.node.ObjectNode

import com.fasterxml.jackson.databind.JsonNode

import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.awaitSuccess
import com.moviro.lib.core.bodyString
import com.moviro.lib.core.commonEmptyHeaders
import com.moviro.lib.core.decodeHex
import com.moviro.lib.core.parallelCatchingFlatMap
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class Embed4MeExtractor(
    private val client: OkHttpClient = com.moviro.lib.core.extractorClient,
    private val headers: Headers = commonEmptyHeaders,
) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Embed4Me"
    override val mainUrl = "https://embed4me.com"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        Embed4MeExtractor(com.moviro.lib.core.withReferer(client, referer), requestHeaders(referer, headers)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client, headers) }

    private val json = com.moviro.lib.core.StreamJson

    suspend fun resolveStreams(url: String, prefix: String = ""): List<StreamResult> {
        val id = extractId(url) ?: return emptyList()
        val embedOrigin = extractOrigin(url)

        val apiUrl = buildApiUrl(embedOrigin, id)
        val apiHeaders = headers.newBuilder()
            .set("Referer", "https://anime-sama.to/")
            .set("Origin", embedOrigin)
            .set("Accept", "*/*")
            .build()

        val raw = try {
            client.newCall(getRequest(apiUrl, apiHeaders)).awaitSuccess().bodyString().trim()
        } catch (_: Exception) {
            return emptyList()
        }
        if (raw.isBlank()) return emptyList()

        val jsonStr = decryptIfNeeded(raw) ?: return emptyList()
        if (jsonStr.isBlank()) return emptyList()

        val candidates = buildCandidates(jsonStr, embedOrigin) ?: return emptyList()
        if (candidates.isEmpty()) return emptyList()

        val hlsHeaders = headers.newBuilder()
            .set("Referer", "https://anime-sama.to/")
            .set("Origin", embedOrigin)
            .build()

        return candidates.parallelCatchingFlatMap { candidateUrl ->
            try {
                playlistUtils.extractFromHls(
                    candidateUrl,
                    referer = embedOrigin,
                    masterHeaders = hlsHeaders,
                    videoHeaders = hlsHeaders,
                    videoNameGen = { quality ->
                        val trimmed = prefix.trim()
                        if (trimmed.isNotEmpty()) "$trimmed Embed4Me - $quality" else "Embed4Me - $quality"
                    },
                )
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    private fun extractId(url: String): String? {
        val fragment = url.substringAfter("#", "")
        if (fragment.isBlank()) return null
        return fragment.substringBefore("&")
            .substringBefore("?")
            .substringBefore("/")
            .trim()
            .takeIf { it.isNotBlank() }
    }

    private fun extractOrigin(url: String): String {
        val withoutFragment = url.substringBefore("#")
        return try {
            val httpUrl = withoutFragment.toHttpUrl()
            "${httpUrl.scheme}://${httpUrl.host}"
        } catch (_: Exception) {
            val base = withoutFragment.substringBefore("?").trimEnd('/')
            if (base.startsWith("http")) {
                val withoutPath = base.substringAfter("://").substringBefore("/")
                val scheme = if (base.startsWith("https")) "https" else "http"
                "$scheme://$withoutPath"
            } else {
                DEFAULT_ORIGIN
            }
        }.ifBlank { DEFAULT_ORIGIN }
    }

    private fun buildApiUrl(origin: String, id: String): String = try {
        origin.toHttpUrl().newBuilder()
            .addPathSegments("api/v1/video")
            .addQueryParameter("id", id)
            .addQueryParameter("w", "1920")
            .addQueryParameter("h", "1080")
            .addQueryParameter("r", "anime-sama.to")
            .build().toString()
    } catch (_: Exception) {
        "$origin/api/v1/video?id=$id&w=1920&h=1080&r=anime-sama.to"
    }

    private fun decryptIfNeeded(raw: String): String? {
        val trimmed = raw.trim().removeSurrounding("\"")
        // Already JSON
        if (trimmed.startsWith("{")) return trimmed
        // Hex-encoded AES
        return try {
            if (trimmed.matches(Regex("^[0-9a-fA-F]+$")) && trimmed.length % 2 == 0) {
                decryptHex(trimmed)
            } else {
                // Try to parse as JSON containing hex field
                val element = try {
                    com.moviro.lib.core.jsonInstance.readTree(trimmed)
                } catch (_: Exception) {
                    null
                }
                val obj = element as? ObjectNode
                val hexField = obj?.get("data")?.asText()
                    ?: obj?.get("payload")?.asText()
                    ?: obj?.get("result")?.asText()
                if (!hexField.isNullOrBlank() && hexField.matches(Regex("^[0-9a-fA-F]+$"))) {
                    decryptHex(hexField)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decryptHex(hex: String): String {
        val encrypted = hex.decodeHex()
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val keySpec = SecretKeySpec(KEY.toByteArray(Charsets.UTF_8), "AES")
        val ivSpec = IvParameterSpec(IV.toByteArray(Charsets.UTF_8))
        cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun buildCandidates(jsonStr: String, embedOrigin: String): List<String>? {
        val root = try {
            com.moviro.lib.core.jsonInstance.readTree(jsonStr)
        } catch (_: Exception) {
            return null
        } as? ObjectNode ?: return null

        val streamingConfig = root["streamingConfig"].toObjectNode()
        val order = (streamingConfig?.get("order") as? ArrayNode)
            ?.mapNotNull { (it as? ValueNode)?.asText() }
            ?: emptyList()

        val adjustMap = (streamingConfig?.get("adjust") as? ObjectNode)
            ?.fields()?.asSequence()?.mapNotNull { entry ->
                val obj = entry.value as? ObjectNode ?: return@mapNotNull null
                entry.key to Adjust(
                    disabled = (obj["disabled"] as? ValueNode)?.asBoolean() ?: false,
                    domain = (obj["domain"] as? ValueNode)?.asText(),
                    params = (obj["params"] as? ObjectNode)
                        ?.fields()?.asSequence()?.associate { p -> p.key to (p.value as? ValueNode)?.asText().orEmpty() }
                        ?.filterValues { it.isNotEmpty() }
                        ?: emptyMap(),
                )
            }?.toMap() ?: emptyMap()

        val pkObj = (root["pk"] ?: root["PK"]).toObjectNode()
        val pk = pkObj?.let {
            Pk(
                k = (it["k"] as? ValueNode)?.asText(),
                kx = (it["kx"] as? ValueNode)?.asText(),
            )
        }

        // Source fields
        val sourceKeys = listOf("cf", "cfNative", "hlsVideoTiktok", "hlsVideoGoogle", "source")
        val sourceMap = sourceKeys.mapNotNull { key ->
            val value = (root[key] as? ValueNode)?.asText()?.takeIf { it.isNotBlank() }
            if (value != null) key to value else null
        }.toMap()

        val namesInOrder = if (order.isNotEmpty()) order else sourceMap.keys.toList()
        if (namesInOrder.isEmpty() && sourceMap.isEmpty()) {
            // Fallback: any string value that looks like http
            val fallback = root.fields().asSequence().mapNotNull { (k, v) ->
                val s = (v as? ValueNode)?.asText() ?: return@mapNotNull null
                if (s.startsWith("http") && ("/hls/" in s || ".m3u8" in s || "/v4/" in s)) k to s else null
            }.toMap()
            if (fallback.isEmpty()) return emptyList()
            return buildUrlsFromMap(fallback, adjustMap, pk, embedOrigin, fallback.keys.toList())
        }

        return buildUrlsFromMap(sourceMap, adjustMap, pk, embedOrigin, namesInOrder)
    }

    private fun JsonNode?.toObjectNode(): ObjectNode? = when (this) {
        is ObjectNode -> this
        is ValueNode -> if (isTextual && asText().startsWith("{")) {
            try {
                com.moviro.lib.core.jsonInstance.readTree(asText()) as? ObjectNode
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        else -> null
    }

    private fun buildUrlsFromMap(
        sourceMap: Map<String, String>,
        adjustMap: Map<String, Adjust>,
        pk: Pk?,
        embedOrigin: String,
        order: List<String>,
    ): List<String> {
        val result = mutableListOf<String>()
        for (name in order) {
            val rawUrl = sourceMap[name] ?: continue
            if (rawUrl.isBlank()) continue
            val adj = adjustMap[name]
            if (adj?.disabled == true) continue

            var url = rawUrl

            // Apply params
            if (adj != null && adj.params.isNotEmpty()) {
                url = appendParams(url, adj.params)
            }

            // Rewrite /hls/ -> /hlsmod/<domain>/
            if (adj?.domain != null && "/hls/" in url) {
                url = url.replace("/hls/", "/hlsmod/${adj.domain}/")
            }

            // Resolve against embed origin if relative
            if (!url.startsWith("http")) {
                val base = embedOrigin.toHttpUrlOrNull() ?: continue
                url = base.resolve(url)?.toString() ?: continue
            }

            // Append pk token for /v4/
            if ("/v4/" in url && pk != null && !pk.k.isNullOrBlank() && !pk.kx.isNullOrBlank()) {
                url = appendParams(url, mapOf("k" to pk.k!!, "kx" to pk.kx!!))
            }

            val fixed = url.toHttpUrlOrNull() ?: continue
            result.add(fixed.toString())
        }
        return result.distinct()
    }

    private fun appendParams(url: String, params: Map<String, String>): String {
        if (params.isEmpty()) return url
        return try {
            val httpUrl = url.toHttpUrlOrNull()
            if (httpUrl != null) {
                val builder = httpUrl.newBuilder()
                params.forEach { (k, v) -> builder.addQueryParameter(k, v) }
                builder.build().toString()
            } else {
                val sep = if ("?" in url) "&" else "?"
                url + sep + params.entries.joinToString("&") { "${it.key}=${it.value}" }
            }
        } catch (_: Exception) {
            val sep = if ("?" in url) "&" else "?"
            url + sep + params.entries.joinToString("&") { "${it.key}=${it.value}" }
        }
    }

    private data class Adjust(
        val disabled: Boolean = false,
        val domain: String? = null,
        val params: Map<String, String> = emptyMap(),
    )

    private data class Pk(
        val k: String? = null,
        val kx: String? = null,
    )

    companion object {
        private const val DEFAULT_ORIGIN = "https://lpayer.embed4me.com"
        private const val KEY = "kiemtienmua911ca"
        private const val IV = "1234567890oiuytr"
    }
}
