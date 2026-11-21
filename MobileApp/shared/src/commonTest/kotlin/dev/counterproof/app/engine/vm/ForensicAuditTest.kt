package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.KiteTestSupport.chunk
import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.RecordedLane
import dev.counterproof.app.engine.slice.FirstDivergence
import dev.counterproof.app.engine.slice.ForkRequest
import dev.counterproof.app.engine.slice.WatchRef
import dev.counterproof.app.engine.vm.trace.StepSnapshot
import dev.counterproof.app.engine.vm.trace.TraceRecorder
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Regression tests from the Epic 6 audit: `//@target` ghost code (including helper calls that allocate and conditions
 * that trap mid-call) never shows up in a forensic recording; keyframes stay deep copies however the state restored
 * from them is mutated, run forward or forked; and the divergence and write-marker edge cases.
 */
class ForensicAuditTest {
    private fun record(source: String, vararg values: ProbeValue): RecordedLane {
        val src = source.trimIndent()
        return RecordedLane.of(0, TraceRecorder.record(Vm(chunk(src)), Probe(values.toList())), src.lines().size)
    }

    /** What a step shows, minus line numbers (a ghost line shifts them). */
    private fun view(s: StepSnapshot) = listOf(s.step, s.functionName, s.depth, s.locals, s.writes, s.callStack, s.trap, s.returnValue)

    @Test
    fun ghostTargetsLeaveStepsDependencesAndSnapshotsUntouched() {
        val input = ints(*IntArray(60) { (it * 37) % 23 - 11 })
        val plain = record(PLAIN_MAX, input)
        val ghosted = record(GHOSTED_MAX, input)

        assertTrue(plain.scrubbable && ghosted.scrubbable)
        assertEquals(plain.steps, ghosted.steps, "ghost code adds no statement steps")
        assertEquals(plain.run.fuel, ghosted.run.fuel, "ghost code costs no fuel")
        assertEquals(plain.run.valueText, ghosted.run.valueText)
        assertTrue(ghosted.log.siteAt.none { ghosted.chunk.sites[it].kind == "target" }, "no step is a //@target site")
        assertTrue(ghosted.lineCounts.keys.none { ghosted.chunk.sites.any { s -> s.kind == "target" && s.line == it } }, "ghost lines carry no heat")

        val gp = assertNotNull(plain.graph)
        val gg = assertNotNull(ghosted.graph)
        assertEquals(gp.steps, gg.steps)
        assertContentEquals(gp.ctrlParent, gg.ctrlParent, "control parents")
        for (s in 0..gp.steps) assertContentEquals(gp.dataOf(s), gg.dataOf(s), "data dependences of step $s")
        assertEquals(gp.inputRefs, gg.inputRefs)
        assertEquals(gp.defaultCriterion, gg.defaultCriterion)
        assertEquals(plain.defaultSlice?.stepCount, ghosted.defaultSlice?.stepCount)
        assertEquals(plain.defaultSlice?.inputs, ghosted.defaultSlice?.inputs)
        assertContentEquals(plain.localWriteSteps("best"), ghosted.localWriteSteps("best"))
        // Keyframes are taken at the same boundaries, and every seek shows the same state.
        assertEquals(plain.ring!!.keyframes.map { it.step }, ghosted.ring!!.keyframes.map { it.step })
        for (s in 0..plain.steps) assertEquals(view(plain.seek(s)!!), view(ghosted.seek(s)!!), "step $s")
    }

    @Test
    fun recordingACaseWithAGhostMatchesTheSameCaseWithout() = runTest {
        val withGhost = CaseFixtures.longestRun()
        val without = CaseFixtures.compile(
            CaseFixtures.refute(
                "longest-run-no-target",
                CaseFixtures.LONGEST_RUN_SUSPECT.lines().filterNot { it.contains("//@target") }.joinToString("\n"),
                CaseFixtures.LONGEST_RUN_REFERENCE,
            ),
        )
        val probe = Probe(ints(7, 3, 3, 9, 4, 4, 8, 1, 6))
        val a = CaseFixtures.engine.record(withGhost, probe)
        val b = CaseFixtures.engine.record(without, probe)
        val la = a.lane(0)!!
        val lb = b.lane(0)!!

        assertEquals(lb.steps, la.steps)
        assertContentEquals(lb.graph!!.ctrlParent, la.graph!!.ctrlParent)
        for (s in 0..la.steps) assertEquals(view(lb.seek(s)!!), view(la.seek(s)!!), "step $s")
        val da = assertNotNull(a.firstDivergence)
        val db = assertNotNull(b.firstDivergence)
        assertEquals(db.stepA, da.stepA, "the ghost line never moves the split step")
        assertEquals(db.stepB, da.stepB)
        assertEquals(la.criterion, lb.criterion)
    }

