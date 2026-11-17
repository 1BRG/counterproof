package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.KiteTestSupport.LONGEST_RUN
import dev.counterproof.app.engine.KiteTestSupport.chunk
import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.KiteTestSupport.run
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.util.LongMath
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FuelDeterminismTest {
    @Test
    fun straightLineFuelIsExactAndStepsAreFree() {
        // step(0) load const arith store | step(0) load ret  ->  6 fuel, 2 steps
        val r = run("fun solve(a: Int): Int {\n    val b = a + 1\n    return b\n}", int(1))
        assertEquals(6, r.fuel)
        assertEquals(2, r.steps)
        // each extra `val` statement costs const + store = 2 fuel and 1 step; the Step itself is free
        val body = (1..10).joinToString("") { "    val v$it = $it\n" }
        val longer = run("fun solve(a: Int): Int {\n$body    val b = a + 1\n    return b\n}", int(1))
        assertEquals(6 + 2 * 10, longer.fuel)
        assertEquals(2 + 10, longer.steps)
    }

    @Test
    fun builtinFuelIsChargedOnTopOfTheInstruction() {
        // new_int_map (1+2) store | load const const put (1+2) | load size (1+2) ret
        assertEquals(15, run("fun solve(): Int {\n    val m = IntMap()\n    m.put(1, 2)\n    return m.size\n}").fuel)
        // swap costs 3: load const const swap(1+3) | const ret
        assertEquals(9, run("fun solve(a: IntArray): Int {\n    swap(a, 0, 1)\n    return 0\n}", ints(1, 2)).fuel)
        // IntArray(n) costs max(1, n)
        val alloc = "fun solve(n: Int): Int {\n    val a = IntArray(n)\n    return 0\n}"
        assertEquals(99, run(alloc, int(100)).fuel - run(alloc, int(0)).fuel)
        assertEquals(0, run(alloc, int(1)).fuel - run(alloc, int(0)).fuel)
        // string concatenation costs the characters produced
        val concat = "fun solve(s: String): String {\n    return s + s\n}"
        assertEquals(10 - 1, run(concat, ProbeValue.StrV("abcde")).fuel - run(concat, ProbeValue.StrV("")).fuel)
    }

    @Test
    fun ceilLog2IsPureInteger() {
        assertEquals(listOf(0, 0, 1, 2, 2, 3, 3, 3, 3, 4), listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9).map { LongMath.ceilLog2(it) })
        assertEquals(31, LongMath.ceilLog2(Int.MAX_VALUE))
        assertEquals(1L, LongMath.sortCost(0))
        assertEquals(21L, LongMath.sortCost(7))
        assertEquals(32L, LongMath.sortCost(8))
    }

    @Test
    fun sortingChargesNTimesCeilLog2() {
        // load sort(1 + cost) | const ret  ->  4 + cost
        val src = "fun solve(a: IntArray): Int {\n    a.sort()\n    return 0\n}"
        for (n in listOf(0, 1, 2, 7, 8, 100, 1000)) {
            val r = run(src, ProbeValue.IntArrV((0 until n).map { n - it }))
            assertEquals(4 + LongMath.sortCost(n), r.fuel, "n = $n")
        }
        assertEquals(5, run(src, ints()).fuel)
        assertEquals(25, run(src, ProbeValue.IntArrV(List(7) { it })).fuel)
        assertEquals(36, run(src, ProbeValue.IntArrV(List(8) { it })).fuel)
        val intervals = "fun solve(xs: List<Interval>): Int {\n    val s = sortedByEnd(xs)\n    return 0\n}"
        val three = ProbeValue.IntervalsV(List(3) { dev.counterproof.app.engine.probe.IntervalV(it, it) })
        val zero = ProbeValue.IntervalsV(emptyList())
        assertEquals(LongMath.sortCost(3) - LongMath.sortCost(0), run(intervals, three).fuel - run(intervals, zero).fuel)
    }

    @Test
    fun targetGhostCostsNoFuel() {
        val plain = "fun solve(a: IntArray): Int {\n    var s = 0\n    for (x in a) s += x\n    return s\n}"
        val targeted = """
            fun slow(a: IntArray): Int {
                var t = 0
                for (x in a) for (y in a) t += x * y
                return t
            }
            fun solve(a: IntArray): Int {
                var s = 0
                //@target slow(a) > 1000000 && a.size == 3
                for (x in a) {
                    //@target x == 7
                    s += x
                }
                //@target s in 10..20
                return s
            }
        """.trimIndent()
        for (probe in listOf(ints(), ints(1, 2, 3), ints(7, 7, 7, 7))) {
            val p = run(plain, probe)
            val t = run(targeted, probe)
            assertEquals(p.fuel, t.fuel)
            assertEquals(p.steps, t.steps)
            assertEquals(p.valueText, t.valueText)
        }
    }

    @Test
    fun fuelLimitIsExact() {
        val probe = ints(1, 2, 2, 3, 0, 5, 6)
        val full = run(LONGEST_RUN, probe)
        assertNull(full.trap)
        val exact = Vm(chunk(LONGEST_RUN)).run(Probe(probe), RunConfig.Standard.copy(fuelLimit = full.fuel))
        assertNull(exact.trap)
        assertEquals(full.fuel, exact.fuel)
        val short = Vm(chunk(LONGEST_RUN)).run(Probe(probe), RunConfig.Standard.copy(fuelLimit = full.fuel - 1))
        assertEquals(TrapKind.OutOfFuel, short.trap?.kind)
    }

    @Test
    fun repeatedRunsAreIdentical() {
        val vm = Vm(chunk(LONGEST_RUN))
        val probe = Probe(ints(4, 5, 1, 2, 3, 9))
        val first = vm.run(probe, RunConfig.Forensic)
        repeat(3) {
            val again = vm.run(probe, RunConfig.Forensic)
            assertEquals(first.fuel, again.fuel)
            assertEquals(first.steps, again.steps)
            assertEquals(first.traceHash, again.traceHash)
            assertContentEquals(first.value, again.value)
            assertContentEquals(first.log!!.siteAt, again.log!!.siteAt)
            assertContentEquals(first.log!!.eventHashAt, again.log!!.eventHashAt)
            assertContentEquals(first.atomStats!!.minFalse, again.atomStats!!.minFalse)
        }
        assertEquals(first.steps.toInt(), first.log!!.size)
        assertFalse(first.log!!.truncated)
    }

    @Test
    fun reusedStateMatchesFreshState() {
        val mean = "fun solve(a: IntArray): Int {\n    var s = 0\n    for (x in a) s += x\n    return s / a.size\n}"
        val vm = Vm(chunk(mean))
        val shared = VmState()
        val probes = listOf(ints(1, 2, 3), ints(), ints(10, -4), ints(1, 2, 3), ints())
        for (p in probes) {
            val reused = vm.run(Probe(p), RunConfig.Standard, state = shared)
            val fresh = vm.run(Probe(p), RunConfig.Standard, state = VmState())
            assertEquals(fresh.fuel, reused.fuel)
            assertEquals(fresh.steps, reused.steps)
            assertEquals(fresh.traceHash, reused.traceHash)
            assertEquals(fresh.trap, reused.trap)
            assertContentEquals(fresh.value, reused.value)
            assertTrue(fresh.sameOutcome(reused))
        }
        // a run that trapped deep in recursion leaves nothing behind for the next one
        val down = "fun down(n: Int): Int {\n    if (n == 0) return 0\n    return 1 + down(n - 1)\n}\nfun solve(n: Int): Int {\n    return down(n)\n}"
        val dvm = Vm(chunk(down))
        assertEquals(TrapKind.StackOverflow, dvm.run(Probe(int(5000)), state = shared).trap?.kind)
        val after = dvm.run(Probe(int(10)), state = shared)
        assertEquals(after.traceHash, dvm.run(Probe(int(10))).traceHash)
        assertNotNull(after.value)
    }

    @Test
    fun differentProbesGiveDifferentHashes() {
        val vm = Vm(chunk(LONGEST_RUN))
        val a = vm.run(Probe(ints(1, 2, 3)))
        val b = vm.run(Probe(ints(1, 2, 4)))
        assertEquals(a.valueText, b.valueText)
        assertEquals(a.fuel, b.fuel)
        assertTrue(a.traceHash != b.traceHash, "the probe bytes are part of the trace")
        assertFalse(a.sameOutcome(vm.run(Probe(ints(3, 2, 1)))))
        assertTrue(a.sameOutcome(b))
    }
}
