package dev.counterproof.app.engine.proximity

import kotlin.math.ln1p

/**
 * The proximity formula of blueprint Section 4.1, for one chain of `k` gates where `i` is the first gate whose wanted
 * outcome has not happened and `d` its distance (`D` when the atom was never evaluated):
 *
 * ```text
 * norm(d)        = min(1, ln(1 + d) / ln(1 + D))     D = the case's magnitude bound
 * fitness        = (k - 1 - i) + norm(d)            in [0, k]
 * chainProximity = 1 - fitness / k
 * ```
 *
 * The logarithm makes halving the remaining distance move the ladder by the same amount at any scale. `Double` is
 * used here by design; none of it reaches the VM or a trace hash.
 */
object Normalizer {
    fun norm(d: Long, magnitude: Long): Double {
        if (d <= 0L) return 0.0
        if (d == Long.MAX_VALUE) return 1.0
        val bound = if (magnitude < 1L) 1L else magnitude
        val v = ln1p(d.toDouble()) / ln1p(bound.toDouble())
        return if (v > 1.0) 1.0 else v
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