    @Test
    fun keyframesSurviveMutatingRestoredStatesAndRunningThemForward() {
        val input = ints(*IntArray(40) { it - 7 })
        val lane = record(COLLECTIONS, input)
        assertTrue(lane.scrubbable)
        assertTrue(lane.ring!!.size >= 3, "several keyframes, so restores start from different copies")
        val baseline = (0..lane.steps).map { s -> lane.seek(s)!!.let { listOf(view(it), it.inspect("a"), it.inspect("xs"), it.inspect("m")) } }

        val trace = lane.trace
        for (s in listOf(0L, 1L, 63L, 64L, 65L, 100L, 128L, 150L, lane.steps)) {
            val paused = assertNotNull(trace.pause(s))
            // Vandalise every mutable object the restore handed out, then run the copy to the end.
            val heap = paused.state.heap
            for (h in 0 until heap.size) {
                when (val obj = heap[h]) {
                    is HeapObject.Ints -> obj.a.fill(777)
                    is HeapObject.ListObj -> repeat(5) { obj.add(-1) }
                    is HeapObject.IntMapObj -> for (k in 0 until 8) obj.map.put(k, 999)
                    else -> Unit
                }
            }
            // The vandalised copy may well trap; only what it does to the keyframes matters.
            runCatching { trace.vm.resume(paused.state, RunConfig(trace.fuelLimit, trackAtoms = false, record = RecordLevel.None, hash = false), observer = null) }
        }

        for (s in 0..lane.steps) {
            val snap = lane.seek(s)!!
            assertEquals(baseline[s.toInt()], listOf(view(snap), snap.inspect("a"), snap.inspect("xs"), snap.inspect("m")), "step $s after vandalised restores")
        }
    }

    @Test
    fun forksNeverChangeTheRecordingTheyStartFrom() = runTest {
        val case = CaseFixtures.longestRun()
        val recorded = CaseFixtures.engine.record(case, Probe(ints(7, 3, 3, 9, 4, 4, 8, 1, 6)))
        val lane = recorded.lane(0)!!
        val baseline = (0..lane.steps).map { s -> lane.seek(s)!!.let { view(it) to it.inspect("a") } }

        val results = mutableListOf<String>()
        for (step in listOf(2L, 3L, 6L, 9L, lane.steps - 1)) {
            val snap = lane.seek(step)!!
            val run = snap.local("run")
            if (run != null) {
                val r = CaseFixtures.engine.fork(recorded, ForkRequest(0, step, WatchRef.Local(run.slot, "run"), 50))
                results += r.run.valueText
            }
            val cell = assertNotNull(snap.resolve("a[0]"))
            assertTrue(cell is WatchRef.HeapCell)
            results += CaseFixtures.engine.fork(recorded, ForkRequest(0, step, cell, 999)).run.valueText
        }
        assertTrue(results.isNotEmpty())

        for (s in 0..lane.steps) assertEquals(baseline[s.toInt()], lane.seek(s)!!.let { view(it) to it.inspect("a") }, "step $s after forks")
        // The same fork again gives the same answer: nothing it wrote leaked into the keyframes.
        val again = lane.seek(3)!!.resolve("a[0]")!!
        assertEquals(
            CaseFixtures.engine.fork(recorded, ForkRequest(0, 3, again, 999)).run.valueText,
            CaseFixtures.engine.fork(recorded, ForkRequest(0, 3, again, 999)).run.valueText,
        )
    }

    @Test
    fun aTrapOnTheFirstStepIsAValueDivergenceAtStepOne() {
        val trapped = record(INDEX, ints(1), int(5))
        val fine = record(INDEX, ints(1), int(0))
        assertEquals(1L, trapped.steps)
        assertNotNull(trapped.run.trap)
        assertNull(trapped.seek(0)!!.trap, "step 0 is before the first statement")
        assertNotNull(trapped.seek(1)!!.trap)
        assertEquals(1L, trapped.seek(99)!!.step, "seeks clamp to the last step")
        assertEquals(0, trapped.localWriteSteps("x").size)
        assertContentEquals(longArrayOf(1), fine.localWriteSteps("x"))
        assertEquals(0, fine.localWriteSteps("nope").size)

        val d = assertNotNull(FirstDivergence.find(trapped, fine))
        assertEquals(1L, d.stepA)
        assertTrue(d.what.startsWith("x = trap") && d.what.endsWith("vs 1"), d.what)
        assertNull(FirstDivergence.find(fine, record(INDEX, ints(1), int(0))), "identical recordings never diverge")
    }

