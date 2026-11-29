package dev.counterproof.app.engine.proximity

import kotlin.math.ln1p

/**
 * The proximity formula of blueprint Section 4.1, for one chain of `k` gates where `i` is the first gate whose wanted
 * outcome has not happened and `d` its distance (`D` when the atom was never evaluated):
 *
 * ```text
 * norm(0)        = 0
 * norm(d >= 1)   = P + (1 - P) * min(1, ln(1 + (d - 1)) / ln(1 + (D - 1)))    P = MIN_FAIL_PENALTY, D = magnitude
 * fitness        = (k - 1 - i) + norm(d)            in [0, k]
 * chainProximity = 1 - fitness / k
 * ```
 *
 * The logarithm makes halving the remaining distance move the ladder by the same amount at any scale. A gate that
 * still fails always costs at least [MIN_FAIL_PENALTY] of its rung, so an off-by-one miss (`d = 1`) no longer reads as
 * "almost there" on a one-gate chain. `Double` is used here by design; none of it reaches the VM or a trace hash.
 */
object Normalizer {
    /** The smallest share of a rung a failing gate costs, however small its distance. */
    private const val MIN_FAIL_PENALTY = 0.25

    fun norm(d: Long, magnitude: Long): Double {
        if (d <= 0L) return 0.0
        if (d == Long.MAX_VALUE) return 1.0
        val bound = if (magnitude < 1L) 1L else magnitude
        val raw = if (bound <= 1L) 1.0 else ln1p((d - 1).toDouble()) / ln1p((bound - 1).toDouble())
        val clamped = if (raw > 1.0) 1.0 else raw
        return MIN_FAIL_PENALTY + (1.0 - MIN_FAIL_PENALTY) * clamped
    }

    /** `(k - 1 - i) + norm(d)`; 0 when the chain is reached. */
    fun fitness(p: ChainProgress, magnitude: Long): Double {
        val k = p.chain.size
        if (p.reached || k == 0) return 0.0
        return (k - 1 - p.index) + norm(p.distance, magnitude)
    }

    /** `1 - fitness / k`; 1.0 when every gate passed. */
    fun chainProximity(p: ChainProgress, magnitude: Long): Double {
        val k = p.chain.size
        if (p.reached || k == 0) return 1.0
        return 1.0 - fitness(p, magnitude) / k
    }
}
