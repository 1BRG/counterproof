package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.KiteTestSupport.chunk
import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.run.RecordedLane
import dev.counterproof.app.engine.vm.trace.KeyframeRing
import dev.counterproof.app.engine.vm.trace.ScrubLimits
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
 * Keyframes and seeking (blueprint Section 3.2). Ground truth comes from the program's semantics, worked out
 * independently of the VM: [PREFIX] turns `a` into its prefix sums, and statement step `s` is fully determined by `s`.
 */
class KeyframeSeekTest {
    private fun record(source: String, vararg values: ProbeValue): RecordedLane {
        val src = source.trimIndent()
        return RecordedLane.of(0, TraceRecorder.record(Vm(chunk(src)), Probe(values.toList())), src.lines().size)
    }

    /**
     * Steps of [PREFIX] on `n` elements: 1 `var sum` (line 2), 2 the `for` (line 3); then for iteration `j`:
     * `3 + 3j` `sum += a[i]` (line 4), `4 + 3j` `a[i] = sum` (line 5), and, unless it is the last, `5 + 3j` the `for`
     * again (line 3, `i = j + 1`); finally `3n + 2` the `return` (line 7). The run has `3n + 2` steps.
     */
    private fun assertPrefixState(input: IntArray, snap: StepSnapshot) {
        val n = input.size
        val s = snap.step
        val prefix = IntArray(n).also {
            var acc = 0
            for (k in 0 until n) {
                acc += input[k]
                it[k] = acc
            }
        }
        val line: Int
        val sum: Int?
        val i: Int?
        val done: Int
        val written: Set<String>
        when {
            s == 0L -> {
                line = 0
                sum = null
                i = null
                done = 0
                written = emptySet()
            }

            s == 1L -> {
                line = 2
                sum = 0
                i = null
                done = 0
                written = setOf("sum")
            }

            s == 2L -> {
                line = 3
                sum = 0
                i = 0
                done = 0
                written = setOf("i")
            }

            s == 3L * n + 2 -> {
                line = 7
                sum = prefix[n - 1]
                i = null
                done = n
                written = emptySet()
            }

            else -> {
                val j = ((s - 3) / 3).toInt()
                when ((s - 3) % 3) {
                    0L -> {
                        line = 4
                        sum = prefix[j]
                        i = j
                        done = j
                        written = setOf("sum")
                    }

                    1L -> {
                        line = 5
                        sum = prefix[j]
                        i = j
                        done = j + 1
                        written = emptySet()
                    }

                    else -> {
                        line = 3
                        sum = prefix[j]
                        i = j + 1
                        done = j + 1
                        written = setOf("i")
                    }
                }
            }
        }
        val where = "step $s"
        assertEquals(line, snap.line, "$where: line")
        assertEquals(1, snap.depth, "$where: depth")
        assertEquals("solve", snap.functionName, "$where: function")
        assertEquals(sum?.toLong(), snap.local("sum")?.rawValue, "$where: sum")
        assertEquals(i?.toLong(), snap.local("i")?.rawValue, "$where: i")
        assertEquals(written, snap.locals.filter { it.written }.map { it.name }.toSet(), "$where: written locals")
        // The cells around the cursor, and both ends.
        val probes = listOf(0, n - 1, done - 1, done, done + 1).filter { it in 0 until n }.distinct()
        for (k in probes) {
            val want = if (k < done) prefix[k] else input[k]
            assertEquals(want.toString(), snap.inspect("a[$k]"), "$where: a[$k]")
        }
        if (s >= 3 && (s - 3) % 3 == 1L) assertEquals(listOf("a[$i]"), snap.writes.map { it.label }, "$where: heap write")
        if (s == 3L * n + 2) assertEquals(prefix[n - 1].toString(), snap.returnValue)
    }

    @Test
    fun seekForwardAndBackwardReproducesEveryStep() {
        val input = intArrayOf(3, 1, 4, 1, 5, 9, 2, 6)
        val lane = record(PREFIX, ints(*input))
        assertTrue(lane.scrubbable)
        assertEquals(3L * input.size + 2, lane.steps)
        for (s in 0..lane.steps) assertPrefixState(input, assertNotNull(lane.seek(s)))
        // Backward stepping is seek(step - 1).
        var s = lane.steps
        while (s > 0) {
            s--
            assertPrefixState(input, assertNotNull(lane.seek(s)))
        }
        // Out-of-range requests clamp.
        assertEquals(lane.steps, lane.seek(lane.steps + 100)!!.step)
        assertEquals(0L, lane.seek(-5)!!.step)
    }

