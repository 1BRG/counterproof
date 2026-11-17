package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.KiteTestSupport.chunk
import dev.counterproof.app.engine.KiteTestSupport.graph
import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.KiteTestSupport.long
import dev.counterproof.app.engine.KiteTestSupport.run
import dev.counterproof.app.engine.KiteTestSupport.str
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VmTrapTest {
    private fun trapOf(source: String, vararg values: ProbeValue, config: RunConfig = RunConfig.Standard): TrapInfo {
        val result = run(source, *values, config = config)
        assertNull(result.value, "a trapping run has no value")
        return assertNotNull(result.trap, "expected a trap, got ${result.valueText}")
    }

    private fun assertTrap(kind: TrapKind, source: String, vararg values: ProbeValue, config: RunConfig = RunConfig.Standard): TrapInfo {
        val trap = trapOf(source, *values, config = config)
        assertEquals(kind, trap.kind, "trap message: ${trap.message}")
        return trap
    }

    @Test
    fun divideByZero() {
        val src = "fun solve(a: Int, b: Int): Int {\n    val x = a + 1\n    return x / b\n}"
        val trap = assertTrap(TrapKind.DivideByZero, src, int(1), int(0))
        assertEquals(3, chunk(src).sites[trap.siteId].line, "the trap names the faulting statement")
        assertTrap(TrapKind.DivideByZero, "fun solve(a: Int, b: Int): Int {\n    return a % b\n}", int(1), int(0))
        assertTrap(TrapKind.DivideByZero, "fun solve(a: Long, b: Long): Long {\n    return a / b\n}", long(1), long(0))
        // mean-empty: sum / size on an empty array
        val mean = "fun solve(a: IntArray): Int {\n    var s = 0\n    for (x in a) s += x\n    return s / a.size\n}"
        assertTrap(TrapKind.DivideByZero, mean, ints())
    }

    @Test
    fun indexOutOfBounds() {
        val kind = TrapKind.IndexOutOfBounds
        assertTrap(kind, "fun solve(a: IntArray): Int {\n    return a[a.size]\n}", ints(1, 2))
        assertTrap(kind, "fun solve(a: IntArray): Int {\n    a[-1] = 3\n    return 0\n}", ints(1, 2))
        assertTrap(kind, "fun solve(s: String): Int {\n    return s[3].code\n}", str("abc"))
        assertTrap(kind, "fun solve(s: String): String {\n    return s.substring(2, 1)\n}", str("abc"))
        assertTrap(kind, "fun solve(s: String): String {\n    return s.substring(0, 4)\n}", str("abc"))
        assertTrap(kind, "fun solve(): Int {\n    val l = mutableListOf<Int>()\n    return l[0]\n}")
        assertTrap(kind, "fun solve(): Int {\n    val l = mutableListOf<Int>()\n    return l.removeLast()\n}")
        assertTrap(kind, "fun solve(): Int {\n    val l = mutableListOf<Int>()\n    return l.last()\n}")
        val g = graph(2, false, Triple(0, 1, 1))
        assertTrap(kind, "fun solve(g: Graph): Int {\n    return g.degree(2)\n}", g)
        assertTrap(kind, "fun solve(g: Graph): Int {\n    return g.neighbor(0, 1)\n}", g)
        assertTrap(kind, "fun solve(g: Graph): Int {\n    return g.edge(1).u\n}", g)
        assertTrap(kind, "fun solve(a: IntArray): Int {\n    swap(a, 0, 5)\n    return 0\n}", ints(1))
        val negative = assertTrap(kind, "fun solve(n: Int): Int {\n    val a = IntArray(n)\n    return a.size\n}", int(-1))
        assertEquals("Negative array size: -1", negative.message)
    }

    @Test
    fun stackOverflowBeyondDepth2000() {
        val down = "fun down(n: Int): Int {\n    if (n == 0) return 0\n    return 1 + down(n - 1)\n}\nfun solve(n: Int): Int {\n    return down(n)\n}"
        assertEquals("1998", run(down, int(1998)).valueText, "2,000 frames fit")
        assertTrap(TrapKind.StackOverflow, down, int(1999))
        val forever = "fun f(n: Int): Int {\n    return f(n + 1)\n}\nfun solve(): Int {\n    return f(0)\n}"
        assertTrap(TrapKind.StackOverflow, forever)
    }

    @Test
    fun outOfFuel() {
        val spin = "fun solve(): Int {\n    var x = 0\n    while (true) {\n        x++\n    }\n}"
        val result = run(spin, config = RunConfig.Gauge)
        assertEquals(TrapKind.OutOfFuel, result.trap?.kind)
        assertTrue(result.fuel > RunConfig.Gauge.fuelLimit)
        // a single huge request runs out of fuel before it allocates
        assertTrap(TrapKind.OutOfFuel, "fun solve(n: Int): Int {\n    val a = IntArray(n)\n    return a.size\n}", int(Int.MAX_VALUE))
    }

    @Test
    fun heapLimitAboveFourMillionCells() {
        val grow = "fun solve(): Int {\n    var n = 0\n    while (true) {\n        val a = LongArray(100000)\n        n++\n    }\n}"
        val trap = assertTrap(TrapKind.HeapLimit, grow, config = RunConfig.Sweep)
        assertEquals(4, chunk(grow).sites[trap.siteId].line)
        val doubling = "fun solve(): Int {\n    var s = \"ab\"\n    while (true) s += s\n}"
        assertTrap(TrapKind.HeapLimit, doubling, config = RunConfig.Sweep)
    }

    @Test
    fun oversizedAllocationTrapsBeforeTouchingHostMemory() {
        // 40 million Longs fit the Sweep fuel budget (50M) but not the cell budget (4M): the VM must trap with
        // HeapLimit instead of first materialising a 320 MB array (which would kill a phone, or this test's JVM).
        val huge = "fun solve(n: Int): Int {\n    val a = LongArray(n)\n    return a.size\n}"
        val trap = assertTrap(TrapKind.HeapLimit, huge, int(40_000_000), config = RunConfig.Sweep)
        assertEquals(2, chunk(huge).sites[trap.siteId].line)
        // The same request with a fuel budget too small for it still runs out of fuel first.
        assertTrap(TrapKind.OutOfFuel, huge, int(40_000_000))
        // Just under the cell budget is allowed (the chunk's interned strings use a few cells), just over is not.
        val exact = "fun solve(n: Int): Int {\n    val a = IntArray(n)\n    return a.size\n}"
        val big = RunConfig(10_000_000, trackAtoms = false, record = RecordLevel.None, hash = false)
        assertEquals("3999000", run(exact, int(3_999_000), config = big).valueText)
        assertTrap(TrapKind.HeapLimit, exact, int(4_000_001), config = big)
        val copy = "fun solve(n: Int): Int {\n    val a = IntArray(n)\n    val b = a.copyOf()\n    return b.size\n}"
        assertTrap(TrapKind.HeapLimit, copy, int(2_500_000), config = big)
    }

    @Test
    fun checkFailed() {
        val withMessage = assertTrap(TrapKind.CheckFailed, "fun solve(x: Int): Int {\n    check(x > 0) { \"x must be positive\" }\n    return x\n}", int(0))
        assertEquals("x must be positive", withMessage.message)
        val bare = assertTrap(TrapKind.CheckFailed, "fun solve(x: Int): Int {\n    check(x > 0)\n    return x\n}", int(0))
        assertEquals("Check failed.", bare.message)
    }

    @Test
    fun explicitError() {
        val src = "fun solve(x: Int): Int {\n    if (x < 0) error(\"negative: no answer\")\n    return if (x == 0) error(\"zero\" + \"!\") else x\n}"
        assertEquals("negative: no answer", assertTrap(TrapKind.ExplicitError, src, int(-1)).message)
        assertEquals("zero!", assertTrap(TrapKind.ExplicitError, src, int(0)).message)
        assertEquals("4", run(src, int(4)).valueText)
    }

    @Test
    fun contractViolation() {
        val contract = """
            fun contract(a: IntArray) {
                require(a.size in 1..64) { "length must be 1 to 64" }
                for (x in a) require(x in -1000..1000) { "values must be within -1000..1000" }
            }
        """.trimIndent()
        val c = chunk(contract)
        val vm = Vm(c)
        val ok = vm.run(Probe(ints(1, 2, 3)), RunConfig.Contract, "contract")
        assertNull(ok.trap)
        assertEquals("Unit", ok.valueText)
        val empty = vm.run(Probe(ints()), RunConfig.Contract, "contract")
        assertEquals(TrapInfo(TrapKind.ContractViolation, 0, "length must be 1 to 64"), empty.trap)
        val big = vm.run(Probe(ints(5, 2000)), RunConfig.Contract, "contract")
        assertEquals(TrapKind.ContractViolation, big.trap?.kind)
        assertEquals("values must be within -1000..1000", big.trap?.message)
        assertEquals(2, big.trap?.siteId)
        val bare = assertTrap(TrapKind.ContractViolation, "fun solve(x: Int): Int {\n    require(x > 0)\n    return x\n}", int(0))
        assertEquals("Failed requirement.", bare.message)
        val step = assertTrap(TrapKind.ContractViolation, "fun solve(k: Int): Int {\n    var s = 0\n    for (i in 0..10 step k) s += i\n    return s\n}", int(0))
        assertEquals("Step must be positive, was: 0.", step.message)
    }

    @Test
    fun everyTrapKindIsCovered() {
        // Guards the list above: a new TrapKind must come with a test.
        assertEquals(8, TrapKind.entries.size)
    }
}
