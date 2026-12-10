package com.moviro.lib.movy

/** Movy enc=2 mvm1 decoder shared by all server lanes. */
internal object MovyCipher {
    private val MAGIC = byteArrayOf(109, 118, 109, 49) // "mvm1"

    fun decrypt(payload: String, seed: String, mediaId: String): String {
        val clean = payload.trim().trim('"').trim()
        val data = b64Decode(clean)
        val key = keystream(seed, mediaId.toIntOrNull() ?: 0, data.size)
        for (i in data.indices) {
            data[i] = (data[i].toInt() xor key[i].toInt()).toByte()
        }
        require(data.size >= MAGIC.size) { "Movy: short mvm1 payload" }
        for (i in MAGIC.indices) {
            require(data[i] == MAGIC[i]) { "Movy: mvm1 magic mismatch" }
        }
        return String(data, MAGIC.size, data.size - MAGIC.size, Charsets.UTF_8)
    }

    private fun initState(seed: String, mediaId: Int): KeystreamState {
        var fnv = 0x811c9dc5L.toInt()
        for (char in seed) {
            fnv = (fnv xor char.code) * 0x1000193
        }

        var n = mix(mix(fnv) xor mix(mediaId xor 0x9e3779b9L.toInt()))
        val s = IntArray(61)
        val used = BooleanArray(61)
        for (e in 0 until 8) {
            val index = mod61(n)
            n = Integer.rotateLeft(n + 0x9e3779b9L.toInt(), 7 + (7 and e))
            s[index] = n xor mix(n)
            used[index] = true
            n = mix(n + index)
        }
        return KeystreamState(s, used, mix(0xa5a5a5a5L.toInt() xor n))
    }

    private class KeystreamState(
        val s: IntArray,
        val used: BooleanArray,
        var acc: Int,
    )

    private fun keystream(seed: String, mediaId: Int, length: Int): ByteArray {
        val state = initState(seed, mediaId)
        val output = ByteArray(length)
        var counter = 0
        var index = 0

        while (index < length) {
            val slot = mod61(state.acc)
            val negIn = if (state.used[slot]) -1 else 0
            val r = state.s[slot]
            val cc = 0x9e3779b9L.toInt() * (counter + 1)
            val nn = r xor cc
            var b = (state.acc xor nn) or (state.acc and nn and negIn)
            b = Integer.rotateLeft(b + state.acc, slot and 31) xor
                Integer.rotateLeft(state.acc, (slot * 7) and 31)
            state.acc = mix(b + 0x9e3779b9L.toInt())
            state.s[slot] = state.acc
            state.used[slot] = true

            val word = state.acc
            counter++
            output[index++] = ((word) and 0xFF).toByte()
            if (index < length) output[index++] = ((word ushr 8) and 0xFF).toByte()
            if (index < length) output[index++] = ((word ushr 16) and 0xFF).toByte()
            if (index < length) output[index++] = ((word ushr 24) and 0xFF).toByte()
        }
        return output
    }

    private fun mix(value: Int): Int {
        var e = value
        e = e xor (e ushr 16)
        e *= 0x85ebca6bL.toInt()
        e = e xor (e ushr 13)
        e *= 0xc2b2ae35L.toInt()
        return e xor (e ushr 16)
    }

    private fun mod61(value: Int): Int = ((value.toLong() and 0xFFFFFFFFL) % 61).toInt()

    private fun b64Decode(text: String): ByteArray {
        val output = ByteArray(text.length * 3 / 4 + 3)
        var written = 0
        var buffer = 0
        var bits = 0

        for (char in text) {
            val value = when {
                char in 'A'..'Z' -> char.code - 65
                char in 'a'..'z' -> char.code - 97 + 26
                char in '0'..'9' -> char.code - 48 + 52
                char == '+' || char == '-' -> 62
                char == '/' || char == '_' -> 63
                else -> -1
            }
            if (value < 0) continue

            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                output[written++] = ((buffer ushr bits) and 0xFF).toByte()
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        return output.copyOf(written)
    }

}
