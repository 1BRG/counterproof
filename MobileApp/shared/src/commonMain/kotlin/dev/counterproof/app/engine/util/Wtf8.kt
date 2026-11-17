package dev.counterproof.app.engine.util

/**
 * Lossless byte form of a Kotlin `String` (a sequence of UTF-16 code units): WTF-8.
 *
 * For every well-formed string the bytes are exactly its UTF-8 encoding. An unpaired surrogate, which UTF-8 cannot
 * represent (`encodeToByteArray` silently replaces it with U+FFFD), is written as its own 3-byte sequence, so two
 * different Kite strings never share an encoding. Kite programs and probes can hold unpaired surrogates
 * (`"\uD800"`, `s.substring` through a pair, an alphabet with a non-BMP character).
 *
 * [decode] accepts exactly the output of [encode]: overlong forms, code points above U+10FFFF, truncated sequences and a
 * surrogate pair spelled as two 3-byte sequences are rejected, so every accepted byte string is canonical.
 */
object Wtf8 {
    fun encode(s: String): ByteArray {
        val out = ByteSink(s.length + 8)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val next = if (i + 1 < s.length) s[i + 1] else '\u0000'
            if (c.isHighSurrogate() && next.isLowSurrogate()) {
                val cp = 0x10000 + ((c.code - 0xD800) shl 10) + (next.code - 0xDC00)
                out.write(0xF0 or (cp ushr 18))
                out.write(0x80 or ((cp ushr 12) and 0x3F))
                out.write(0x80 or ((cp ushr 6) and 0x3F))
                out.write(0x80 or (cp and 0x3F))
                i += 2
                continue
            }
            val u = c.code
            when {
                u < 0x80 -> out.write(u)

                u < 0x800 -> {
                    out.write(0xC0 or (u ushr 6))
                    out.write(0x80 or (u and 0x3F))
                }

                else -> {
                    out.write(0xE0 or (u ushr 12))
                    out.write(0x80 or ((u ushr 6) and 0x3F))
                    out.write(0x80 or (u and 0x3F))
                }
            }
            i++
        }
        return out.toByteArray()
    }

    /** Decodes canonical WTF-8; throws [IllegalArgumentException] on anything [encode] would not produce. */
    fun decode(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size)
        var i = 0
        var lastWasLoneHigh = false
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            when {
                b0 < 0x80 -> {
                    sb.append(b0.toChar())
                    i++
                    lastWasLoneHigh = false
                }

                b0 in 0xC2..0xDF -> {
                    val cp = ((b0 and 0x1F) shl 6) or continuation(bytes, i + 1)
                    sb.append(cp.toChar())
                    i += 2
                    lastWasLoneHigh = false
                }

                b0 in 0xE0..0xEF -> {
                    val cp = ((b0 and 0x0F) shl 12) or (continuation(bytes, i + 1) shl 6) or continuation(bytes, i + 2)
                    require(cp >= 0x800) { "Overlong 3-byte sequence at $i" }
                    val ch = cp.toChar()
                    require(!(lastWasLoneHigh && ch.isLowSurrogate())) { "Surrogate pair written as two sequences at $i" }
                    sb.append(ch)
                    lastWasLoneHigh = ch.isHighSurrogate()
                    i += 3
                }

                b0 in 0xF0..0xF4 -> {
                    val cp = ((b0 and 0x07) shl 18) or (continuation(bytes, i + 1) shl 12) or
                        (continuation(bytes, i + 2) shl 6) or continuation(bytes, i + 3)
                    require(cp in 0x10000..0x10FFFF) { "Invalid 4-byte sequence at $i" }
                    val v = cp - 0x10000
                    sb.append((0xD800 + (v ushr 10)).toChar()).append((0xDC00 + (v and 0x3FF)).toChar())
                    i += 4
                    lastWasLoneHigh = false
                }

                else -> throw IllegalArgumentException("Invalid lead byte 0x${b0.toString(16)} at $i")
            }
        }
        return sb.toString()
    }

    private fun continuation(bytes: ByteArray, at: Int): Int {
        require(at < bytes.size) { "Truncated sequence at $at" }
        val b = bytes[at].toInt() and 0xFF
        require(b and 0xC0 == 0x80) { "Invalid continuation byte 0x${b.toString(16)} at $at" }
        return b and 0x3F
    }
}
