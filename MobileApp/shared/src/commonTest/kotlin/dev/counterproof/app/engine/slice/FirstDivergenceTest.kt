package dev.counterproof.app.engine.slice

import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.BehaviourSignature
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.CaseFixtures.engine
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pinned divergence steps and messages (blueprint Section 4.4), and what-if forks. */
class FirstDivergenceTest {
    private suspend fun corpus(id: String): Pair<CompiledCase, Probe> {
        val spec = CaseFixtures.loadSpec(id)
        return CaseFixtures.compile(spec) to spec.manifest.referenceWitness!!
    }

    private fun scalarCase(id: String, suspect: String, reference: String, vararg names: String): CompiledCase {
        val params = names.joinToString { "$it: Int" }
        return CaseFixtures.compile(
            CaseFixtures.refute(
                id,
                suspect,
                reference,
                contract = "fun contract($params) {\n    require(${names.first()} >= 0)\n}",
                schema = InputSchema(names.map { ParamSpec(it, ParamType.IntP(0, Int.MAX_VALUE)) }),
            ),
        )
    }

    @Test
    fun longestRunTakesDifferentBranchesAtTheComparison() = runTest {
        // [0, 0]: steps 1-3 agree (best, run, for); step 4 is `a[i] >= a[i - 1]` against `a[i] > a[i - 1]`.
        val (case, probe) = corpus("longest-run")
        assertEquals(listOf(0, 0), (probe.values.single() as dev.counterproof.app.engine.probe.ProbeValue.IntArrV).values)
        val recorded = engine.record(case, probe)
        assertEquals(setOf(0 to 1), recorded.alignedPairs)
        assertEquals(Split.State(0, 1, 4, 4, 6, "took different branches at line 6"), recorded.firstDivergence)
        assertIs<Split.Output>(recorded.split)
        assertEquals(4, recorded.lane(0)!!.defaultSlice!!.criterion)
        assertEquals(Split.State(0, 1, 4, 4, 6, "took different branches at line 6"), FirstDivergence.find(recorded.lane(0)!!, recorded.lane(1)!!))

        // On [7, 3, 3, 9] the comparison only splits the lanes on its second evaluation (3 >= 3 vs 3 > 3): the
        // first `if` differs in text alone, and both lanes take its else branch.
        val longer = engine.record(CaseFixtures.longestRun(), Probe(ints(7, 3, 3, 9)))
        assertEquals(Split.State(0, 1, 8, 8, 6, "took different branches at line 6"), longer.firstDivergence)
    }

    @Test
    fun counterpartStatementsReportTheValueTheyWrote() {
        // Aligned at exactly 3/5 = 0.6: `var l`, `var h` and `return mid` are shared, the midpoints differ.
        val case = scalarCase(
            "midpoint-aligned",
            """
            fun solve(lo: Int, hi: Int): Int {
                var l = lo
                var h = hi
                val mid = (l + h) / 2
                return mid
            }
            """,
            """
            fun solve(lo: Int, hi: Int): Int {
                var l = lo
                var h = hi
                val mid = l + (h - l) / 2
                return mid
            }
            """,
            "lo",
            "hi",
        )
        assertEquals(TraceAlignment.Overlap(3, 5), TraceAlignment.overlap(case.lanes[0].chunk, case.lanes[1].chunk))
        val probe = Probe(int(1), int(Int.MAX_VALUE))
        val recorded = engine.record(case, probe)
        assertEquals(Split.State(0, 1, 3, 3, 4, "mid = -1073741824 vs 1073741824"), recorded.firstDivergence)

        // What-if: overwrite the overflowed `mid` at the divergence step and the Suspect agrees with the Reference.
        val suspect = recorded.lane(0)!!
        val mid = assertIs<WatchRef.Local>(suspect.seek(3)!!.resolve("mid"))
        val fixed = engine.fork(recorded, ForkRequest(0, 3, mid, 1_073_741_824))
        assertTrue(fixed.outcomeChanged)
        assertEquals("1073741824", fixed.run.valueText)
        assertTrue(BehaviourSignature.same(fixed.run, recorded.lane(1)!!.run))
        assertEquals(suspect.steps, fixed.run.steps)
        assertEquals(suspect.log.siteAt.toList(), fixed.log.siteAt.toList())
        // Writing back the value it already had changes nothing.
        assertFalse(engine.fork(recorded, ForkRequest(0, 3, mid, -1_073_741_824)).outcomeChanged)
    }

