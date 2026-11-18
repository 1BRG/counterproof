package dev.counterproof.app.engine.debrief

/**
 * A session's Efficiency and rating score (blueprint Section 4.5):
 *
 * ```text
 * S_size     = min(1, (elements(referenceMinimal) + 1) / (elements(firstWitnessAsBuilt) + 1))
 * S_probes   = 1 / (1 + max(0, validProbes - par) / par)
 * S_valid    = validProbes / totalProbes
 * Efficiency = round(100 * (0.5 * S_size + 0.3 * S_probes + 0.2 * S_valid))     0 when no witness was found
 * ```
 *
 * The score is computed with exact rational arithmetic in `Long` (half rounds up), so it is the same number on every
 * device and never lands on the wrong side of a `.5` through floating-point error. Inputs are clamped to
 * `0..`[MAX_COUNT] first so the products cannot overflow; no real session comes near that bound.
 *
 * The rating score is 1.0 for a witness found within `3 * par` valid probes with no Reveal, 0.75 for a witness found
 * after a Reveal or beyond that count, and 0.0 when no witness was found (the case was abandoned).
 */
object Efficiency {
    /** Upper clamp for element and probe counts in the exact computation. */
    const val MAX_COUNT: Long = 100_000L

    /** The par a case uses when its manifest gives none. */
    const val DEFAULT_PAR: Int = 6

    const val SCORE_CLEAN: Double = 1.0
    const val SCORE_ASSISTED: Double = 0.75
    const val SCORE_NONE: Double = 0.0

    /** The three sub-scores (for display) and the rounded Efficiency. */
    data class Breakdown(val sSize: Double, val sProbes: Double, val sValid: Double, val efficiency: Int)

    /**
     * The Efficiency in `0..100`. [firstWitnessElements] is null when no witness was found (the result is then 0).
     * [referenceElements] is the element count of the reference minimal witness. [parProbes] below 1 counts as 1; a
     * session with no probes at all has `S_valid = 0`.
     */
    fun of(firstWitnessElements: Int?, referenceElements: Int, validProbes: Int, totalProbes: Int, parProbes: Int): Int {
        if (firstWitnessElements == null) return 0
        val w1 = clamp(firstWitnessElements) + 1 // elements(firstWitnessAsBuilt) + 1
        val r1 = minOf(clamp(referenceElements) + 1, w1) // min(1, r1 / w1) as min(r1, w1) / w1
        val total = clamp(totalProbes)
        val valid = minOf(clamp(validProbes), total)
        val par = parProbes.coerceAtLeast(1).toLong().coerceAtMost(MAX_COUNT)
        val pd = par + maxOf(0L, valid - par) // S_probes = par / pd
        if (total == 0L) {
            // S_valid = 0: 100 * (0.5 r1 / w1 + 0.3 par / pd) = (50 r1 pd + 30 par w1) / (w1 pd)
            return roundHalfUp(50 * r1 * pd + 30 * par * w1, w1 * pd)
        }
        // 100 * (0.5 r1 / w1 + 0.3 par / pd + 0.2 valid / total) over the common denominator w1 * pd * total.
        val den = w1 * pd * total
        val num = 50 * r1 * pd * total + 30 * par * w1 * total + 20 * valid * w1 * pd
        return roundHalfUp(num, den)
    }

    /** [of] with its sub-scores, for the Debrief. */
    fun breakdown(firstWitnessElements: Int?, referenceElements: Int, validProbes: Int, totalProbes: Int, parProbes: Int): Breakdown {
        val efficiency = of(firstWitnessElements, referenceElements, validProbes, totalProbes, parProbes)
        if (firstWitnessElements == null) return Breakdown(0.0, 0.0, 0.0, 0)
        val w1 = clamp(firstWitnessElements) + 1
        val r1 = minOf(clamp(referenceElements) + 1, w1)
        val total = clamp(totalProbes)
        val valid = minOf(clamp(validProbes), total)
        val par = parProbes.coerceAtLeast(1).toLong().coerceAtMost(MAX_COUNT)
        val pd = par + maxOf(0L, valid - par)
        return Breakdown(
            sSize = r1.toDouble() / w1,
            sProbes = par.toDouble() / pd,
            sValid = if (total == 0L) 0.0 else valid.toDouble() / total,
            efficiency = efficiency,
        )
    }

    /**
     * The session's rating score: [SCORE_CLEAN] for a witness within `3 * par` valid probes and no Reveal,
     * [SCORE_ASSISTED] for a witness after a Reveal or beyond that count, [SCORE_NONE] without a witness.
     */
    fun ratingScore(witnessFound: Boolean, validProbes: Int, parProbes: Int, revealsUsed: Int): Double = when {
        !witnessFound -> SCORE_NONE
        revealsUsed <= 0 && validProbes.toLong() <= 3L * parProbes.coerceAtLeast(1) -> SCORE_CLEAN
        else -> SCORE_ASSISTED
    }

    private fun clamp(x: Int): Long = x.toLong().coerceIn(0L, MAX_COUNT)

    /** `round(num / den)` with halves rounded up; both non-negative, `den > 0`. */
    private fun roundHalfUp(num: Long, den: Long): Int = ((2 * num + den) / (2 * den)).toInt()
}
