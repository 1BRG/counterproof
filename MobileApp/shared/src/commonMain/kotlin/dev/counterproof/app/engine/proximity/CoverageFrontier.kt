package dev.counterproof.app.engine.proximity

import dev.counterproof.app.engine.run.LaneRun

/**
 * The `(lane, atomId, outcome)` triples a session has produced so far (atom ids are per lane). With no authored target,
 * the Gauge aims at the nearest triple not yet seen; once a committed probe produces it, the frontier moves on.
 */
class CoverageFrontier(atomCounts: List<Int>) {
    private val seen: Array<BooleanArray> = Array(atomCounts.size) { BooleanArray(atomCounts[it] * 2) }

    val laneCount: Int get() = seen.size

    /** Number of triples seen. */
    var covered: Int = 0
        private set

    /** Number of triples that exist. */
    val total: Int = seen.sumOf { it.size }

    fun atomCount(lane: Int): Int = seen[lane].size / 2

    fun isCovered(lane: Int, atomId: Int, outcome: Boolean): Boolean = seen[lane][slot(atomId, outcome)]

    /** Marks every outcome [outcomes] produced on [lane]; returns how many were new. */
    fun absorb(lane: Int, outcomes: AtomOutcomes): Int {
        val row = seen[lane]
        var gained = 0
        for (a in 0 until minOf(outcomes.atomCount, row.size / 2)) {
            if (outcomes.wasFalse(a) && !row[slot(a, false)]) {
                row[slot(a, false)] = true
                gained++
            }
            if (outcomes.wasTrue(a) && !row[slot(a, true)]) {
                row[slot(a, true)] = true
                gained++
            }
        }
        covered += gained
        return gained
    }

    /** Absorbs every lane run that kept its atoms; returns the coverage gain. */
    fun absorb(runs: List<LaneRun>): Int = runs.sumOf { run -> run.atoms?.let { absorb(run.lane, it) } ?: 0 }

    /** Whether [outcomes] on [lane] would add a triple. */
    fun wouldGain(lane: Int, outcomes: AtomOutcomes): Boolean {
        val row = seen[lane]
        for (a in 0 until minOf(outcomes.atomCount, row.size / 2)) {
            if (outcomes.wasFalse(a) && !row[slot(a, false)]) return true
            if (outcomes.wasTrue(a) && !row[slot(a, true)]) return true
        }
        return false
    }

    /** Every unseen triple, by lane, then atom, false before true. */
    fun uncovered(): List<AtomOutcome> {
        val out = ArrayList<AtomOutcome>()
        for (lane in seen.indices) {
            for (a in 0 until seen[lane].size / 2) {
                if (!seen[lane][slot(a, false)]) out += AtomOutcome(lane, a, false)
                if (!seen[lane][slot(a, true)]) out += AtomOutcome(lane, a, true)
            }
        }
        return out
    }

    fun reset() {
        for (row in seen) row.fill(false)
        covered = 0
    }

    private fun slot(atomId: Int, outcome: Boolean): Int = atomId * 2 + if (outcome) 1 else 0
}
