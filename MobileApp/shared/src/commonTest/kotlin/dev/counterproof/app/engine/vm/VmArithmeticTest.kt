package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.KiteTestSupport.LONGEST_RUN
import dev.counterproof.app.engine.KiteTestSupport.chunk
import dev.counterproof.app.engine.KiteTestSupport.eval
import dev.counterproof.app.engine.KiteTestSupport.graph
import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.intervals
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.KiteTestSupport.long
import dev.counterproof.app.engine.KiteTestSupport.longs
import dev.counterproof.app.engine.KiteTestSupport.run
import dev.counterproof.app.engine.KiteTestSupport.str
import dev.counterproof.app.engine.kite.compile.CmpKind
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.proximity.BranchDistance
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VmArithmeticTest {
    private val addInt = "fun solve(a: Int, b: Int): Int {\n    return a + b\n}"
    private val divInt = "fun solve(a: Int, b: Int): Int {\n    return a / b\n}"
    private val remInt = "fun solve(a: Int, b: Int): Int {\n    return a % b\n}"

    @Test
    fun intArithmeticWrapsAt32Bits() {
        assertEquals("${Int.MIN_VALUE}", eval(addInt, int(Int.MAX_VALUE), int(1)))
        assertEquals("${Int.MAX_VALUE}", eval("fun solve(a: Int): Int {\n    return a - 1\n}", int(Int.MIN_VALUE)))
        assertEquals("${Int.MAX_VALUE * 3}", eval("fun solve(a: Int): Int {\n    return a * 3\n}", int(Int.MAX_VALUE)))
        assertEquals("${Int.MIN_VALUE}", eval("fun solve(a: Int): Int {\n    return -a\n}", int(Int.MIN_VALUE)))
        // the classic midpoint overflow
        assertEquals("${(2_000_000_000 + 2_000_000_000) / 2}", eval("fun solve(lo: Int, hi: Int): Int {\n    return (lo + hi) / 2\n}", int(2_000_000_000), int(2_000_000_000)))
    }

    @Test
    fun longArithmeticWrapsAt64Bits() {
        val add = "fun solve(a: Long, b: Long): Long {\n    return a + b\n}"
        assertEquals("${Long.MIN_VALUE}L", eval(add, long(Long.MAX_VALUE), long(1)))
        assertEquals("4000000000L", eval("fun solve(a: Int, b: Int): Long {\n    return a.toLong() + b.toLong()\n}", int(2_000_000_000), int(2_000_000_000)))
        assertEquals("1", eval("fun solve(a: Long): Int {\n    return a.toInt()\n}", long(4_294_967_297L)))
        assertEquals("${Long.MIN_VALUE}L", eval("fun solve(a: Long, b: Long): Long {\n    return a / b\n}", long(Long.MIN_VALUE), long(-1)))
        assertEquals("0L", eval("fun solve(a: Long, b: Long): Long {\n    return a % b\n}", long(Long.MIN_VALUE), long(-1)))
    }

    @Test
    fun divisionTruncatesTowardZero() {
        assertEquals("${Int.MIN_VALUE}", eval(divInt, int(Int.MIN_VALUE), int(-1)))
        assertEquals("0", eval(remInt, int(Int.MIN_VALUE), int(-1)))
        for ((a, b) in listOf(-7 to 2, 7 to -2, -7 to -2, 7 to 2, 0 to 5)) {
            assertEquals("${a / b}", eval(divInt, int(a), int(b)), "$a / $b")
            assertEquals("${a % b}", eval(remInt, int(a), int(b)), "$a % $b")
        }
    }

    @Test
    fun absWrapsAtMinValue() {
        val absInt = "fun solve(a: Int): Int {\n    return abs(a)\n}"
        assertEquals("${Int.MIN_VALUE}", eval(absInt, int(Int.MIN_VALUE)))
        assertEquals("5", eval(absInt, int(-5)))
        assertEquals("${Long.MIN_VALUE}L", eval("fun solve(a: Long): Long {\n    return abs(a)\n}", long(Long.MIN_VALUE)))
        assertEquals("7", eval("fun solve(a: Int, b: Int): Int {\n    return maxOf(a, b) - minOf(a, b)\n}", int(-3), int(4)))
        assertEquals("${Int.MAX_VALUE}", eval("fun solve(): Int {\n    return Int.MAX_VALUE\n}"))
        assertEquals("${Long.MIN_VALUE}L", eval("fun solve(): Long {\n    return Long.MIN_VALUE\n}"))
    }

    @Test
    fun bitwiseAndShiftsMatchKotlin() {
        val src = """
            fun solve(a: Int, b: Int, c: Long): LongArray {
                return longArrayOf((a and b).toLong(), (a or b).toLong(), (a xor b).toLong(), (a shl 4).toLong(),
                    (a shr 1).toLong(), (a ushr 28).toLong(), (a shl 33).toLong(), c shl 63, c ushr 1, c shr 65)
            }
        """.trimIndent()
        val a = -8
        val b = 5
        val c = -3L
        val expected = listOf((a and b).toLong(), (a or b).toLong(), (a xor b).toLong(), (a shl 4).toLong(), (a shr 1).toLong(), (a ushr 28).toLong(), (a shl 33).toLong(), c shl 63, c ushr 1, c shr 65)
        assertEquals(expected.joinToString(", ", "[", "]") { "${it}L" }, eval(src, int(a), int(b), long(c)))
        val bools = "fun solve(p: Boolean, q: Boolean): BooleanArray {\n    return booleanArrayOf(p and q, p or q, p xor q, !p)\n}"
        assertEquals("[false, true, true, false]", eval(bools, ProbeValue.BoolV(true), ProbeValue.BoolV(false)))
    }

    @Test
    fun stringOperations() {
        val src = """
            fun solve(s: String, t: String): String {
                val u = s + t
                var r = u.reversed()
                if (r == "cba") r += "!"
                return r.substring(1, r.length)
            }
        """.trimIndent()
        assertEquals("\"ba!\"", eval(src, str("ab"), str("c")))
        assertEquals("\"a\"", eval(src, str("a"), str("b")))
        val chars = """
            fun solve(s: String): Int {
                var n = 0
                for (c in s) if (c == 'a' || c in 'x'..'z') n++
                return n * 100 + s.lastIndex * 10 + s[0].code - 'a'.code
            }
        """.trimIndent()
        assertEquals("${4 * 100 + 4 * 10 + 1}", eval(chars, str("bazay")))
        val eq = "fun solve(s: String, t: String): Boolean {\n    return s == t\n}"
        assertEquals("true", eval(eq, str("kite"), str("ki" + "te")))
        assertEquals("false", eval(eq, str("kite"), str("kites")))
    }

    @Test
    fun arrayBulkOperationsAndSort() {
        val src = """
            fun solve(a: IntArray): IntArray {
                val b = a.copyOf()
                b.sort()
                b.reverse()
                val c = IntArray(3)
                c.fill(7)
                swap(b, 0, b.lastIndex)
                b[0] += c.sum()
                a[0] = -1
                return b
            }
        """.trimIndent()
        assertEquals("[22, 2, 3]", eval(src, ints(3, 1, 2)))
        val sum = "fun solve(a: IntArray): Int {\n    return a.sum()\n}"
        assertEquals("${Int.MIN_VALUE}", eval(sum, ints(Int.MAX_VALUE, 1)))
        val longSum = "fun solve(a: LongArray): Long {\n    a.sort()\n    return a.sum() + a[0]\n}"
        val sorted = longArrayOf(Long.MAX_VALUE, 1, -5).also { it.sort() }
        assertEquals("${sorted.sum() + sorted[0]}L", eval(longSum, longs(Long.MAX_VALUE, 1, -5)))
        assertEquals("${Long.MIN_VALUE}L", eval("fun solve(a: LongArray): Long {\n    return a.sum()\n}", longs(Long.MAX_VALUE, 1)))
        val bools = "fun solve(n: Int): BooleanArray {\n    val b = BooleanArray(n)\n    b[1] = true\n    return b\n}"
        assertEquals("[false, true, false]", eval(bools, int(3)))
        assertEquals("[]", eval("fun solve(): LongArray {\n    return LongArray(0)\n}"))
    }

    @Test
    fun listsAndMutableLists() {
        val src = """
            fun solve(a: IntArray): List<Int> {
                val out = mutableListOf<Int>()
                for (x in a) out.add(x * 2)
                val last = out.removeLast()
                out.add(last + 1)
                out[0] = out.size
                if (out.isEmpty()) out.clear()
                return out
            }
        """.trimIndent()
        assertEquals("[3, 4, 7]", eval(src, ints(1, 2, 3)))
        val strings = """
            fun solve(): List<String> {
                val l = mutableListOf<String>()
                l.add("x")
                l.add("y" + "z")
                val r = listOf(1, 2, 3)
                if (l.isNotEmpty() && r.last() + r.size == 6) l.add(l[0])
                return l
            }
        """.trimIndent()
        assertEquals("[\"x\", \"yz\", \"x\"]", eval(strings))
        val listParam = "fun solve(xs: List<Int>): Int {\n    var s = 0\n    for (i in xs.indices) s += xs[i] * i\n    return s\n}"
        assertEquals("${0 * 5 + 1 * 6 + 2 * 7}", eval(listParam, ints(5, 6, 7)))
    }

    @Test
    fun intervalsAndEdges() {
        val src = """
            fun solve(xs: List<Interval>): Int {
                val s = sortedByStart(xs)
                var best = 0
                for (iv in s) best = maxOf(best, iv.end - iv.start)
                val e = sortedByEnd(xs)
                return best * 100 + e[0].start
            }
        """.trimIndent()
        assertEquals("801", eval(src, intervals(5 to 9, 1 to 3, 2 to 10)))
        val stable = "fun solve(xs: List<Interval>): List<Interval> {\n    return sortedByStart(xs)\n}"
        assertEquals("[Interval(1, 5), Interval(1, 2), Interval(3, 4)]", eval(stable, intervals(3 to 4, 1 to 5, 1 to 2)))
        val records = """
            fun solve(): Int {
                val e = Edge(1, 2, 3)
                val same = Edge(1, 2, 3) == e && Interval(1, 2) != Interval(1, 3)
                return if (same) e.u * 100 + e.v * 10 + e.w else -1
            }
        """.trimIndent()
        assertEquals("123", eval(records))
        assertEquals("Edge(4, 5, 6)", eval("fun solve(): Edge {\n    return Edge(4, 5, 6)\n}"))
    }

    @Test
    fun graphAdjacencyFollowsInputOrder() {
        val src = """
            fun solve(g: Graph): IntArray {
                val out = IntArray(g.n + 2)
                for (u in 0 until g.n) {
                    var s = 0
                    for (k in 0 until g.degree(u)) s = s * 100 + g.neighbor(u, k) * 10 + g.weight(u, k)
                    out[u] = s
                }
                out[g.n] = g.m
                out[g.n + 1] = g.edge(1).w
                return out
            }
        """.trimIndent()
        val edges = arrayOf(Triple(0, 1, 5), Triple(1, 2, 7))
        assertEquals("[15, 527, 17, 2, 7]", eval(src, graph(3, false, *edges)))
        assertEquals("[15, 27, 0, 2, 7]", eval(src, graph(3, true, *edges)))
    }

    @Test
    fun intMapIsInsertionOrderIndependent() {
        val src = """
            fun solve(a: IntArray): IntMap {
                val m = IntMap()
                for (x in a) m.put(x, m.get(x, 0) + 1)
                return m
            }
        """.trimIndent()
        val one = run(src, ints(5, 1, 5, 3, 1, 5))
        val two = run(src, ints(1, 3, 5, 5, 1, 5))
        assertEquals("{1=2, 3=1, 5=3}", one.valueText)
        assertContentEquals(one.value, two.value)
        val forward = (0 until 200).map { it * 7919 % 1000 - 500 }
        val a = run(src, ProbeValue.IntArrV(forward))
        val b = run(src, ProbeValue.IntArrV(forward.reversed()))
        assertContentEquals(a.value, b.value)
        val queries = """
            fun solve(): Int {
                val m = IntMap()
                m.put(3, 30)
                m.put(-1, 10)
                m.put(3, 31)
                val has = if (m.containsKey(-1) && !m.containsKey(4)) 1 else 0
                return m.size * 1000 + m.get(3, 0) * 10 + has + m.get(9, 0)
            }
        """.trimIndent()
        assertEquals("2311", eval(queries))
    }

    @Test
    fun recursion() {
        val fib = """
            fun fib(n: Int): Int {
                if (n < 2) return n
                return fib(n - 1) + fib(n - 2)
            }
            fun solve(n: Int): Int {
                return fib(n)
            }
        """.trimIndent()
        assertEquals("610", eval(fib, int(15)))
        val deep = "fun down(n: Int): Int {\n    if (n == 0) return 0\n    return 1 + down(n - 1)\n}\nfun solve(n: Int): Int {\n    return down(n)\n}"
        assertEquals("1998", eval(deep, int(1998)))
    }

    @Test
    fun loopsIterateLikeKotlin() {
        val src = """
            fun solve(n: Int): List<Int> {
                val out = mutableListOf<Int>()
                for (i in 0..n step 3) out.add(i)
                for (i in n downTo 0 step 4) out.add(i)
                for (i in 0 until n) {
                    if (i == 1) continue
                    if (i == 4) break
                    out.add(i)
                }
                var w = 0
                while (w < 3) {
                    w++
                    if (w == 2) continue
                    out.add(-w)
                }
                return out
            }
        """.trimIndent()
        val expected = mutableListOf<Int>()
        for (n in listOf(10, 0, 1, 7)) {
            expected.clear()
            for (i in 0..n step 3) expected.add(i)
            for (i in n downTo 0 step 4) expected.add(i)
            for (i in 0 until n) {
                if (i == 1) continue
                if (i == 4) break
                expected.add(i)
            }
            expected.addAll(listOf(-1, -3))
            assertEquals(expected.toString(), eval(src, int(n)), "n = $n")
        }
        val edge = """
            fun solve(): Long {
                var count = 0L
                for (i in Int.MAX_VALUE - 2..Int.MAX_VALUE) count++
                for (i in Int.MIN_VALUE + 1 downTo Int.MIN_VALUE) count += 10L
                for (j in Long.MAX_VALUE - 4L..Long.MAX_VALUE step 2L) count += 100L
                for (i in 0 until Int.MIN_VALUE) count += 1000L
                return count
            }
        """.trimIndent()
        assertEquals("323L", eval(edge))
    }

    @Test
    fun shortCircuitAndRanges() {
        val guarded = "fun solve(a: IntArray, i: Int): Boolean {\n    return i < a.size && a[i] > 0 || i == 99\n}"
        assertEquals("false", eval(guarded, ints(1, 2), int(5)))
        assertEquals("true", eval(guarded, ints(1, 2), int(99)))
        assertEquals("true", eval(guarded, ints(1, 2), int(1)))
        val inRange = "fun solve(x: Int): IntArray {\n    return intArrayOf(if (x in 1..10) 1 else 0, if (x !in 1..10) 1 else 0)\n}"
        assertEquals("[1, 0]", eval(inRange, int(10)))
        assertEquals("[0, 1]", eval(inRange, int(11)))
        assertEquals("[0, 1]", eval(inRange, int(0)))
    }

    @Test
    fun whenStatementsPickTheFirstMatchingArm() {
        val src = """
            fun solve(x: Int, s: String): Int {
                var r = 0
                when (x) {
                    1, 2 -> r = 10
                    Int.MAX_VALUE -> r = 20
                    else -> r = -1
                }
                when (s) {
                    "a" -> r += 1
                    "b" -> r += 2
                }
                return r
            }
        """.trimIndent()
        assertEquals("11", eval(src, int(2), str("a")))
        assertEquals("22", eval(src, int(Int.MAX_VALUE), str("b")))
        assertEquals("-1", eval(src, int(5), str("c")))
    }

    @Test
    fun branchDistancesFollowSection41() {
        assertEquals(3, BranchDistance.distTrue(CmpKind.LT, 5, 3))
        assertEquals(0, BranchDistance.distFalse(CmpKind.LT, 5, 3))
        assertEquals(2, BranchDistance.distFalse(CmpKind.LT, 3, 5))
        assertEquals(2, BranchDistance.distTrue(CmpKind.LE, 5, 3))
        assertEquals(1, BranchDistance.distFalse(CmpKind.LE, 3, 3))
        assertEquals(1, BranchDistance.distTrue(CmpKind.GT, 3, 3))
        assertEquals(0, BranchDistance.distTrue(CmpKind.GE, 3, 3))
        assertEquals(4, BranchDistance.distTrue(CmpKind.EQ, -2, 2))
        assertEquals(1, BranchDistance.distFalse(CmpKind.EQ, 2, 2))
        assertEquals(1, BranchDistance.distTrue(CmpKind.NE, 2, 2))
        assertEquals(Long.MAX_VALUE, BranchDistance.distTrue(CmpKind.EQ, Long.MIN_VALUE, Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, BranchDistance.distTrue(CmpKind.LT, Long.MAX_VALUE, Long.MIN_VALUE))
        assertEquals(1, BranchDistance.stringDistance("abc", "abd"))
        assertEquals(2, BranchDistance.stringDistance("ab", "abcd"))
        assertEquals(3, BranchDistance.stringDistance("xb", "abcd"))
        assertEquals(1, BranchDistance.boolTrue(false))
    }

    @Test
    fun atomStatsRecordMinimumDistances() {
        val result = run(LONGEST_RUN, ints(1, 2, 2))
        val stats = result.atomStats!!
        assertEquals(2, stats.atomCount)
        // @0: `1 < a.size` with size 3 -> true; false distance = 3 - 1.
        assertEquals(0, stats.minTrue[0])
        assertEquals(2, stats.minFalse[0])
        // @1: `a[i] >= a[i - 1]` seen as (2, 1) and (2, 2): both true; false distances 2 and 1.
        assertEquals(0, stats.minTrue[1])
        assertEquals(1, stats.minFalse[1])
        assertEquals(2, stats.hits[1])
        val manual = AtomStats(1)
        manual.record(0, 5, 0)
        manual.record(0, 2, 7)
        assertEquals(2, manual.minTrue[0])
        assertEquals(0, manual.minFalse[0])
        manual.reset()
        assertEquals(Long.MAX_VALUE, manual.minTrue[0])
        assertFalse(manual.evaluated(0))
        val strings = run("fun solve(s: String): Boolean {\n    if (s == \"kite\") return true\n    return false\n}", str("kits"))
        assertEquals(1, strings.atomStats!!.minTrue[0])
        assertEquals(0, strings.atomStats!!.minFalse[0])
    }

    @Test
    fun targetGhostRecordsAtomsForFreeAndChangesNothing() {
        val plain = "fun solve(a: IntArray): Int {\n    var s = 0\n    for (x in a) s += x\n    return s\n}"
        val targeted = "fun solve(a: IntArray): Int {\n    var s = 0\n    for (x in a) {\n        //@target x > 40 && a.size >= 5\n        s += x\n    }\n    return s\n}"
        val probe = ints(3, 30, 7)
        val p = run(plain, probe)
        val t = run(targeted, probe)
        assertEquals(p.valueText, t.valueText)
        assertEquals(p.fuel, t.fuel)
        assertEquals(p.steps, t.steps)
        val stats = t.atomStats!!
        // atoms: @0 for-loop `a.size > 0`, @1 `x > 40`, @2 `a.size >= 5` (never reached: `x > 40` is always false)
        assertEquals(3, stats.atomCount)
        assertEquals(41 - 30, stats.minTrue[1])
        assertEquals(0, stats.minFalse[1])
        assertEquals(3, stats.hits[1])
        assertFalse(stats.evaluated(2))
        assertTrue(stats.evaluated(0))
        // a trapping ghost condition never traps the run
        val trapping = "fun solve(a: IntArray): Int {\n    //@target a[10] == 1\n    return a.size\n}"
        val r = run(trapping, ints(1))
        assertNull(r.trap)
        assertEquals("1", r.valueText)
    }

    @Test
    fun targetGhostWithAllocatingHelperLeavesNoTrace() {
        val helper = "fun minOfCopy(a: IntArray): Int {\n    val b = a.copyOf()\n    b.sort()\n    return b[0]\n}\n"
        val body = "    val s = a.sum()\n    var t = \"\"\n    for (x in a) t += \"x\"\n    return s * 100 + t.length\n}"
        val plain = "${helper}fun solve(a: IntArray): Int {\n$body"
        val targeted = "${helper}fun solve(a: IntArray): Int {\n    //@target minOfCopy(a) < 0 && IntArray(a.size + 1).size > 4\n$body"
        val probe = ints(5, -3, 9, 1)
        val p = run(plain, probe)
        val t = run(targeted, probe)
        assertEquals("1204", t.valueText)
        assertContentEquals(p.value, t.value)
        assertEquals(p.fuel, t.fuel)
        assertEquals(p.steps, t.steps)
        // Event hashes mix position-independent statement fingerprints with every stored value, String handles
        // included: a heap object leaked by the ghost would shift every later handle and change them.
        assertContentEquals(p.log!!.eventHashAt, t.log!!.eventHashAt)
        val stats = t.atomStats!!
        val ghostAtoms = chunk(targeted).atoms.filter { it.text.startsWith("minOfCopy") || it.text.startsWith("IntArray") }
        assertEquals(2, ghostAtoms.size)
        assertTrue(ghostAtoms.all { stats.wasTrue(it.atomId) })
    }
}
