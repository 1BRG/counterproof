package dev.counterproof.app.engine.distill

import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.BehaviourSignature
import dev.counterproof.app.engine.run.LaneRun
import dev.counterproof.app.engine.vm.TrapKind

/** What a distilled suite must achieve (blueprint Section 4.5). */
sealed interface Obligation {
    /** Some test must make this lane differ from the accepted behaviour. */
    data class Kill(val lane: Int) : Obligation

    /** Some test must make these two lanes differ from each other. */
    data class Separate(val laneA: Int, val laneB: Int) : Obligation
}

/**
 * Which candidate test meets which obligation: one bitset row per test, bit `o` set when test `t` covers obligation `o`.
 */
class KillMatrix(val tests: List<Probe>, val obligations: List<Obligation>, private val rows: Array<LongArray>) {
    init {
        require(rows.size == tests.size) { "${rows.size} rows for ${tests.size} tests" }
        val words = (obligations.size + 63) ushr 6
        require(rows.all { it.size >= words }) { "every row needs $words words" }
    }

    fun covers(test: Int, obligation: Int): Boolean = (rows[test][obligation ushr 6] and (1L shl (obligation and 63))) != 0L

    /** The obligations [test] covers, ascending. */
    fun coverOf(test: Int): List<Int> = obligations.indices.filter { covers(test, it) }

    /** Whether any test covers [obligation]. */
    fun coverable(obligation: Int): Boolean = tests.indices.any { covers(it, obligation) }

    companion object {
        /** A matrix from a predicate (tests and hand-built tables). */
        fun of(tests: List<Probe>, obligations: List<Obligation>, covers: (test: Int, obligation: Int) -> Boolean): KillMatrix {
            val words = (obligations.size + 63) ushr 6
            val rows = Array(tests.size) { t ->
                LongArray(words).also { row ->
                    for (o in obligations.indices) if (covers(t, o)) row[o ushr 6] = row[o ushr 6] or (1L shl (o and 63))
                }
            }
            return KillMatrix(tests, obligations, rows)
        }

        /**
         * The matrix of [tests] from their lane runs ([runs]`[t]` holds test `t`'s run of every lane in [lanes]).
         *
         * Obligations, in order: one [Obligation.Kill] per lane of [killLanes] (distinct, never [accepted]), then one
         * [Obligation.Separate] for every pair `a < b` of [lanes] that at least one test tells apart. A test covers
         * `Kill(l)` when lane `l` behaves differently from [accepted] on it, and `Separate(a, b)` when `a` and `b` behave
         * differently ([BehaviourSignature.same]). A lane that did not run or trapped with `ContractViolation` covers
         * nothing on that test.
         */
        fun build(tests: List<Probe>, runs: List<List<LaneRun>>, accepted: Int, killLanes: List<Int>, lanes: List<Int>): KillMatrix {
            require(runs.size == tests.size) { "${runs.size} run lists for ${tests.size} tests" }
            fun runOf(t: Int, lane: Int): LaneRun? = runs[t].firstOrNull { it.lane == lane }?.takeUnless { it.trappedWith(TrapKind.ContractViolation) }
            fun differ(t: Int, a: Int, b: Int): Boolean {
                val ra = runOf(t, a) ?: return false
                val rb = runOf(t, b) ?: return false
                return !BehaviourSignature.same(ra, rb)
            }
            val obligations = ArrayList<Obligation>()
            for (lane in killLanes.distinct()) if (lane != accepted) obligations += Obligation.Kill(lane)
            val sorted = lanes.distinct().sorted()
            for (i in sorted.indices) {
                for (j in i + 1 until sorted.size) {
                    val a = sorted[i]
                    val b = sorted[j]
                    if (tests.indices.any { differ(it, a, b) }) obligations += Obligation.Separate(a, b)
                }
            }
            return of(tests, obligations) { t, o ->
                when (val ob = obligations[o]) {
                    is Obligation.Kill -> differ(t, ob.lane, accepted)
                    is Obligation.Separate -> differ(t, ob.laneA, ob.laneB)
                }
            }
        }
    }
}