    @Test
    fun theSameStatementWritingDifferentValuesIsReportedAfterTextualDifferences() {
        // `val big` / `val one` differ only in text (same values, Int against Long); `val next = big + one` is the same
        // statement in both lanes and wraps only in the Suspect. 6 shared fingerprints of 10: aligned.
        val suspect = """
            fun solve(x: Int): Long {
                var count = 0
                count++
                val k = x
                count += k
                val big = 2147483647
                val one = 1
                val next = big + one
                return next.toLong()
            }
        """
        val reference = suspect.replace("val big = 2147483647", "val big = 2147483647L").replace("val one = 1", "val one = 1L")
        val case = scalarCase("wrap-aligned", suspect, reference, "x")
        assertEquals(TraceAlignment.Overlap(6, 10), TraceAlignment.overlap(case.lanes[0].chunk, case.lanes[1].chunk))
        assertTrue(TraceAlignment.areAligned(case.lanes[0].chunk, case.lanes[1].chunk))
        val recorded = engine.record(case, Probe(int(2)))
        assertEquals(Split.State(0, 1, 7, 7, 8, "next = -2147483648 vs 2147483648"), recorded.firstDivergence)
    }

    @Test
    fun aLoopThatStopsEarlyTookADifferentBranchAtItsHeader() {
        // window-last with the windows inlined in both lanes: only the outer loop's bound differs (`until` vs `..`).
        val suspect = """
            fun solve(a: IntArray, k: Int): Int {
                var best = 0
                for (i in 0 until a.size - k) {
                    var sum = 0
                    for (j in i until i + k) {
                        sum += a[j]
                    }
                    best = maxOf(best, sum)
                }
                return best
            }
        """
        val reference = suspect.replace("for (i in 0 until a.size - k)", "for (i in 0..a.size - k)")
        val case = CaseFixtures.compile(
            CaseFixtures.refute(
                "window-aligned",
                suspect,
                reference,
                contract = "fun contract(a: IntArray, k: Int) {\n    require(k >= 1 && k <= a.size)\n}",
                schema = InputSchema(listOf(ParamSpec("a", ParamType.IntArrP(1, 16, -100, 100)), ParamSpec("k", ParamType.IntP(1, 16)))),
            ),
        )
        assertEquals(TraceAlignment.Overlap(6, 8), TraceAlignment.overlap(case.lanes[0].chunk, case.lanes[1].chunk))
        // [0, 1], k = 1: both lanes run the window at i = 0 (steps 1-6); then the Suspect returns while the Reference
        // runs its loop header again for i = 1.
        val recorded = engine.record(case, Probe(ints(0, 1), int(1)))
        assertEquals(listOf("0", "1"), recorded.lanes.map { it.run.valueText })
        assertEquals(Split.State(0, 1, 7, 7, 3, "took different branches at line 3"), recorded.firstDivergence)
    }

    @Test
    fun unalignedCorpusPairsHaveNoStepMarker() = runTest {
        // Section 4.4: aligned means a fingerprint Jaccard similarity of at least 0.6. These Refute pairs rewrite most
        // of their statements, so Replay shows each lane's own slice and output chip instead of a step marker.
        val expected = mapOf(
            "midpoint-overflow" to TraceAlignment.Overlap(0, 2),
            "sum-int" to TraceAlignment.Overlap(1, 7),
            "window-last" to TraceAlignment.Overlap(4, 11),
        )
        for ((id, overlap) in expected) {
            val (case, probe) = corpus(id)
            assertEquals(overlap, TraceAlignment.overlap(case.lanes[0].chunk, case.lanes[1].chunk), id)
            val recorded = engine.record(case, probe)
            assertFalse(TraceAlignment.areAligned(recorded.lane(0)!!, recorded.lane(1)!!), id)
            assertNull(FirstDivergence.find(recorded.lane(0)!!, recorded.lane(1)!!), id)
            assertNull(recorded.firstDivergence, id)
            assertTrue(recorded.alignedPairs.isEmpty(), id)
            assertIs<Split.Output>(recorded.split, id)
            // Each lane still has its own slice, from the step that produced its result.
            for (lane in recorded.lanes) assertEquals(lane.graph!!.defaultCriterion, lane.defaultSlice!!.criterion, id)
        }
    }

    @Test
    fun midpointAndSumOverflowStillShowInTheirSlicesAndForks() = runTest {
        val (mid, midProbe) = corpus("midpoint-overflow")
        val m = engine.record(mid, midProbe)
        assertEquals(listOf("-1073741824", "1073741824"), m.lanes.map { it.run.valueText })
        assertEquals(listOf("return" to "-1073741824"), m.lane(0)!!.seek(1)!!.writes.map { it.label to it.formatted })
        assertEquals(setOf(InputRef(0, InputRef.WHOLE), InputRef(1, InputRef.WHOLE)), m.lane(0)!!.defaultSlice!!.inputs)

        // sum-int on [1, 2147483647]: 1 sum = 0, 2 for, 3 sum += x (1), 4 for, 5 sum += x (wraps), 6 return.
        val (sum, sumProbe) = corpus("sum-int")
        val s = engine.record(sum, sumProbe)
        val suspect = s.lane(0)!!
        assertEquals(6L, suspect.steps)
        assertEquals(listOf("sum" to "-2147483648"), suspect.seek(5)!!.writes.map { it.label to it.formatted })
        val acc = assertIs<WatchRef.Local>(suspect.seek(5)!!.resolve("sum"))
        val fork = engine.fork(s, ForkRequest(0, 5, acc, Int.MAX_VALUE.toLong()))
        assertTrue(fork.outcomeChanged)
        assertEquals("2147483647L", fork.run.valueText)
        assertEquals("-2147483648L", suspect.run.valueText)
    }

