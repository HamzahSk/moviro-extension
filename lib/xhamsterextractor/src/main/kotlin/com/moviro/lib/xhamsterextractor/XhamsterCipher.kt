package com.moviro.lib.xhamsterextractor

/**
 * Port of xHamster's `xplayerRev` decoder (xplayer-no-ads.js, verified live on
 * 12 Dec 2026 against `window.initials.xplayerRev` + `xplayerSettings.sources`).
 *
 * The page ships a revision blob next to the player sources. Decoding it yields
 * `{"id":1,"key":<int32>,"table":"<64 chars>","order":[..6 ints..]}`. Every
 * (re)source value is RFC 4648 base64 (canonical `+/=` alphabet, with `+/`
 * replaced by `-.` or `-_` in some responses) whose decoded bytes are:
 *
 * ```
 * [0 .. n-4)   ciphertext
 * [n-4 .. n)   int32 little endian: header
 * ```
 *
 * The header (read as int32) is the generator state; `seed = header ^ key`
 * selects the algorithm (`order[imul(seed, 0xe8980ba3) >>> 16 % 6]`). Every
 * byte is `ciphertext[i] xor (state & 0xFF)` with the state evolved by the
 * selected algorithm. The checksum (last decrypted byte) is
 * `u8((imul-reduce(seed ^ bodyByte % 0x7b18fb91) >>> 24))` and rejects a wrong
 * key, algorithm or header break.
 *
 * All arithmetic stays in 32-bit signed integers, matching the JavaScript
 * source (`|0`, `Math.imul`, `>>>`).
 */
object XhamsterCipher {

    data class Key(
        val id: Int,
        val key: Int,
        val table: String,
        val order: List<Int>,
    )

    /** Parses `{"id":1,"key":1237489019,"table":"...","order":[4,5,1,0,2,3]}`. */
    fun parseKey(json: String?): Key? {
        val text = json?.trim().orEmpty()
        if (!text.startsWith("{") || !text.endsWith("}")) return null
        val id = numberField(text, "id")?.toInt() ?: return null
        val key = numberField(text, "key")?.toInt() ?: return null
        val table = stringField(text, "table") ?: return null
        val order = intListField(text, "order") ?: return null
        if (id != 1 || table.isEmpty() || order.size != 6) return null
        return Key(id, key, table, order)
    }

    private fun numberField(json: String, name: String): Long? =
        Regex(""""?${Regex.escape(name)}"?\s*:\s*(-?\d+)""").find(json)?.groupValues?.get(1)?.toLongOrNull()

