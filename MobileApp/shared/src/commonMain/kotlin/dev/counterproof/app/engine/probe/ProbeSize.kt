package dev.counterproof.app.engine.probe

/**
 * The size order the shrinker minimises: element count, then total bit length of absolute values, then the canonical
 * bytes (unsigned, byte by byte; a proper prefix is smaller). "Smaller" always means smaller in this order.
 */
class ProbeSize(val elements: Int, val bitLength: Long, val canonicalBytes: ByteArray) : Comparable<ProbeSize> {
    override fun compareTo(other: ProbeSize): Int {
        if (elements != other.elements) return elements.compareTo(other.elements)
        if (bitLength != other.bitLength) return bitLength.compareTo(other.bitLength)
        val a = canonicalBytes
        val b = other.canonicalBytes
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            val c = (a[i].toInt() and 0xFF).compareTo(b[i].toInt() and 0xFF)
            if (c != 0) return c
        }
        return a.size.compareTo(b.size)
    }

    override fun equals(other: Any?): Boolean = other is ProbeSize && compareTo(other) == 0

    override fun hashCode(): Int = (elements * 31 + bitLength.hashCode()) * 31 + canonicalBytes.contentHashCode()

    override fun toString(): String = "ProbeSize(elements=$elements, bitLength=$bitLength, bytes=${canonicalBytes.size})"

    companion object {
        fun of(probe: Probe): ProbeSize {
            var elements = 0
            var bits = 0L
            for (v in probe.values) {
                elements += elementsOf(v)
                bits += bitLengthOf(v)
            }
            return ProbeSize(elements, bits, ProbeCodec.encode(probe))
        }

        fun of(value: ProbeValue): ProbeSize = ProbeSize(elementsOf(value), bitLengthOf(value), ProbeCodec.encode(value))

        /** Element count only (cheap; no encoding). */
        fun elementsOf(value: ProbeValue): Int = when (value) {
            is ProbeValue.IntV, is ProbeValue.LongV, is ProbeValue.BoolV -> 1
            is ProbeValue.StrV -> value.value.length
            is ProbeValue.IntArrV -> value.values.size
            is ProbeValue.LongArrV -> value.values.size
            is ProbeValue.BoolArrV -> value.values.size
            is ProbeValue.IntervalsV -> value.items.size
            is ProbeValue.TreeV -> value.parent.size
            is ProbeValue.GraphV -> value.n + value.edges.size
        }

        fun bitLengthOf(value: ProbeValue): Long = when (value) {
            is ProbeValue.IntV -> bits(value.value.toLong())

            is ProbeValue.LongV -> bits(value.value)

            is ProbeValue.BoolV -> if (value.value) 1L else 0L

            is ProbeValue.StrV -> {
                var s = 0L
                for (c in value.value) s += bits(c.code.toLong())
                s
            }

            is ProbeValue.IntArrV -> value.values.sumOf { bits(it.toLong()) }

            is ProbeValue.LongArrV -> value.values.sumOf { bits(it) }

            is ProbeValue.BoolArrV -> value.values.count { it }.toLong()

            is ProbeValue.IntervalsV -> value.items.sumOf { bits(it.start.toLong()) + bits(it.end.toLong()) }

            is ProbeValue.TreeV -> {
                var s = 0L
                for (i in 1 until value.parent.size) s += bits(value.parent[i].toLong())
                s
            }

            is ProbeValue.GraphV -> bits(value.n.toLong()) +
                value.edges.sumOf { bits(it.u.toLong()) + bits(it.v.toLong()) + bits(it.w.toLong()) }
        }

        /** Bit length of `|x|` (`0` for zero; `Long.MIN_VALUE` is 64). */
        fun bits(x: Long): Long {
            if (x == 0L) return 0L
            val u = x.toULong()
            val abs = if (x < 0) 0uL - u else u
            return (64 - abs.countLeadingZeroBits()).toLong()
        }
    }
}
