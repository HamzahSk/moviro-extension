package com.moviro.lib.filemoonextractor

import android.util.Base64
import com.moviro.lib.playlistutils.PlaylistUtils
import com.moviro.lib.core.StreamResult
import com.moviro.lib.core.getRequest
import com.moviro.lib.core.postRequest
import com.moviro.lib.core.bodyString
import com.moviro.lib.core.parseAs
import com.moviro.lib.core.toJsonRequestBody
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max

class FilemoonExtractor(private val client: OkHttpClient = com.moviro.lib.core.extractorClient) : com.moviro.lib.core.StreamExtractor() {
    override val name = "Filemoon"
    override val mainUrl = "https://filemoon.sx"
    override val requiresReferer = false

    override suspend fun extractStreams(url: String, referer: String?): List<StreamResult> =
        FilemoonExtractor(com.moviro.lib.core.withReferer(client, referer)).resolveStreams(url)

    private val playlistUtils by lazy { PlaylistUtils(client) }

    // Credit: https://github.com/skoruppa/docchi-players/blob/b03fb310aba1d73c6c97ed62a7db2569a49f8d79/filemoon.py
    fun resolveStreams(
        url: String,
        prefix: String = "Filemoon - ",
        headers: Headers? = null,
        referer: String? = null,
    ): List<StreamResult> {
        return try {
            val httpUrl = url.toHttpUrl()
            val host = httpUrl.host
            val mediaId = extractMediaId(httpUrl)
            if (mediaId.isBlank()) {

                return emptyList()
            }

            val userAgent = headers?.get("User-Agent")
                ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36"

            val baseHeaders = (headers?.newBuilder() ?: Headers.Builder()).apply {
                set("User-Agent", userAgent)
                set("Accept", "*/*")
                set("Accept-Language", "en-US,en;q=0.9")
                set("Cache-Control", "no-cache")
                set("Pragma", "no-cache")
            }.build()

            // Get embed URL from details endpoint to resolve the actual host. Some hosts
            // return no embed_frame_url, or reject the request without the site's "Referer"
            val embedUrl = getEmbedUrl(host, mediaId, baseHeaders) ?: url

            val embedHost = embedUrl.toHttpUrl().host
            val pageReferer = referer ?: embedUrl
            val origin = "https://$embedHost"

            val apiHeaders = baseHeaders.newBuilder().apply {
                set("Referer", pageReferer)
                set("Origin", origin)
            }.build()

            // Use only the new challenge flow
            val data = challengeFlow(mediaId, apiHeaders, origin, userAgent, url)

            if (data == null) {

                return emptyList()
            }

            val sources = extractSources(data)
            if (sources.isNullOrEmpty()) {

                return emptyList()
            }

            val videoHeaders = baseHeaders.newBuilder().apply {
                set("Referer", origin)
                removeAll("Origin")
            }.build()

            sources.flatMap { source ->
                val streamUrl = source.url ?: source.file ?: return@flatMap emptyList<StreamResult>()
                val quality = source.label ?: "Unknown"

                playlistUtils.extractFromHls(
                    streamUrl,
                    masterHeaders = videoHeaders,
                    videoHeaders = videoHeaders,
                    videoNameGen = { "$prefix${it.replace("Video", quality)}" },
                )
            }
        } catch (e: Exception) {

            emptyList()
        }
    }

    private fun getEmbedUrl(host: String, mediaId: String, headers: Headers): String? {
        val detailsUrl = "https://$host/api/videos/$mediaId/embed/details"
        try {
            val response = client.newCall(getRequest(detailsUrl, headers)).execute()
            val body = response.bodyString()
            val embedFrameUrl = body
                .substringAfter("embed_frame_url", "")
                .substringAfter(":")
                .substringAfter('"')
                .substringBefore('"')
            if (embedFrameUrl.isNotBlank()) {
                return embedFrameUrl
            }

        } catch (e: Exception) {

        }
        return null
    }

    private fun extractMediaId(httpUrl: okhttp3.HttpUrl): String {
        val segments = httpUrl.pathSegments
        if (segments.size > 1 && (segments[0] == "e" || segments[0] == "eyi" || segments[0] == "d" || segments[0] == "download" || segments[0].startsWith("j"))) {
            return segments[1]
        }
        return segments.lastOrNull { it.isNotEmpty() } ?: return ""
    }