    private fun stringField(json: String, name: String): String? =
        Regex(""""?${Regex.escape(name)}"?\s*:\s*"((?:[^"\\]|\\.)*)"""")
            .find(json)?.groupValues?.get(1)?.let(::unescapeJson)

    private fun intListField(json: String, name: String): List<Int>? {
        val raw = Regex(""""?${Regex.escape(name)}"?\s*:\s*\[([^\]]*)]""").find(json)?.groupValues?.get(1)
            ?: return null
        return raw.split(',').mapNotNull { it.trim().toIntOrNull() }
    }

    private fun unescapeJson(value: String): String = buildString {
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char == '\\' && index + 1 < value.length) {
                when (val next = value[index + 1]) {
                    '"', '\\', '/' -> { append(next); index += 2; continue }
                    'n' -> { append('\n'); index += 2; continue }
                    't' -> { append('\t'); index += 2; continue }
                    'r' -> { append('\r'); index += 2; continue }
                    'u' -> {
                        val hex = value.substring(index + 2, (index + 6).coerceAtMost(value.length))
                        hex.toIntOrNull(16)?.let { append(it.toChar()); index += 6; continue }
                    }
                }
            }
            append(char)
            index += 1
        }
    }

    /** Returns null when the payload does not validate (wrong key, ciphertext or plain text). */
    fun decodeBytes(bytes: ByteArray, key: Key): String? {
        if (bytes.size < 5) return null
        val payloadLength = bytes.size - 4
        var accumulator = 0
        for (index in 0 until 4) {
            accumulator = accumulator or ((bytes[payloadLength + index].toInt() and 0xFF) shl (8 * index))
        }
        val seed = accumulator xor key.key

        val selector = (mul32(seed, 0xe8980ba3.toInt()) ushr 16) % 6
        val algorithm = key.order.getOrNull(selector) ?: return null

        // The byte-stream state starts at the raw header word, not at the un-XORed seed.
        var state = accumulator
        val output = ByteArray(payloadLength)
        for (index in 0 until payloadLength) {
            val (next, byte) = step(algorithm, state)
            state = next
            output[index] = (bytes[index].toInt() xor (byte and 0xFF)).toByte()
        }

        // Last decrypted byte is the checksum; the rest must be printable ASCII.
        val body = output.copyOfRange(0, output.size - 1)
        if (body.any { (it.toInt() and 0xFF) !in 32..126 }) return null
        var checksum = key.key
        for (byte in body) {
            checksum = mul32(checksum xor (byte.toInt() and 0xFF), 0x7b18fb91.toInt())
        }
        if ((checksum ushr 24) != (output.last().toInt() and 0xFF)) return null
        return String(body, Charsets.ISO_8859_1)
    }

    /**
     * One step of the byte-stream generator: returns (nextState, emittedByte).
     * The six cases mirror the six `of` branches of the player bundle, including
     * JavaScript's `>>> 0` / `| 0` coercions and `31 & shift` semantics.
     */
    fun step(algorithm: Int, state: Int): Pair<Int, Int> = when (algorithm) {
        0 -> {
            val e = state + 0x8164d35d.toInt()
            val s = mul32(e xor (e ushr 15), 0x37c82373)
            val n = mul32(s xor (s ushr 13), 0xa4955d1)
            e to ((n xor (n ushr 16)) and 0xFF)
        }
        1 -> {
            val e = mul32(state, 0xc2569a5d.toInt()) + 0x299b133
            // `255 & ((e ^ e >>> 17) >>> ((e >>> 28) + 8))`
            e to ((e xor (e ushr 17)) ushr ((e ushr 28) + 8) and 0xFF)
        }
        2 -> {
            val e = state + 0x697d0bb7
            // `e ^ e << 7`: the left shift is 32-bit, the result is XORed as an int32.
            val s = e xor (e shl 7)
            e to ((mul32(s xor (s ushr 11), 0xfb43a483.toInt()) ushr 19) and 0xFF)
        }
        3 -> {
            val e = state + 0xe5939839.toInt()
            val s = (rotateLeft(e, 11) xor e) + 0x2965c351
            e to ((mul32(s xor (s ushr 12), 0x228ce65) ushr 21) and 0xFF)
        }
        4 -> {
            val e = mul32(state, 0xaadad1e9.toInt()) + 0xec5e86a1.toInt()
            val mixed = e xor (e ushr 13)
            e to (rotateLeft(mixed, 32 - (e ushr 27)) and 0xFF)
        }
        else -> {
            val e = state + 0xa645b893.toInt()
            val s = mul32(e, 0x6a077c9d)
            val n = mul32(s xor (s ushr 16), 0xd6ea4269.toInt())
            // `((n ^ n >>> 12) + (e >>> 7)) >>> 0 >>> 8 & 255`
            val combined = (n xor (n ushr 12)) + (e ushr 7)
            e to ((combined ushr 8) and 0xFF)
        }
    }

    /** `oL(e, t)`: rotate left, JavaScript `31 & t` shift semantics. */
    private fun rotateLeft(value: Int, distance: Int): Int {
        val shift = distance and 31
        return (value shl shift) or (value ushr (32 - shift))
    }

    /** `Math.imul`: the low 32 bits of the product. */
    private fun mul32(a: Int, b: Int): Int = a * b

    /**
     * Decodes one player source value.
     *
     * The value is base64 in the alphabet carried by the key itself (`table`),
     * `=` maps to 0 and characters outside the alphabet are skipped — exactly what
     * the player's decoder does. The resulting bytes are then descrambled.
     */
    fun decode(value: String?, key: Key?): String? {
        if (key == null) return null
        val text = value?.trim().orEmpty()
        if (text.length <= 8) return null
        val bytes = decodeBase64(text, key.table) ?: return null
        return decodeBytes(bytes, key)
    }

    /** Base64 decode with a caller supplied alphabet (`=` → 0, unknown chars skipped). */
    fun decodeBase64(text: String, alphabet: String): ByteArray? {
        if (alphabet.length != 64) return null
        val digits = ArrayList<Int>(text.length)
        for (char in text.trim()) {
            if (char == '=') {
                digits += 0
                continue
            }
            val digit = alphabet.indexOf(char)
            if (digit < 0) continue
            digits += digit
        }
        if (digits.size < 4) return null
        val out = java.io.ByteArrayOutputStream(digits.size * 3 / 4)
        var index = 0
        while (index < digits.size) {
            val remaining = minOf(4, digits.size - index)
            var accumulator = 0
            for (offset in 0 until 4) {
                val digit = if (offset < remaining) digits[index + offset] else 0
                accumulator = (accumulator shl 6) or digit
            }
            for (offset in 1 until remaining) {
                // 24-bit groups: byte 1 = bits 16..23, byte 2 = bits 8..15, byte 3 = bits 0..7.
                out.write((accumulator shr (24 - 8 * offset)) and 0xFF)
            }
            index += 4
        }
        return out.toByteArray()
    }

    /** Inverse of [decodeBase64]; used to build fixtures without copying live URLs. */
    fun encodeBase64(bytes: ByteArray, alphabet: String): String {
        require(alphabet.length == 64) { "base64 alphabet must have 64 characters" }
        val builder = StringBuilder()
        for (chunkStart in bytes.indices step 3) {
            val remaining = minOf(3, bytes.size - chunkStart)
            var accumulator = 0
            for (offset in 0 until 3) {
                val byte = if (offset < remaining) bytes[chunkStart + offset].toInt() and 0xFF else 0
                accumulator = (accumulator shl 8) or byte
            }
            val chars = when (remaining) {
                1 -> 2
                2 -> 3
                else -> 4
            }
            for (offset in 0 until chars) {
                builder.append(alphabet[(accumulator shr (18 - 6 * offset)) and 0x3F])
            }
        }
        return builder.toString()
    }
}
