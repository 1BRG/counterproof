package dev.counterproof.app.engine.proximity

/**
 * Per-run branch distances of every atom (blueprint Section 4.1).
 *
 * - [minTrue] / [minFalse]: the minimum over every evaluation. `minTrue[i] == 0` means atom `i` was observed true;
 *   [Long.MAX_VALUE] means it was never evaluated.
 * - [lastTrue] / [lastFalse]: the distances of the most recent evaluation, so a failing `require` inside a loop is
 *   measured at the iteration that failed (see [DistanceMode.Last]).
 * - [hits] counts evaluations.
 *
 * Reusable across runs: [reset] refills the arrays without reallocating.
 */
class AtomStats(override val atomCount: Int) : AtomOutcomes {
    val minTrue = LongArray(atomCount) { Long.MAX_VALUE }
    val minFalse = LongArray(atomCount) { Long.MAX_VALUE }
    val lastTrue = LongArray(atomCount) { Long.MAX_VALUE }
    val lastFalse = LongArray(atomCount) { Long.MAX_VALUE }
    val hits = LongArray(atomCount)

    fun record(atomId: Int, distTrue: Long, distFalse: Long) {
        if (distTrue < minTrue[atomId]) minTrue[atomId] = distTrue
        if (distFalse < minFalse[atomId]) minFalse[atomId] = distFalse
        lastTrue[atomId] = distTrue
        lastFalse[atomId] = distFalse
        hits[atomId]++
    }

    fun reset() {
        minTrue.fill(Long.MAX_VALUE)
        minFalse.fill(Long.MAX_VALUE)
        lastTrue.fill(Long.MAX_VALUE)
        lastFalse.fill(Long.MAX_VALUE)
        hits.fill(0)
    }

    override fun wasTrue(atomId: Int): Boolean = minTrue[atomId] == 0L

    override fun wasFalse(atomId: Int): Boolean = minFalse[atomId] == 0L

    fun evaluated(atomId: Int): Boolean = hits[atomId] > 0

    /**
     * The distance of [atomId] from producing [wanted]: 0 when it did, [Long.MAX_VALUE] when it was never evaluated.
     * An out-of-range id (an atom of another program) reads as never evaluated.
     */
    fun distance(atomId: Int, wanted: Boolean, mode: DistanceMode = DistanceMode.Minimum): Long {
        if (atomId !in 0 until atomCount) return Long.MAX_VALUE
        return when (mode) {
            DistanceMode.Minimum -> if (wanted) minTrue[atomId] else minFalse[atomId]
            DistanceMode.Last -> if (wanted) lastTrue[atomId] else lastFalse[atomId]
        }
    }
}