    private fun challengeFlow(
        mediaId: String,
        apiHeaders: Headers,
        origin: String,
        userAgent: String,
        pageUrl: String,
    ): PlaybackResponse? {
        // Step 1: Challenge
        val challengeUrl = "$origin/api/videos/access/challenge"
        val challengeData = try {
            val response = client.newCall(postRequest(challengeUrl, apiHeaders, "{}".toRequestBody("application/json".toMediaType()))).execute()
            response.parseAs<ChallengeResponse>()
        } catch (e: Exception) {

            return null
        }

        val challengeId = challengeData.challengeId
        val nonce = challengeData.nonce

        // Step 2: Attest (ECDSA sign nonce + fingerprint)
        val (privateKey, publicKeyJwk) = generateEcKeyPair()
        val signature = signNonce(privateKey, nonce)
        val clientFingerprint = generateClientFingerprint(userAgent)

        val attestUrl = "$origin/api/videos/access/attest"
        val attestPayload = AttestRequest(
            viewerId = "",
            deviceId = "",
            challengeId = challengeId,
            nonce = nonce,
            signature = signature,
            publicKey = publicKeyJwk,
            client = clientFingerprint,
            storage = emptyMap(),
            attributes = mapOf("entropy" to "low"),
        )

        val attestData = try {
            val response = client.newCall(postRequest(attestUrl, apiHeaders, attestPayload.toJsonRequestBody())).execute()
            response.parseAs<AttestResponse>()
        } catch (e: Exception) {

            return null
        }

        val token = attestData.token
        val viewerId = attestData.viewerId
        val deviceId = attestData.deviceId
        val confidence = attestData.confidence

        val fingerprintPayload = FingerprintPayload(
            fingerprint = FingerprintData(
                token = token,
                viewerId = viewerId,
                deviceId = deviceId,
                confidence = confidence,
            ),
        )

        // Step 3: Captcha (get PoW challenge)
        val captchaUrl = "$origin/api/videos/$mediaId/embed/captcha"
        val refererUrl = apiHeaders["Referer"] ?: pageUrl
        val refererHttpUrl = try {
            refererUrl.toHttpUrl()
        } catch (e: Exception) {
            pageUrl.toHttpUrl()
        }
        val refererHost = refererHttpUrl.host
        val refererOrigin = "${refererHttpUrl.scheme}://$refererHost"

        val embedExtraHeaders = Headers.Builder().apply {
            set("X-Embed-Origin", refererHost)
            set("X-Embed-Referer", "$refererOrigin/")
            set("X-Embed-Parent", pageUrl)
            set("Cookie", "byse_viewer_id=$viewerId; byse_device_id=$deviceId")
        }.build()

        val captchaHeaders = apiHeaders.newBuilder().apply {
            for ((name, value) in embedExtraHeaders) {
                set(name, value)
            }
        }.build()

        val captchaData = try {
            val response = client.newCall(postRequest(captchaUrl, captchaHeaders, fingerprintPayload.toJsonRequestBody())).execute()
            response.parseAs<CaptchaResponse>()
        } catch (e: Exception) {

            return null
        }

        val powNonce = captchaData.powNonce
        val powDifficulty = captchaData.powDifficulty
        val powToken = captchaData.powToken

        // Step 4: Solve PoW and verify
        val solution = solvePow(powNonce, powDifficulty)

        val verifyUrl = "$origin/api/videos/$mediaId/embed/captcha/verify"
        val verifyPayload = VerifyRequest(
            powToken = powToken,
            solution = solution,
            fingerprint = fingerprintPayload.fingerprint,
        )

        val verifyData = try {
            val response = client.newCall(postRequest(verifyUrl, captchaHeaders, verifyPayload.toJsonRequestBody())).execute()
            response.parseAs<VerifyResponse>()
        } catch (e: Exception) {

            return null
        }

        if (verifyData.status != "ok") {

            return null
        }

        val captchaToken = verifyData.token
        if (captchaToken.isNullOrBlank()) {

            return null
        }

        // Step 5: Get playback with captcha token
        val playbackUrl = "$origin/api/videos/$mediaId/embed/playback"
        val playbackHeaders = captchaHeaders.newBuilder().apply {
            set("X-Captcha-Token", captchaToken)
        }.build()

        return try {
            val response = client.newCall(postRequest(playbackUrl, playbackHeaders, fingerprintPayload.toJsonRequestBody())).execute()
            response.parseAs<PlaybackResponse>()
        } catch (e: Exception) {

            null
        }
    }

