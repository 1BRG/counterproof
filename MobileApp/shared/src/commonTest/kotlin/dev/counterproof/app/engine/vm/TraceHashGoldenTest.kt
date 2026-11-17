package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.KiteTestSupport
import dev.counterproof.app.engine.KiteTestSupport.graph
import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.intervals
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.KiteTestSupport.str
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.vm.trace.TraceHash
import dev.counterproof.app.engine.vm.trace.TraceHasher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Pins the trace hashes of ten case-and-probe pairs. Runs in both `jvmTest` and `testAndroidHostTest`; a mismatch on
 * one platform means the VM is not deterministic there. Any intended change to VM semantics or fuel must bump
 * [Kite.VM_VERSION] and re-pin these values.
 */
class TraceHashGoldenTest {
    data class Case(val name: String, val source: String, val probe: Probe)

    data class Golden(val hi: Long, val lo: Long, val steps: Long, val fuel: Long, val value: String)

    @Test
    fun vmVersionIsPinned() {
        assertEquals(1, Kite.VM_VERSION, "bump the goldens together with VM_VERSION")
    }

    @Test
    fun tenGoldenTraceHashes() {
        assertEquals(10, CASES.size)
        assertEquals(CASES.size, GOLDEN.size)
        for ((case, golden) in CASES.zip(GOLDEN)) {
            val result = Vm(KiteTestSupport.chunk(case.source)).run(case.probe, RunConfig.Standard)
            assertEquals(golden.value, result.valueText, case.name)
            assertEquals(TraceHash(golden.hi, golden.lo, golden.steps, golden.fuel), result.traceHash, case.name)
        }
    }

    @Test
    fun hashDoesNotDependOnInstrumentation() {
        for (case in CASES) {
            val vm = Vm(KiteTestSupport.chunk(case.source))
            val standard = vm.run(case.probe, RunConfig.Standard).traceHash
            val forensic = vm.run(case.probe, RunConfig.Forensic).traceHash
            val bare = vm.run(case.probe, RunConfig.Standard.copy(trackAtoms = false, record = RecordLevel.None)).traceHash
            assertEquals(standard, forensic, case.name)
            assertEquals(standard, bare, case.name)
        }
    }

    @Test
    fun goldenHashesAreDistinct() {
        assertEquals(GOLDEN.size, GOLDEN.map { it.hi to it.lo }.toSet().size)
    }

    @Test
    fun hasherSeedsAndWordOrderArePinned() {
        val empty = TraceHasher().finish(0, 0)
        assertEquals(0xcbf29ce484222325uL.toLong(), empty.hi)
        assertEquals(0x9E3779B97F4A7C15uL.toLong(), empty.lo)
        val ab = TraceHasher().apply {
            word(1)
            word(2)
        }.finish(0, 0)
        val ba = TraceHasher().apply {
            word(2)
            word(1)
        }.finish(0, 0)
        assertNotEquals(ab, ba, "word order must matter")
        assertEquals("cbf29ce4842223259e3779b97f4a7c15", empty.hex)
    }