    @Test
    fun aLaneThatGuardsFirstRunsDifferentStatements() = runTest {
        // mean-empty is aligned (4 of 6 fingerprints) but the Reference starts with its empty-array guard.
        val (case, probe) = corpus("mean-empty")
        val recorded = engine.record(case, probe)
        assertEquals(setOf(0 to 1), recorded.alignedPairs)
        assertEquals(
            Split.State(0, 1, 1, 1, 2, "ran different statements: `var sum = 0` (line 2) vs `if (a.size == 0)` (line 2)"),
            recorded.firstDivergence,
        )
        // The trapping Suspect keeps its trap as the slice criterion: `return sum / a.size` (step 3).
        assertEquals(3, recorded.lane(0)!!.defaultSlice!!.criterion)
        assertEquals(1, recorded.lane(1)!!.defaultSlice!!.criterion)
    }

    @Test
    fun identicalLanesNeverDiverge() {
        val src = "fun solve(x: Int): Int {\n    val y = x * 2\n    return y + 1\n}"
        val case = scalarCase("same", src, src, "x")
        val recorded = engine.record(case, Probe(int(5)))
        assertEquals(setOf(0 to 1), recorded.alignedPairs)
        assertNull(recorded.firstDivergence)
        assertNull(recorded.split)
        assertNotNull(recorded.lane(0)!!.defaultSlice)
    }

    /**
     * Audit of Epic 10: on L01 `[1, 2], [0, 3]` separates `(S1, S2)` (no sort: `[1, 3]` against `[0, 2]`) and
     * `(S3, S4)` (`[0, 2]` against `[0, 3]`), both aligned. Recorded for a Bench focused on `(S3, S4)`, the split and the
     * marked divergence are that pair's, not the first pair's (whose lanes the focused Bench hides).
     */
    @Test
    fun aFocusedLineagePairMarksItsOwnSplitAndDivergence() = runTest {
        val case = CaseFixtures.compile(CaseFixtures.loadSpec("lineage-merge-intervals"))
        val probe = Probe(ProbeValue.IntervalsV(listOf(IntervalV(1, 2), IntervalV(0, 3))))

        val unfocused = engine.record(case, probe)
        assertEquals(listOf(0, 1), assertIs<Split.Output>(unfocused.split).partition.lanes, "no focus: the first pair that separates")
        val first = assertNotNull(unfocused.firstDivergence)
        assertEquals(0 to 1, first.laneA to first.laneB)

        val focused = engine.record(case, probe, preferredPair = 2 to 3)
        assertEquals(listOf(2, 3), assertIs<Split.Output>(focused.split).partition.lanes)
        val d = assertNotNull(focused.firstDivergence)
        assertEquals(2 to 3, d.laneA to d.laneB)
        // Recording only observes: every lane ran exactly as without a focus.
        assertEquals(unfocused.lanes.map { it.run.fuel to it.run.steps }, focused.lanes.map { it.run.fuel to it.run.steps })

        // A preferred pair that was not recorded falls back to the claim's own choice.
        val partial = engine.record(case, probe, lanes = listOf(0, 1), preferredPair = 2 to 3)
        assertEquals(0 to 1, partial.firstDivergence?.let { it.laneA to it.laneB })
    }

    @Test
    fun `hideStatements hides exactly the requested lane's quoted statement`() {
        val what = "ran different statements: `if (c == '`') {` (line 3) vs `return found` (line 4)"
        assertEquals(what, FirstDivergence.hideStatements(what, hideA = false, hideB = false))
        assertEquals("ran different statements: `if (c == '`') {` (line 3) vs `sealed` (line 4)", FirstDivergence.hideStatements(what, hideA = false, hideB = true))
        assertEquals("ran different statements: `sealed` (line 3) vs `return found` (line 4)", FirstDivergence.hideStatements(what, hideA = true, hideB = false))
        assertEquals("ran different statements: `sealed` (line 3) vs `sealed` (line 4)", FirstDivergence.hideStatements(what, hideA = true, hideB = true))
        // Sentences that quote no source are unchanged.
        val branches = "took different branches at line 5"
        assertEquals(branches, FirstDivergence.hideStatements(branches, hideA = true, hideB = true))
    }
}