    private fun extractSources(data: PlaybackResponse): List<VideoSource>? {
        if (!data.sources.isNullOrEmpty()) {
            return data.sources
        }
        if (data.playback != null) {
            try {
                val decrypted = decrypt(data.playback)
                val decryptedJson = decrypted.parseAs<PlaybackResponse>()
                return decryptedJson.sources
            } catch (e: Exception) {

            }
        }
        return null
    }

    private fun decrypt(input: PlaybackData): String {
        val keyBytes = when (input.version) {
            null -> input.keyParts.map { decodeBase64Url(it) }.fold(ByteArray(0)) { acc, bytes -> acc + bytes }
            else -> {
                val v = input.version.toIntOrNull() ?: 1
                val parts = input.keyParts
                if (parts.size >= v) {
                    val selected = listOf(parts[v - 1], parts[parts.size - v])
                    selected.map { decodeBase64Url(it) }.fold(ByteArray(0)) { acc, bytes -> acc + bytes }
                } else {
                    input.keyParts.map { decodeBase64Url(it) }.fold(ByteArray(0)) { acc, bytes -> acc + bytes }
                }
            }
        }

        val ivBytes = decodeBase64Url(input.iv)
        val payloadBytes = decodeBase64Url(input.payload)

        if (payloadBytes.size < 16) {

            return ""
        }

        // AES-GCM: last 16 bytes are the authentication tag
        val ciphertext = payloadBytes.copyOfRange(0, payloadBytes.size - 16)
        val tag = payloadBytes.copyOfRange(payloadBytes.size - 16, payloadBytes.size)
        val encrypted = ciphertext + tag

        val secretKey = SecretKeySpec(keyBytes, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val gcmSpec = GCMParameterSpec(128, ivBytes)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, gcmSpec)

        val decryptedBytes = cipher.doFinal(encrypted)
        return String(decryptedBytes, StandardCharsets.UTF_8)
    }

    private fun decodeBase64Url(input: String): ByteArray {
        val base64 = input
            .replace('-', '+')
            .replace('_', '/')
        val padding = when (base64.length % 4) {
            2 -> "=="
            3 -> "="
            else -> ""
        }
        return Base64.decode(base64 + padding, Base64.DEFAULT)
    }

