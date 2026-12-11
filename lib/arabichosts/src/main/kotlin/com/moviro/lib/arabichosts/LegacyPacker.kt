package com.moviro.lib.arabichosts

/** Tolerates truncated dictionaries in older Arabic embed pages. */
object LegacyPacker {
fun unpack(packed: String): String {
        return try {
            val packerRegex = Regex(
                """eval\s*\(\s*function\s*\(\s*p\s*,\s*a\s*,\s*c\s*,\s*k\s*,\s*e\s*(?:,\s*[a-zA-Z])?\s*\)\s*\{.*?\}\s*\(\s*(['"])(.*?)\1\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(['"])(.*?)\5\.split\s*\(\s*(['"])\|?\7\s*\)""",
                RegexOption.DOT_MATCHES_ALL
            )
            val match = packerRegex.find(packed) ?: return ""
            val p = match.groupValues[2]
            val a = match.groupValues[3].toIntOrNull() ?: return ""
            val c = match.groupValues[4].toIntOrNull() ?: return ""
            val k = match.groupValues[6].split('|')
            if (a !in 2..62 || c !in 0..100_000) return ""

            fun toBaseN(num: Int, base: Int): String {
                if (base == 36) return num.toString(36)
                if (base == 62) {
                    val chars = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
                    if (num == 0) return "0"
                    var n = num
                    val sb = StringBuilder()
                    while (n > 0) { sb.append(chars[n % 62]); n /= 62 }
                    return sb.reverse().toString()
                }
                if (num == 0) return "0"
                var n = num
                val sb = StringBuilder()
                while (n > 0) { sb.append(Character.forDigit(n % base, base)); n /= base }
                return sb.reverse().toString()
            }

            val dict = HashMap<String, String>(c * 2)
            for (i in 0 until c) {
                val key = toBaseN(i, a)
                val value = if (i < k.size && k[i].isNotEmpty()) k[i] else key
                dict[key] = value
            }

            Regex("""\b\w+\b""").replace(p) { mr ->
                dict[mr.value] ?: mr.value
            }
        } catch (e: Exception) {
            ""
        }
    }
}
