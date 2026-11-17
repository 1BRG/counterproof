package dev.counterproof.app.engine.util

/** RFC 4648 Section 5 URL-safe Base64 without `=` padding. */
object Base64Url {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val DECODE = IntArray(128) { -1 }.also { table -> ALPHABET.forEachIndexed { i, c -> table[c.code] = i } }

    fun encode(bytes: ByteArray): String {
        val sb = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i + 3 <= bytes.size) {
            val n = (bytes[i].toInt() and 0xFF shl 16) or (bytes[i + 1].toInt() and 0xFF shl 8) or (bytes[i + 2].toInt() and 0xFF)
            sb.append(ALPHABET[n ushr 18 and 63]).append(ALPHABET[n ushr 12 and 63]).append(ALPHABET[n ushr 6 and 63]).append(ALPHABET[n and 63])
            i += 3
        }
        when (bytes.size - i) {
            1 -> {
                val n = bytes[i].toInt() and 0xFF shl 16
                sb.append(ALPHABET[n ushr 18 and 63]).append(ALPHABET[n ushr 12 and 63])
            }

            2 -> {
                val n = (bytes[i].toInt() and 0xFF shl 16) or (bytes[i + 1].toInt() and 0xFF shl 8)
                sb.append(ALPHABET[n ushr 18 and 63]).append(ALPHABET[n ushr 12 and 63]).append(ALPHABET[n ushr 6 and 63])
            }
        }
        return sb.toString()
    }

    /** Decodes [text]; throws [IllegalArgumentException] on padding, foreign characters or an impossible length. */
    fun decode(text: String): ByteArray {
        require(text.length % 4 != 1) { "Invalid Base64Url length ${text.length}" }
        val out = ByteArray(text.length * 3 / 4)
        var o = 0
        var acc = 0
        var bits = 0
        for (c in text) {
            val v = if (c.code < 128) DECODE[c.code] else -1
            require(v >= 0) { "Invalid Base64Url character '$c'" }
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[o++] = (acc ushr bits).toByte()
                acc = acc and ((1 shl bits) - 1)
            }
        }
        require(acc == 0) { "Non-canonical Base64Url trailing bits" }
        return if (o == out.size) out else out.copyOf(o)
    }
}