    @Test
    fun seekingAfterTheRingDecimatesStaysExact() {
        val n = 15_000
        val input = IntArray(n) { it % 7 - 3 }
        val lane = record(PREFIX, ints(*input))
        assertTrue(lane.scrubbable)
        assertEquals(3L * n + 2, lane.steps) // 45,002 steps: the interval doubles twice (64 -> 128 -> 256)
        val ring = assertNotNull(lane.ring)
        assertEquals(256L, ring.interval)
        assertTrue(ring.size in 1..KeyframeRing.MAX_KEYFRAMES)
        assertEquals(0L, ring[0].step)
        ring.keyframes.forEachIndexed { k, kf -> assertEquals(k * 256L, kf.step, "keyframe $k") }
        assertEquals(ring.keyframes.last(), ring.floor(lane.steps))
        assertEquals(ring[1], ring.floor(511))
        // Random access, and backward steps across keyframe boundaries.
        val rng = Rng(7)
        repeat(300) { assertPrefixState(input, lane.seek(rng.nextLong(0, lane.steps))!!) }
        for (s in listOf(16_385L, 16_384L, 16_383L, 512L, 511L, 256L, 255L, 1L, 0L, lane.steps, lane.steps - 1)) {
            assertPrefixState(input, lane.seek(s)!!)
        }
        // Forward execution from a keyframe never mutates it: seeking the same step twice gives the same state.
        assertEquals(lane.seek(30_001)!!.inspect("a"), lane.seek(30_001)!!.inspect("a"))
    }

    @Test
    fun seekShowsTheFrameOfAHelperStep() {
        val lane = record(HELPER, int(4), int(5), int(3))
        // 1 p, 2 q, 3 r = scale(p, z), 4 unused (in scale), 5 return v * k (in scale), 6 return r.
        assertEquals(6L, lane.steps)
        val inside = lane.seek(4)!!
        assertEquals("scale", inside.functionName)
        assertEquals(2, inside.depth)
        assertEquals(listOf("solve", "scale"), inside.callStack)
        assertEquals(listOf("v" to "5", "k" to "3", "unused" to "2"), inside.locals.map { it.name to it.formatted })
        val ret = lane.seek(5)!!
        assertEquals("15", ret.returnValue)
        assertEquals(listOf("return" to "15"), ret.writes.map { it.label to it.formatted })
        // The caller's statement owns the store of the helper's result, which runs after the helper's steps.
        val call = lane.seek(3)!!
        assertEquals("solve", call.functionName)
        assertEquals(listOf("r" to "15"), call.writes.map { it.label to it.formatted })
        assertEquals("15", lane.seek(6)!!.inspect("r"))
        assertEquals("15", lane.run.valueText)
    }

    @Test
    fun inspectAndResolveReadTheSnapshot() {
        val lane = record(
            """
            fun solve(a: IntArray, s: String): Int {
                val xs = mutableListOf<Int>()
                xs.add(a[0])
                xs.add(a[1])
                return xs.size + s.length
            }
            """,
            ints(4, 7),
            ProbeValue.StrV("abc"),
        )
        val snap = lane.seek(3)!!
        assertEquals("[4, 7]", snap.inspect("xs"))
        assertEquals("7", snap.inspect("xs[1]"))
        assertEquals("2", snap.inspect("xs.size"))
        assertEquals("'b'", snap.inspect("s[1]"))
        assertEquals("3", snap.inspect("s.length"))
        assertEquals("\"abc\"", snap.inspect("s"))
        assertNull(snap.inspect("xs[2]"))
        assertNull(snap.inspect("nope"))
        assertNull(snap.inspect("a[["))
        assertEquals(listOf("xs[1]" to "7"), snap.writes.map { it.label to it.formatted })
        assertTrue(snap.resolve("a[1]") is dev.counterproof.app.engine.slice.WatchRef.HeapCell)
        assertTrue(snap.resolve("xs") is dev.counterproof.app.engine.slice.WatchRef.Local)
        assertNull(snap.resolve("a[9]"))
    }

