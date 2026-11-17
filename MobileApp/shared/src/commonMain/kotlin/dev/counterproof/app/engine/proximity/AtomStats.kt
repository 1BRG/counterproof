package dev.counterproof.app.engine.proximity

/**
 * Per-run minimum branch distances of every atom. `minTrue[i] == 0` means atom `i` was observed true;
 * [Long.MAX_VALUE] means it was never evaluated. [hits] counts evaluations.
 */
class AtomStats(val atomCount: Int) {
    val minTrue = LongArray(atomCount) { Long.MAX_VALUE }
    val minFalse = LongArray(atomCount) { Long.MAX_VALUE }
    val hits = LongArray(atomCount)

    fun record(atomId: Int, distTrue: Long, distFalse: Long) {
        if (distTrue < minTrue[atomId]) minTrue[atomId] = distTrue
        if (distFalse < minFalse[atomId]) minFalse[atomId] = distFalse
        hits[atomId]++
    }

    fun reset() {
        minTrue.fill(Long.MAX_VALUE)
        minFalse.fill(Long.MAX_VALUE)
        hits.fill(0)
    }

    fun wasTrue(atomId: Int): Boolean = minTrue[atomId] == 0L

    fun wasFalse(atomId: Int): Boolean = minFalse[atomId] == 0L

    fun evaluated(atomId: Int): Boolean = hits[atomId] > 0
}