    private fun encodeBase64Url(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    // --- Crypto helpers ---

    private fun generateEcKeyPair(): Pair<java.security.PrivateKey, EcJwk> {
        val keyPairGenerator = KeyPairGenerator.getInstance("EC")
        keyPairGenerator.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val keyPair = keyPairGenerator.generateKeyPair()
        val publicKey = keyPair.public as ECPublicKey
        val x = publicKey.w.affineX.toByteArray()
        val y = publicKey.w.affineY.toByteArray()
        // Ensure 32 bytes each (P-256)
        val xPadded = if (x.size < 32) ByteArray(32 - x.size) + x else x.copyOfRange(max(0, x.size - 32), x.size)
        val yPadded = if (y.size < 32) ByteArray(32 - y.size) + y else y.copyOfRange(max(0, y.size - 32), y.size)
        val jwk = EcJwk(
            alg = "ES256",
            crv = "P-256",
            ext = true,
            keyOps = listOf("verify"),
            kty = "EC",
            x = encodeBase64Url(xPadded),
            y = encodeBase64Url(yPadded),
        )
        return keyPair.private to jwk
    }

    private fun signNonce(privateKey: java.security.PrivateKey, nonce: String): String {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(privateKey)
        signature.update(nonce.toByteArray(StandardCharsets.UTF_8))
        val signed = signature.sign()
        return encodeBase64Url(signed)
    }

    private fun generateClientFingerprint(userAgent: String): ClientFingerprint {
        val random = SecureRandom()
        fun randHash(): String {
            val bytes = ByteArray(32)
            random.nextBytes(bytes)
            return encodeBase64Url(bytes)
        }
        return ClientFingerprint(
            userAgent = userAgent,
            pixelRatio = 1,
            screenWidth = 1920,
            screenHeight = 1080,
            colorDepth = 24,
            languages = listOf("en-US", "en"),
            timezone = "America/New_York",
            hardwareConcurrency = 8,
            touchPoints = 0,
            webglVendor = "Google Inc. (Intel)",
            webglRenderer = "ANGLE (Intel, Intel(R) UHD Graphics 630, OpenGL 4.5)",
            canvasHash = randHash(),
            audioHash = randHash(),
            webglParamsHash = randHash(),
            fontsHash = randHash(),
            codecsHash = randHash(),
            mediaDevices = "ai0ao0vi0",
            pointerType = "fine,hover",
            extra = mapOf("vendor" to "", "appVersion" to "5.0 (X11)"),
        )
    }

    // --- PoW Solver (Memory-hard hash from Python) ---
    private fun solvePow(nonce: String, difficulty: Int, maxIterations: Int = 200000): String {
        val prefix = ("$nonce:").toByteArray(Charsets.ISO_8859_1)
        val bufferSize = 512
        val bufferMask = 511
        val initConst = 2654435761L
        val finalConst = 2246822519L
        val mask32 = 0xFFFFFFFFL

        fun rotl(value: Long, shift: Int): Long = ((value shl shift) or (value ushr (32 - shift))) and mask32

        // Reused across iterations to avoid allocating a 512-element array on every loop pass.
        val buf = LongArray(bufferSize)
        for (counter in 0..maxIterations) {
            val counterBytes = counter.toString().toByteArray(Charsets.ISO_8859_1)
            val input = prefix + counterBytes

            var s0 = 1779033703L
            var s1 = 3144134277L
            var s2 = 1013904242L
            var s3 = 2773480762L

            for (b in input) {
                s0 = (s0 + (b.toInt() and 0xFF)) and mask32
                s0 = rotl(s0, 7)
                s0 = (s0 + s1) and mask32
                s3 = rotl(s3 xor s0, 16)
                s2 = (s2 + s3) and mask32
                s1 = rotl(s1 xor s2, 12)
                s0 = (s0 + s1) and mask32
                s3 = rotl(s3 xor s0, 8)
                s2 = (s2 + s3) and mask32
                s1 = rotl(s1 xor s2, 7)
            }

            repeat(8) {
                s0 = (s0 + s1) and mask32
                s3 = rotl(s3 xor s0, 16)
                s2 = (s2 + s3) and mask32
                s1 = rotl(s1 xor s2, 12)
                s0 = (s0 + s1) and mask32
                s3 = rotl(s3 xor s0, 8)
                s2 = (s2 + s3) and mask32
                s1 = rotl(s1 xor s2, 7)
            }

            for (i in 0 until bufferSize) {
                s0 = (s0 + s1) and mask32
                s3 = rotl(s3 xor s0, 16)
                s2 = (s2 + s3) and mask32
                s1 = rotl(s1 xor s2, 12)
                s0 = (s0 + s1) and mask32
                s3 = rotl(s3 xor s0, 8)
                s2 = (s2 + s3) and mask32
                s1 = rotl(s1 xor s2, 7)
                buf[i] = (s0 xor s2) and mask32
            }

            repeat(2) {
                for (si in 0 until bufferSize) {
                    val a = (buf[si] and bufferMask.toLong()).toInt()
                    var c = (buf[si] + buf[a]) and mask32
                    c = rotl(c, 13)
                    c = (c xor ((buf[(si + 1) and bufferMask] * initConst) and mask32)) and mask32
                    buf[si] = c
                    s0 = (s0 xor c) and mask32
                    s0 = (s0 + s1) and mask32
                    s3 = rotl(s3 xor s0, 16)
                    s2 = (s2 + s3) and mask32
                    s1 = rotl(s1 xor s2, 12)
                    s0 = (s0 + s1) and mask32
                    s3 = rotl(s3 xor s0, 8)
                    s2 = (s2 + s3) and mask32
                    s1 = rotl(s1 xor s2, 7)
                }
            }

            s0 = (s0 + s1) and mask32
            s3 = rotl(s3 xor s0, 16)
            s2 = (s2 + s3) and mask32
            s1 = rotl(s1 xor s2, 12)
            s0 = (s0 + s1) and mask32
            s3 = rotl(s3 xor s0, 8)
            s2 = (s2 + s3) and mask32
            s1 = rotl(s1 xor s2, 7)

            var outVal = s0
            for (ci in 0 until 64) {
                val d = buf[ci]
                outVal = (outVal + d) and mask32
                outVal = rotl(outVal, 5)
                outVal = (outVal xor ((d * finalConst) and mask32)) and mask32
            }
            outVal = (outVal xor s2) and mask32

            val leading = outVal.toInt().countLeadingZeroBits()
            if (leading >= difficulty) {
                return counter.toString()
            }
        }
        throw RuntimeException("PoW solver: no solution found in $maxIterations iterations")
    }

    // --- DTOs ---

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ChallengeResponse(
        @JsonProperty("challenge_id") val challengeId: String,
        val nonce: String,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class AttestRequest(
        @JsonProperty("viewer_id") val viewerId: String,
        @JsonProperty("device_id") val deviceId: String,
        @JsonProperty("challenge_id") val challengeId: String,
        val nonce: String,
        val signature: String,
        @JsonProperty("public_key") val publicKey: EcJwk,
        val client: ClientFingerprint,
        val storage: Map<String, String>,
        val attributes: Map<String, String>,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class AttestResponse(
        val token: String,
        @JsonProperty("viewer_id") val viewerId: String,
        @JsonProperty("device_id") val deviceId: String,
        val confidence: Double,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class EcJwk(
        val alg: String,
        val crv: String,
        val ext: Boolean,
        @JsonProperty("key_ops") val keyOps: List<String>,
        val kty: String,
        val x: String,
        val y: String,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ClientFingerprint(
        @JsonProperty("user_agent") val userAgent: String,
        @JsonProperty("pixel_ratio") val pixelRatio: Int,
        @JsonProperty("screen_width") val screenWidth: Int,
        @JsonProperty("screen_height") val screenHeight: Int,
        @JsonProperty("color_depth") val colorDepth: Int,
        val languages: List<String>,
        val timezone: String,
        @JsonProperty("hardware_concurrency") val hardwareConcurrency: Int,
        @JsonProperty("touch_points") val touchPoints: Int,
        @JsonProperty("webgl_vendor") val webglVendor: String,
        @JsonProperty("webgl_renderer") val webglRenderer: String,
        @JsonProperty("canvas_hash") val canvasHash: String,
        @JsonProperty("audio_hash") val audioHash: String,
        @JsonProperty("webgl_params_hash") val webglParamsHash: String,
        @JsonProperty("fonts_hash") val fontsHash: String,
        @JsonProperty("codecs_hash") val codecsHash: String,
        @JsonProperty("media_devices") val mediaDevices: String,
        @JsonProperty("pointer_type") val pointerType: String,
        val extra: Map<String, String>,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class FingerprintPayload(
        val fingerprint: FingerprintData,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class FingerprintData(
        val token: String,
        @JsonProperty("viewer_id") val viewerId: String,
        @JsonProperty("device_id") val deviceId: String,
        val confidence: Double,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class CaptchaResponse(
        @JsonProperty("pow_nonce") val powNonce: String,
        @JsonProperty("pow_difficulty") val powDifficulty: Int,
        @JsonProperty("pow_token") val powToken: String,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VerifyRequest(
        @JsonProperty("pow_token") val powToken: String,
        val solution: String,
        val fingerprint: FingerprintData,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VerifyResponse(
        val status: String,
        val token: String? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class PlaybackResponse(
        val sources: List<VideoSource>? = null,
        val playback: PlaybackData? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class PlaybackData(
        val iv: String,
        @JsonProperty("key_parts") val keyParts: List<String>,
        val payload: String,
        val version: String? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VideoSource(
        val file: String? = null,
        val url: String? = null,
        val label: String? = "Default",
    )
}