    @Test
    fun anUnscrubbableLaneHasNoWriteMarkersOrDivergence() {
        val big = record(BIG, int(20_000))
        val small = record(BIG, int(10))
        assertFalse(big.scrubbable)
        assertEquals(0, big.localWriteSteps("big").size)
        assertNull(FirstDivergence.find(big, small))
        assertNull(FirstDivergence.find(small, big))
    }

    /**
     * Audit 11: `recentWrites` of a local (the Detective's `inspect_value`) listed every write to that slot by any call of
     * the function, so a recursive frame showed its callees' values and a second sibling call `go(n) + go(n)` showed
     * the first one's. Only the inspected frame's own writes count; heap cells are unchanged.
     */
    @Test
    fun recentWritesOfALocalStayInTheInspectedFrame() {
        val lane = record(RECURSIVE, int(2))
        fun at(step: Long): Pair<String, Int> = lane.seek(step)!!.let { "${it.functionName}:${it.line}" to it.depth }
        // The outer go(2) frame: entered at step 2 (x = 20), its callees ran steps 5..12, it wrote x = 30 at step 13.
        assertEquals("go:5" to 2, at(13))
        assertEquals(listOf(2L to "20", 13L to "30"), lane.recentWrites("x", 13, limit = 10))
        // The go(1) frame inside it sees only its own writes, not its caller's nor its callee's.
        assertEquals("go:5" to 3, at(11))
        assertEquals(listOf(5L to "10", 11L to "10"), lane.recentWrites("x", 11, limit = 10))
        // The second go(2) of `go(n) + go(n)` starts at step 15 at the same depth as the first, which returned at 14.
        assertEquals("go:2" to 2, at(15))
        assertEquals(listOf(15L to "20"), lane.recentWrites("x", 15, limit = 10))
        assertEquals(listOf(15L to "20", 26L to "30"), lane.recentWrites("x", lane.steps, limit = 10))
        assertEquals(1, Kite.VM_VERSION)
    }

    companion object {
        val RECURSIVE = """
            fun go(n: Int): Int {
                var x = n * 10
                if (n > 0) {
                    val r = go(n - 1)
                    x = x + r
                }
                return x
            }
            fun solve(n: Int): Int {
                return go(n) + go(n)
            }
        """.trimIndent()

        val PLAIN_MAX = """
            fun peek(a: IntArray, i: Int): Int {
                val t = a.copyOf()
                return t[i]
            }

            fun solve(a: IntArray): Int {
                var best = 0
                for (i in 0 until a.size) {
                    if (a[i] > best) {
                        best = a[i]
                    }
                }
                return best
            }
        """

        /** [PLAIN_MAX] with ghosts: one before the loop, one that traps inside a helper call, one in a branch. */
        val GHOSTED_MAX = """
            fun peek(a: IntArray, i: Int): Int {
                val t = a.copyOf()
                return t[i]
            }

            fun solve(a: IntArray): Int {
                var best = 0
                //@target peek(a, 0) > 100
                for (i in 0 until a.size) {
                    //@target peek(a, i + 90) == 1
                    if (a[i] > best) {
                        best = a[i]
                        //@target peek(a, i) == best && best > 5
                    }
                }
                return best
            }
        """

        val COLLECTIONS = """
            fun solve(a: IntArray): Int {
                val xs = mutableListOf<Int>()
                val m = IntMap()
                var total = 0
                for (i in 0 until a.size) {
                    a[i] = a[i] * 2
                    xs.add(a[i])
                    m.put(i, a[i])
                    total += xs.size
                }
                return total + m.size
            }
        """

        val INDEX = """
            fun solve(a: IntArray, k: Int): Int {
                val x = a[k]
                return x
            }
        """

        val BIG = """
            fun solve(n: Int): Int {
                val big = IntArray(n)
                big[n - 1] = 7
                return big[n - 1] + big.size
            }
        """
    }
}
