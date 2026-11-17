package dev.counterproof.app.engine.util

/** Deterministic zigzag LEB128 varints (the canonical integer encoding of probes, results and capsules). */
object Varint {
    fun zigzag(v: Long): Long = (v shl 1) xor (v shr 63)

    fun unzigzag(v: Long): Long = (v ushr 1) xor -(v and 1)

    /** Unsigned LEB128 of [v] (treated as unsigned 64-bit). */
    fun writeUnsigned(out: ByteSink, v: Long) {
        var x = v
        while ((x and 0x7FL.inv()) != 0L) {
            out.write(((x and 0x7F) or 0x80).toInt())
            x = x ushr 7
        }
        out.write(x.toInt())
    }

    fun readUnsigned(src: ByteSource): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val b = src.read()
            require(shift < 64) { "Varint too long" }
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }

    fun writeLong(out: ByteSink, v: Long) = writeUnsigned(out, zigzag(v))

    fun readLong(src: ByteSource): Long = unzigzag(readUnsigned(src))

    fun writeInt(out: ByteSink, v: Int) = writeLong(out, v.toLong())

    fun readInt(src: ByteSource): Int {
        val v = readLong(src)
        require(v in Int.MIN_VALUE..Int.MAX_VALUE) { "Varint $v does not fit an Int" }
        return v.toInt()
    }

    /** A non-negative count or length. */
    fun writeSize(out: ByteSink, n: Int) {
        require(n >= 0) { "Negative size $n" }
        writeUnsigned(out, n.toLong())
    }

    fun readSize(src: ByteSource): Int {
        val v = readUnsigned(src)
        require(v in 0..Int.MAX_VALUE) { "Size $v out of range" }
        return v.toInt()
    }

    fun encodeLong(v: Long): ByteArray = ByteSink(10).also { writeLong(it, v) }.toByteArray()

    fun decodeLong(bytes: ByteArray): Long = readLong(ByteSource(bytes))
}
