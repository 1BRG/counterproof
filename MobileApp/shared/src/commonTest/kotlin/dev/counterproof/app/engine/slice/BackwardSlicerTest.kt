package dev.counterproof.app.engine.slice

import dev.counterproof.app.engine.KiteTestSupport.chunk
import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.RecordedLane
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.Vm
import dev.counterproof.app.engine.vm.trace.TraceRecorder
import dev.counterproof.app.fixtures.CaseFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Slices compared with hand-computed ones (blueprint Section 4.4); comments give the steps and their reads. */
class BackwardSlicerTest {
    private fun record(source: String, vararg values: ProbeValue): RecordedLane {
        val src = source.trimIndent()
        return RecordedLane.of(0, TraceRecorder.record(Vm(chunk(src)), Probe(values.toList())), src.lines().size)
    }

    private fun steps(slice: Slice, total: Long): List<Int> = (1..total.toInt()).filter { slice.containsStep(it) }

    private fun p(param: Int, index: Int = InputRef.WHOLE) = InputRef(param, index)

    @Test
    fun deadWritesAreLeftOut() {
        // 1 a = x + 1 (x) | 2 b = y * 2 (y) | 3 c = a * 3 (1) | 4 d = b + 5 (2) | 5 c = c - 1 (3) | 6 return c (5)
        val lane = record(
            """
            fun solve(x: Int, y: Int): Int {
                val a = x + 1
                val b = y * 2
                var c = a * 3
                val d = b + 5
                c = c - 1
                return c
            }
            """,
            int(4),
            int(5),
        )
        assertEquals("14", lane.run.valueText)
        val slice = assertNotNull(lane.defaultSlice)
        assertEquals(6, slice.criterion)
        assertEquals(listOf(1, 3, 5, 6), steps(slice, lane.steps))
        assertEquals(4, slice.stepCount)
        assertEquals(setOf(2, 4, 6, 7), slice.lines)
        assertEquals(setOf(p(0)), slice.inputs)
        // The dead `d` has its own slice: the y half of the program.
        val dead = assertNotNull(lane.slice(4))
        assertEquals(listOf(2, 4), steps(dead, lane.steps))
        assertEquals(setOf(p(1)), dead.inputs)
    }

    @Test
    fun theGoverningConditionAndWhatItReadsAreIncluded() {
        // 1 r = 0 | 2 unused = t + 1 (t) | 3 if (a[1] > t) (a[1], t) | 4 r = 10, ctrl 3 | 5 return r (4)
        val lane = record(
            """
            fun solve(a: IntArray, t: Int): Int {
                var r = 0
                val unused = t + 1
                if (a[1] > t) {
                    r = 10
                } else {
                    r = a[0]
                }
                return r
            }
            """,
            ints(5, 9),
            int(3),
        )
        assertEquals("10", lane.run.valueText)
        val g = assertNotNull(lane.graph)
        assertEquals(3, g.ctrlParent[4])
        assertEquals(0, g.ctrlParent[5]) // the `if` closed at its join
        val slice = assertNotNull(lane.defaultSlice)
        assertEquals(listOf(3, 4, 5), steps(slice, lane.steps))
        assertEquals(setOf(4, 5, 9), slice.lines) // not the untaken `r = a[0]` (line 7), `r = 0` or `unused`
        assertEquals(setOf(p(0, 1), p(1)), slice.inputs) // not a[0]
    }

