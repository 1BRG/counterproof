package dev.counterproof.app.engine.util

/** Bit packing and little-endian byte helpers. */
object Bits {
    /** Packs [hi] into the upper 32 bits and [lo] into the lower 32 bits. */
    fun pack(hi: Int, lo: Int): Long = (hi.toLong() shl 32) or (lo.toLong() and 0xFFFF_FFFFL)

    fun hi(packed: Long): Int = (packed ushr 32).toInt()

    fun lo(packed: Long): Int = packed.toInt()

    /** Reads up to 8 bytes of [bytes] starting at [offset] as a little-endian Long (missing bytes are zero). */
    fun readLongLe(bytes: ByteArray, offset: Int): Long {
        var r = 0L
        val end = minOf(offset + 8, bytes.size)
        for (i in offset until end) r = r or ((bytes[i].toLong() and 0xFF) shl (8 * (i - offset)))
        return r
    }

    fun writeLongLe(value: Long, out: ByteArray, offset: Int) {
        for (i in 0 until 8) out[offset + i] = (value ushr (8 * i)).toByte()
    }
}

/** A growable byte buffer (the common-code replacement for `ByteArrayOutputStream`). */
class ByteSink(initialCapacity: Int = 64) {
    private var buf = ByteArray(maxOf(8, initialCapacity))
    var size: Int = 0
        private set

    fun write(b: Int) {
        ensure(1)
        buf[size++] = b.toByte()
    }

    fun write(bytes: ByteArray) {
        ensure(bytes.size)
        bytes.copyInto(buf, size)
        size += bytes.size
    }

    fun toByteArray(): ByteArray = buf.copyOf(size)

    private fun ensure(extra: Int) {
        if (size + extra <= buf.size) return
        var cap = buf.size
        while (cap < size + extra) cap *= 2
        buf = buf.copyOf(cap)
    }
}

/** A cursor over a byte array; throws [IllegalArgumentException] on truncated input. */
class ByteSource(private val bytes: ByteArray, start: Int = 0) {
    var position: Int = start
        private set

    val remaining: Int get() = bytes.size - position

    fun read(): Int {
        require(position < bytes.size) { "Unexpected end of input at $position" }
        return bytes[position++].toInt() and 0xFF
    }

    fun read(count: Int): ByteArray {
        require(count >= 0 && position + count <= bytes.size) { "Unexpected end of input at $position (wanted $count bytes)" }
        val out = bytes.copyOfRange(position, position + count)
        position += count
        return out
    }
}
