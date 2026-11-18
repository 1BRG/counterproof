package dev.counterproof.app.engine.proximity

/**
 * Which recorded distance of an atom a gate is measured with.
 *
 * - [Minimum]: the smallest distance over the whole run. Used for lane targets: an atom is only evaluated after every
 *   earlier gate of its chain went the wanted way, so the minimum is already conditioned on the chain's prefix.
 * - [Last]: the distance at the atom's most recent evaluation. Used for a failing contract rule: inside a loop
 *   (`for (x in a) require(x in 0..1000)`) only the evaluation that actually failed says how far the probe is from
 *   validity; an earlier passing iteration would otherwise mask it.
 */
enum class DistanceMode { Minimum, Last }

/** Read access to which outcomes of each atom a run produced. Implemented by [AtomStats] and [AtomSnapshot]. */
interface AtomOutcomes {
    val atomCount: Int

    fun wasTrue(atomId: Int): Boolean

    fun wasFalse(atomId: Int): Boolean

    fun outcome(atomId: Int, wanted: Boolean): Boolean = if (wanted) wasTrue(atomId) else wasFalse(atomId)
}

/** One atom outcome of one lane: the unit of coverage (atom ids are scoped per compiled lane). */
data class AtomOutcome(val lane: Int, val atomId: Int, val outcome: Boolean)

/**
 * An immutable copy of a lane's [AtomStats] kept in a [dev.counterproof.app.engine.run.LaneRun]: the hit bitsets
 * (bit `i` of `trueHits` = atom `i` was observed true) and the per-run minimum distances.
 */
class AtomSnapshot(
    override val atomCount: Int,
    private val trueHits: LongArray,
    private val falseHits: LongArray,
    private val minTrue: LongArray,
    private val minFalse: LongArray,
) : AtomOutcomes {
    override fun wasTrue(atomId: Int): Boolean = bit(trueHits, atomId)

    override fun wasFalse(atomId: Int): Boolean = bit(falseHits, atomId)

    fun evaluated(atomId: Int): Boolean = minTrue[atomId] != Long.MAX_VALUE || minFalse[atomId] != Long.MAX_VALUE

    /** The minimum distance of [atomId] to [wanted] ([Long.MAX_VALUE] when never evaluated). */
    fun minDistance(atomId: Int, wanted: Boolean): Long = if (wanted) minTrue[atomId] else minFalse[atomId]

    /** Number of distinct atom outcomes observed. */
    val coverage: Int get() = trueHits.sumOf { it.countOneBits() } + falseHits.sumOf { it.countOneBits() }

    companion object {
        fun of(stats: AtomStats): AtomSnapshot {
            val words = (stats.atomCount + 63) ushr 6
            val t = LongArray(words)
            val f = LongArray(words)
            for (i in 0 until stats.atomCount) {
                if (stats.wasTrue(i)) t[i ushr 6] = t[i ushr 6] or (1L shl (i and 63))
                if (stats.wasFalse(i)) f[i ushr 6] = f[i ushr 6] or (1L shl (i and 63))
            }
            return AtomSnapshot(stats.atomCount, t, f, stats.minTrue.copyOf(), stats.minFalse.copyOf())
        }

        private fun bit(words: LongArray, i: Int): Boolean = (words[i ushr 6] ushr (i and 63)) and 1L != 0L
    }
}