    companion object {
        private val LONGEST_RUN = KiteTestSupport.LONGEST_RUN

        private const val MAX_ZERO_SEED = """
fun solve(a: IntArray): Int {
    var best = 0
    for (x in a) best = maxOf(best, x)
    return best
}"""

        private const val MIDPOINT_OVERFLOW = """
fun solve(lo: Int, hi: Int): Int {
    return (lo + hi) / 2
}"""

        private const val DISTANCE_ABS = """
fun solve(a: Int, b: Int): Int {
    return abs(a - b)
}"""

        private const val PALINDROME = """
fun solve(s: String): Boolean {
    var i = 0
    var j = s.lastIndex
    while (i < j) {
        if (s[i] != s[j]) return false
        i++
        j--
    }
    return s == s.reversed()
}"""

        private const val MERGE_COUNT = """
fun solve(xs: List<Interval>): Int {
    val s = sortedByStart(xs)
    var count = 0
    var end = Int.MIN_VALUE
    for (iv in s) {
        if (iv.start > end) count++
        end = maxOf(end, iv.end)
    }
    return count
}"""

        private const val BFS = """
fun solve(g: Graph): IntArray {
    val dist = IntArray(g.n)
    dist.fill(-1)
    val queue = IntArray(g.n)
    var head = 0
    var tail = 0
    dist[0] = 0
    queue[tail] = 0
    tail++
    while (head < tail) {
        val u = queue[head]
        head++
        for (k in 0 until g.degree(u)) {
            val v = g.neighbor(u, k)
            if (dist[v] == -1) {
                dist[v] = dist[u] + 1
                queue[tail] = v
                tail++
            }
        }
    }
    return dist
}"""

        private const val TWO_SUM = """
fun solve(a: IntArray, target: Int): Int {
    val seen = IntMap()
    var count = 0
    for (x in a) {
        count += seen.get(target - x, 0)
        seen.put(x, seen.get(x, 0) + 1)
    }
    return count
}"""

        private const val FIB = """
fun fib(n: Int): Int {
    if (n < 2) return n
    return fib(n - 1) + fib(n - 2)
}
fun solve(n: Int): Int {
    return fib(n)
}"""

        private const val MEAN_EMPTY = """
fun solve(a: IntArray): Int {
    var s = 0
    for (x in a) s += x
    return s / a.size
}"""

        val CASES: List<Case> = listOf(
            Case("longest-run", LONGEST_RUN, Probe(ints(1, 2, 2, 3))),
            Case("max-zero-seed", MAX_ZERO_SEED, Probe(ints(-3, -1, -2))),
            Case("midpoint-overflow", MIDPOINT_OVERFLOW, Probe(int(2_000_000_000), int(2_000_000_000))),
            Case("distance-abs", DISTANCE_ABS, Probe(int(-2_000_000_000), int(2_000_000_000))),
            Case("palindrome", PALINDROME, Probe(str("racecar"))),
            Case("merge-count", MERGE_COUNT, Probe(intervals(7 to 9, 1 to 3, 2 to 5))),
            Case("bfs", BFS, Probe(graph(5, false, Triple(0, 1, 1), Triple(1, 2, 1), Triple(0, 3, 1), Triple(3, 4, 1)))),
            Case("two-sum", TWO_SUM, Probe(ints(1, 5, 3, 3, 7), int(6))),
            Case("fib", FIB, Probe(int(12))),
            Case("mean-empty", MEAN_EMPTY, Probe(ints())),
        )

        val GOLDEN: List<Golden> = listOf(
            Golden(hi = -8123763938484097549L, lo = 4544265994317272556L, steps = 15, fuel = 111, value = "4"), // longest-run
            Golden(hi = -3681737669450204187L, lo = -3710986778561895284L, steps = 8, fuel = 72, value = "0"), // max-zero-seed
            Golden(hi = 862198789538053634L, lo = 1874625229951480122L, steps = 1, fuel = 6, value = "-147483648"), // midpoint-overflow
            Golden(hi = -2993812164306341118L, lo = -3929816126851286082L, steps = 1, fuel = 6, value = "294967296"), // distance-abs
            Golden(hi = -3832576933260513273L, lo = -7913625569341452916L, steps = 16, fuel = 98, value = "true"), // palindrome
            Golden(hi = -5510772724416774102L, lo = 2345101688321696115L, steps = 15, fuel = 115, value = "2"), // merge-count
            Golden(hi = 4962991125129573933L, lo = -6825182985059012104L, steps = 61, fuel = 439, value = "[0, 1, 2, 1, 2]"), // bfs
            Golden(hi = -858635450596601460L, lo = 7821810785309410005L, steps = 18, fuel = 209, value = "2"), // two-sum
            Golden(hi = 1060173239112967713L, lo = -8472197674471217321L, steps = 931, fuel = 4649, value = "144"), // fib
            Golden(hi = -5712635796360453495L, lo = 6139866037664673416L, steps = 3, fuel = 17, value = "trap DivideByZero"), // mean-empty
        )
    }
}
