package dev.counterproof.app.engine.proximity

import dev.counterproof.app.engine.kite.compile.CmpKind
import dev.counterproof.app.engine.util.LongMath

/**
 * Saturating integer branch distances (blueprint Section 4.1, K = 1). For an atom outcome, the distance is 0 when
 * the outcome holds and otherwise how far the operands are from making it hold:
 *
 * | atom     | distTrue                   | distFalse                  |
 * | -------- | -------------------------- | -------------------------- |
 * | `a == b` | `abs(a - b)`               | `1` if `a == b`, else 0    |
 * | `a != b` | `1` if `a == b`, else 0    | `abs(a - b)`               |
 * | `a < b`  | `a - b + 1` if `a >= b`    | `b - a` if `a < b`         |
 * | `a <= b` | `a - b` if `a > b`         | `b - a + 1` if `a <= b`    |
 * | `p`      | `1` if `!p`                | `1` if `p`                 |
 *
 * `>` and `>=` mirror `<` and `<=`. String equality uses `abs(len(s) - len(t)) + mismatched positions`; record
 * (Interval, Edge) equality uses the sum of field distances.
 */
object BranchDistance {
    fun distTrue(kind: CmpKind, a: Long, b: Long): Long = when (kind) {
        CmpKind.EQ -> LongMath.satDistance(a, b)
        CmpKind.NE -> if (a == b) 1 else 0
        CmpKind.LT -> if (a < b) 0 else LongMath.satAdd(LongMath.satSub(a, b), 1)
        CmpKind.LE -> if (a <= b) 0 else LongMath.satSub(a, b)
        CmpKind.GT -> if (a > b) 0 else LongMath.satAdd(LongMath.satSub(b, a), 1)
        CmpKind.GE -> if (a >= b) 0 else LongMath.satSub(b, a)
        else -> throw IllegalArgumentException("$kind is not a numeric comparison")
    }

    fun distFalse(kind: CmpKind, a: Long, b: Long): Long = when (kind) {
        CmpKind.EQ -> distTrue(CmpKind.NE, a, b)
        CmpKind.NE -> distTrue(CmpKind.EQ, a, b)
        CmpKind.LT -> distTrue(CmpKind.GE, a, b)
        CmpKind.LE -> distTrue(CmpKind.GT, a, b)
        CmpKind.GT -> distTrue(CmpKind.LE, a, b)
        CmpKind.GE -> distTrue(CmpKind.LT, a, b)
        else -> throw IllegalArgumentException("$kind is not a numeric comparison")
    }

    fun boolTrue(p: Boolean): Long = if (p) 0 else 1

    fun boolFalse(p: Boolean): Long = if (p) 1 else 0

    /** Distance from `s == t`: the length difference plus the mismatched positions of the common prefix length. */
    fun stringDistance(s: String, t: String): Long {
        val common = minOf(s.length, t.length)
        var d = (if (s.length >= t.length) s.length - t.length else t.length - s.length).toLong()
        for (i in 0 until common) if (s[i] != t[i]) d++
        return d
    }

    /** Distance from `x == y` for two records of up to three Int fields (pass 0 for unused fields). */
    fun recordDistance(x0: Int, x1: Int, x2: Int, y0: Int, y1: Int, y2: Int): Long = LongMath.satAdd(
        LongMath.satAdd(LongMath.satDistance(x0.toLong(), y0.toLong()), LongMath.satDistance(x1.toLong(), y1.toLong())),
        LongMath.satDistance(x2.toLong(), y2.toLong()),
    )
}