    @Test
    fun runsOverTheStepLimitKeepLineHeatOnly() {
        val src = """
            fun solve(n: Int): Int {
                var s = 0
                for (i in 0 until n) {
                    s += i
                }
                return s
            }
        """.trimIndent()
        val n = 120_000
        val lane = record(src, int(n))
        val plain = Vm(chunk(src)).run(Probe(int(n)), RunConfig.Forensic)
        assertEquals(2L * n + 2, lane.steps)
        assertTrue(lane.steps > ScrubLimits.MAX_SCRUB_STEPS)
        assertFalse(lane.scrubbable)
        assertNull(lane.ring)
        assertNull(lane.graph)
        assertNull(lane.defaultSlice)
        assertNull(lane.seek(10))
        assertEquals(mapOf(2 to 1, 3 to n, 4 to n, 6 to 1), lane.lineCounts)
        assertEquals(1f, lane.lineHeat[3])
        assertEquals(1f, lane.lineHeat[2])
        assertEquals(0f, lane.lineHeat[0])
        assertEquals(1f / n, lane.lineHeat[1])
        assertSameRun(plain, lane)
        assertTrue(lane.log.truncated) // the VM's own log, cut at 200,000 steps
    }

    @Test
    fun runsOverTheHeapLimitKeepLineHeatOnly() {
        val src = """
            fun solve(n: Int): Int {
                val big = IntArray(n)
                big[n - 1] = 7
                return big[n - 1] + big.size
            }
        """.trimIndent()
        val lane = record(src, int(20_000))
        assertFalse(lane.scrubbable)
        assertNull(lane.seek(1))
        assertEquals("20007", lane.run.valueText)
        assertEquals(mapOf(2 to 1, 3 to 1, 4 to 1), lane.lineCounts)
        assertSameRun(Vm(chunk(src)).run(Probe(int(20_000)), RunConfig.Forensic), lane)
        // Just under the limit the same program is scrubbable.
        assertTrue(record(src, int(16_000)).scrubbable)
    }

    @Test
    fun recordingNeverChangesARun() = runTest {
        for (id in CaseFixtures.corpusIds()) {
            val spec = CaseFixtures.loadSpec(id)
            val case = CaseFixtures.compile(spec)
            for (probe in listOfNotNull(spec.manifest.rawWitness, spec.manifest.referenceWitness, case.schema.let { CaseFixtures.engine.initialProbe(case) })) {
                val recorded = CaseFixtures.engine.record(case, probe)
                if (!recorded.valid) continue
                val standard = CaseFixtures.engine.run(case, probe, RunConfig.Standard)
                for (lane in recorded.lanes) {
                    val plain = standard.lane(lane.lane)!!
                    val where = "$id lane ${lane.lane} on ${probe.values}"
                    assertEquals(plain.result, lane.run.result, where)
                    assertEquals(plain.trap, lane.run.trap, where)
                    assertEquals(plain.fuel, lane.run.fuel, where)
                    assertEquals(plain.steps, lane.run.steps, where)
                    assertEquals(plain.traceHash, lane.run.traceHash, where)
                    // A run longer than MAX_SCRUB_STEPS (kth-smallest's quickselect looping to OutOfFuel) is recorded
                    // but not scrubbable.
                    if (plain.steps >= ScrubLimits.MAX_SCRUB_STEPS) {
                        assertFalse(lane.scrubbable, where)
                        continue
                    }
                    assertTrue(lane.scrubbable, where)
                    assertContentEquals(plain.log!!.siteAt, lane.log.siteAt, where)
                }
            }
        }
    }

    private fun assertSameRun(plain: RunResult, lane: RecordedLane) {
        assertContentEquals(plain.value, lane.run.result?.bytes)
        assertEquals(plain.trap, lane.run.trap)
        assertEquals(plain.fuel, lane.run.fuel)
        assertEquals(plain.steps, lane.run.steps)
        assertEquals(plain.traceHash, lane.run.traceHash)
    }

    companion object {
        val PREFIX = """
            fun solve(a: IntArray): Int {
                var sum = 0
                for (i in 0 until a.size) {
                    sum += a[i]
                    a[i] = sum
                }
                return sum
            }
        """

        val HELPER = """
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
        """
    }
}
