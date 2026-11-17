package dev.counterproof.app.engine.util

/** Saturating and pure-integer helpers used by branch distance and fuel formulas (no floating point). */
object LongMath {
    /** `a + b`, clamped to [Long.MAX_VALUE] / [Long.MIN_VALUE] instead of wrapping. */
    fun satAdd(a: Long, b: Long): Long {
        val r = a + b
        if (((a xor r) and (b xor r)) < 0) return if (a < 0) Long.MIN_VALUE else Long.MAX_VALUE
        return r
    }

    /** `a - b`, clamped to [Long.MAX_VALUE] on positive overflow and [Long.MIN_VALUE] on negative overflow. */
    fun satSub(a: Long, b: Long): Long {
        val r = a - b
        if (((a xor b) and (a xor r)) < 0) return if (a < 0) Long.MIN_VALUE else Long.MAX_VALUE
        return r
    }

    /** `|a|`, with `|Long.MIN_VALUE|` clamped to [Long.MAX_VALUE]. */
    fun satAbs(a: Long): Long = when {
        a == Long.MIN_VALUE -> Long.MAX_VALUE
        a < 0 -> -a
        else -> a
    }

    /** `|a - b|` without overflow (saturating). */
    fun satDistance(a: Long, b: Long): Long = if (a >= b) satSub(a, b) else satSub(b, a)

    /** `ceil(log2(x))` for `x >= 1`; 0 for `x <= 1`. */
    fun ceilLog2(x: Int): Int = if (x <= 1) 0 else 32 - (x - 1).countLeadingZeroBits()

    /** `maxOf(1, n * ceilLog2(n + 1))`: the fuel of a stable sort of [n] elements. */
    fun sortCost(n: Int): Long = maxOf(1L, n.toLong() * ceilLog2(n + 1))

    /** Floor modulo for a positive [b]. */
    fun floorMod(a: Long, b: Long): Long {
        val m = a % b
        return if (m >= 0) m else m + b
    }
}
