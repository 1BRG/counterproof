package dev.counterproof.app.engine.util

/** Deterministic FNV-1a 64-bit hashing; identical on every platform (never use `hashCode()` for persisted data). */
object StableHash {
    const val OFFSET_BASIS: Long = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    const val PRIME: Long = 0x100000001b3L

    fun fnv64(bytes: ByteArray): Long {
        var h = OFFSET_BASIS
        for (b in bytes) h = (h xor (b.toLong() and 0xFF)) * PRIME
        return h
    }

    /** FNV-1a over the UTF-8 bytes of [text]. */
    fun fnv64(text: String): Long = fnv64(text.encodeToByteArray())

    private const val HEX = "0123456789abcdef"

    fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 15])
        }
        return sb.toString()
    }

    /** 16 lowercase hex characters, most significant first. */
    fun hex(hash: Long): String {
        val sb = StringBuilder(16)
        for (shift in 60 downTo 0 step 4) sb.append(HEX[((hash ushr shift) and 15).toInt()])
        return sb.toString()
    }
}