    @Test
    fun aLoopSliceNamesTheElementsThatMadeTheDifference() {
        // longest-run Suspect on [7, 3, 3, 9] returns 3, the Reference 2. Steps: 1 best = 1, 2 run = 1, 3 for (i = 1),
        // 4 if (a[1] >= a[0]), 5 run = 1, 6 best, 7 for (i = 2), 8 if (a[2] >= a[1]) <- the lanes part here,
        // 9 run++, 10 best, 11 for (i = 3), 12 if, 13 run++, 14 best, 15 return best.
        val case = CaseFixtures.longestRun()
        val recorded = CaseFixtures.engine.record(case, Probe(ints(7, 3, 3, 9)))
        val suspect = recorded.lane(0)!!
        assertEquals("3", suspect.run.valueText)
        assertEquals(15L, suspect.steps)
        val g = assertNotNull(suspect.graph)
        // Input ids: 0 = a as a whole, 1 + k = a[k]. Step 8 reads a[2], a[1] and i (written by step 7).
        assertEquals(listOf(DependenceGraph.inputTag(3), DependenceGraph.inputTag(2), 7), g.dataOf(8).toList())
        assertEquals(7, g.ctrlParent[8])
        assertEquals(3, g.ctrlParent[7]) // each iteration hangs off the previous loop test
        assertEquals(8, g.ctrlParent[9])

        // The default slice starts at the divergence: the decision on a[2] >= a[1].
        val atSplit = assertNotNull(suspect.defaultSlice)
        assertEquals(8, atSplit.criterion)
        assertEquals(listOf(3, 7, 8), steps(atSplit, suspect.steps))
        assertEquals(setOf(p(0), p(0, 1), p(0, 2)), atSplit.inputs) // a's length, a[1] and a[2]
        assertEquals(setOf(4, 6), atSplit.lines)

        // The slice of the result covers every step except the dead initial `run = 1`.
        val ofResult = assertNotNull(suspect.slice(15))
        assertEquals((1..15).filter { it != 2 }, steps(ofResult, suspect.steps))
        assertEquals(setOf(p(0), p(0, 0), p(0, 1), p(0, 2), p(0, 3)), ofResult.inputs)
    }

    @Test
    fun valuesFlowThroughCallsAndReturns() {
        // 1 p = x + 1 (x) | 2 q = y + 2 (y) | 3 r = scale(p, z) (1, z, 5) | 4 unused = k - 1 (3) | 5 return v * k (3)
        // | 6 return r (3). Helper steps hang off the call step.
        val lane = record(
            """
            fun scale(v: Int, k: Int): Int {
                val unused = k - 1
                return v * k
            }

            fun solve(x: Int, y: Int, z: Int): Int {
                val p = x + 1
                val q = y + 2
                val r = scale(p, z)
                return r
            }
            """,
            int(4),
            int(5),
            int(3),
        )
        assertEquals("15", lane.run.valueText)
        val g = assertNotNull(lane.graph)
        assertEquals(3, g.ctrlParent[4])
        assertEquals(3, g.ctrlParent[5])
        assertEquals(listOf(DependenceGraph.inputTag(2), 1, 5), g.dataOf(3).toList())
        val slice = assertNotNull(lane.defaultSlice)
        assertEquals(listOf(1, 3, 5, 6), steps(slice, lane.steps))
        assertEquals(setOf(3, 7, 9, 10), slice.lines)
        assertEquals(setOf(p(0), p(2)), slice.inputs) // x and z; y only feeds the dead q
    }

    @Test
    fun aTrapSlicesFromTheTrappingStep() {
        // mean-empty Suspect on []: 1 sum = 0 | 2 for (a.size) | 3 return sum / a.size -> DivideByZero (1, a.size)
        val lane = record(
            """
            fun solve(a: IntArray): Int {
                var sum = 0
                for (x in a) {
                    //@target a.size == 0
                    sum += x
                }
                return sum / a.size
            }
            """,
            ints(),
        )
        assertEquals(TrapKind.DivideByZero, lane.run.trap?.kind)
        val g = assertNotNull(lane.graph)
        assertEquals(3, g.defaultCriterion)
        val slice = assertNotNull(lane.defaultSlice)
        assertEquals(listOf(1, 3), steps(slice, lane.steps))
        assertEquals(setOf(2, 7), slice.lines)
        assertEquals(setOf(p(0)), slice.inputs)
    }

    @Test
    fun outOfRangeCriteriaGiveTheEmptySlice() {
        val lane = record("fun solve(x: Int): Int {\n    return x\n}", int(1))
        val g = assertNotNull(lane.graph)
        assertSame(Slice.Empty, BackwardSlicer.slice(g, lane.log, lane.chunk.sites, 0))
        assertSame(Slice.Empty, BackwardSlicer.slice(g, lane.log, lane.chunk.sites, 2))
        assertEquals(null, lane.slice(9))
        assertFalse(Slice.Empty.containsStep(1))
        assertTrue(lane.defaultSlice!!.containsStep(1))
    }
}
