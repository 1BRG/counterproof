package dev.counterproof.app.engine.probe.mutate

import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.util.LongMath

/** Scalar operators: ±1, random delta, negate, jump to a boundary, flip one bit. Results are clamped to `lo..hi`. */
object ScalarMutators {
    const val OPERATORS = 6

    /** Mutates [x] as a [bits]-wide (32 or 64) integer. */
    fun mutate(x: Long, lo: Long, hi: Long, bits: Int, rng: Rng): Long {
        val out = when (rng.nextInt(OPERATORS)) {
            0 -> LongMath.satAdd(x, 1L)

            1 -> LongMath.satSub(x, 1L)

            2 -> {
                val magnitude = 1L shl rng.nextInt(0, 20)
                LongMath.satAdd(x, rng.nextLong(-magnitude, magnitude))
            }

            3 -> if (x == Long.MIN_VALUE) Long.MAX_VALUE else -x

            4 -> when (rng.nextInt(5)) {
                0 -> lo
                1 -> hi
                2 -> 0L
                3 -> 1L
                else -> -1L
            }

            else -> if (bits <= 32) (x.toInt() xor (1 shl rng.nextInt(32))).toLong() else x xor (1L shl rng.nextInt(64))
        }
        return out.coerceIn(lo, hi)
    }
}
