package dev.counterproof.app.engine.distill

import dev.counterproof.app.engine.KiteTestSupport.graph
import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.intervals
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.KiteTestSupport.long
import dev.counterproof.app.engine.KiteTestSupport.longs
import dev.counterproof.app.engine.KiteTestSupport.str
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.fuzz.Disagreement
import dev.counterproof.app.engine.fuzz.DisagreementClusterer
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeCodec.Tag
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.ResultValue
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.util.ByteSink
import dev.counterproof.app.engine.util.Varint
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.fixtures.CaseFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KotlinTestEmitterTest {
    private val intervalList = KiteType.ListOf(KiteType.Interval)

    private fun bytes(write: (ByteSink) -> Unit): ByteArray = ByteSink().also(write).toByteArray()

    private fun intervalsResult(vararg v: Pair<Int, Int>) = ExpectedOutcome.returns(
        bytes { out ->
            out.write(Tag.LIST)
            out.write(Tag.INTERVAL)
            Varint.writeSize(out, v.size)
            for ((a, b) in v) ProbeCodec.writeInterval(out, a, b)
        },
    )

    /** The blueprint's example (Section 4.5), with an unnamed test and a trap added. */
    @Test
    fun emitsACompleteFile() {
        val spec = TestSuiteSpec(
            caseId = "merge-intervals",
            title = "Merge intervals",
            paramTypes = listOf(intervalList),
            tests = listOf(
                EmittedTest("touching intervals merge", Probe(intervals(1 to 2, 2 to 3)), intervalsResult(1 to 3)),
                EmittedTest(null, Probe(intervals()), intervalsResult()),
                EmittedTest(null, Probe(intervals(5 to 5)), ExpectedOutcome.throws(TrapKind.IndexOutOfBounds)),
            ),
            openClauses = listOf(OpenClauseNote(Probe(intervals(1 to 1)), listOf(intervalsResult(1 to 1), intervalsResult()))),
            discriminatingProbes = 4_112,
            seed = 42,
        )
        val expected = """
            // Distilled by Counterproof from 4,112 discriminating probes. Case: merge-intervals. Seed: 42.
            import kotlin.test.Test
            import kotlin.test.assertEquals
            import kotlin.test.assertFailsWith

            class MergeIntervalsDistilledTest {
                @Test
                fun touchingIntervalsMerge() {
                    assertEquals(listOf(Interval(1, 3)), solve(listOf(Interval(1, 2), Interval(2, 3))))
                }

                @Test
                fun witness01() {
                    assertEquals(emptyList<Interval>(), solve(emptyList<Interval>()))
                }

                @Test
                fun witness02() {
                    assertFailsWith<IndexOutOfBoundsException> { solve(listOf(Interval(5, 5))) }
                }

                // OPEN CLAUSE: lanes disagree here and you ruled both acceptable.
                // solve(listOf(Interval(1, 1))) -> listOf(Interval(1, 1))  or  emptyList<Interval>()
            }

        """.trimIndent()
        assertEquals(expected, KotlinTestEmitter.emit(spec))
    }

    @Test
    fun arraysLongsEdgesAndStrings() {
        val intsResult = ExpectedOutcome.returns(ProbeCodec.encode(ints(1, 2)))
        val longsResult = ExpectedOutcome.returns(ProbeCodec.encode(longs(Long.MIN_VALUE, 7)))
        val edge = ExpectedOutcome.returns(
            bytes {
                it.write(Tag.EDGE)
                ProbeCodec.writeEdge(it, 0, 1, 5)
            },
        )
        val text = ExpectedOutcome.returns(ProbeCodec.encode(str("q\"\$\\\n")))
        val char = ExpectedOutcome.returns(
            bytes {
                it.write(Tag.CHAR)
                Varint.writeInt(it, '\''.code)
            },
        )
        val spec = TestSuiteSpec(
            caseId = "mixed",
            title = "mixed: 3 shapes!",
            paramTypes = listOf(KiteType.IntArray, KiteType.Long, KiteType.ListOf(KiteType.Int), KiteType.Graph, KiteType.String),
            tests = listOf(
                EmittedTest("Sorts", probe(ints(2, 1), int(5), ints(), graph(2, true, Triple(0, 1, 5)), str("a\$b")), intsResult),
                EmittedTest("sorts", probe(ints(Int.MIN_VALUE), long(-3), ints(4), graph(1, false), str("\t")), longsResult),
                EmittedTest("in", probe(ints(), int(0), ints(), graph(0, false), str("")), edge),
                EmittedTest("2 keys", probe(ints(), int(0), ints(), graph(0, false), str("")), text),
                EmittedTest("", probe(ints(), int(0), ints(), graph(0, false), str("")), char),
            ),
            discriminatingProbes = 1,
        )
        val out = KotlinTestEmitter.emit(spec)
        assertTrue(out.startsWith("// Distilled by Counterproof from 1 discriminating probe. Case: mixed.\n"), out)
        assertTrue("class Mixed3ShapesDistilledTest {" in out, out)
        assertTrue("import kotlin.test.assertContentEquals\nimport kotlin.test.assertEquals\n" in out, out)
        assertFalse("assertFailsWith" in out)
        assertTrue(
            "fun sorts() {\n        assertContentEquals(intArrayOf(1, 2), solve(intArrayOf(2, 1), 5L, emptyList<Int>(), Graph(2, directed = true, listOf(Edge(0, 1, 5))), \"a\\\$b\"))" in out,
            out,
        )
        assertTrue(
            "fun sorts2() {\n        assertContentEquals(longArrayOf(Long.MIN_VALUE, 7L), solve(intArrayOf(Int.MIN_VALUE), -3L, listOf(4), Graph(1, directed = false, emptyList<Edge>()), \"\\t\"))" in out,
            out,
        )
        assertTrue("fun inCase() {\n        assertEquals(Edge(0, 1, 5), solve(" in out, out)
        assertTrue("fun test2Keys() {\n        assertEquals(\"q\\\"\\\$\\\\\\n\", solve(" in out, out)
        assertTrue("fun witness01() {\n        assertEquals('\\'', solve(" in out, out)
    }

    @Test
    fun trapsBecomeAssertionsAndCostTrapsComments() {
        fun test(kind: TrapKind) = EmittedTest(null, Probe(ints(0)), ExpectedOutcome.throws(kind))
        val spec = TestSuiteSpec(
            "traps",
            "Traps",
            listOf(KiteType.IntArray),
            listOf(test(TrapKind.DivideByZero), test(TrapKind.IndexOutOfBounds), test(TrapKind.CheckFailed), test(TrapKind.ExplicitError), test(TrapKind.OutOfFuel), test(TrapKind.ContractViolation)),
            discriminatingProbes = 6,
        )
        val out = KotlinTestEmitter.emit(spec)
        assertTrue("assertFailsWith<ArithmeticException> { solve(intArrayOf(0)) }" in out, out)
        assertTrue("assertFailsWith<IndexOutOfBoundsException> { solve(intArrayOf(0)) }" in out, out)
        assertEquals(2, Regex("assertFailsWith<IllegalStateException>").findAll(out).count(), "CheckFailed and ExplicitError")
        assertTrue("assertFailsWith<IllegalArgumentException> { solve(intArrayOf(0)) }" in out, out)
        assertTrue("    // witness05: solve(intArrayOf(0)) runs out of fuel (OutOfFuel) in the accepted lane; a cost is not asserted.\n" in out, out)
        assertFalse("fun witness05" in out, "a cost trap is not a test")
        assertEquals(5, Regex("@Test").findAll(out).count())
        assertEquals(listOf("Test", "assertFailsWith"), Regex("import kotlin\\.test\\.(\\w+)").findAll(out).map { it.groupValues[1] }.toList())
    }

    @Test
    fun namesAndNumbers() {
        assertEquals("MergeIntervalsDistilledTest", KotlinTestEmitter.className("Merge intervals"))
        assertEquals("Case2SumDistilledTest", KotlinTestEmitter.className("2-sum"))
        assertEquals("CaseDistilledTest", KotlinTestEmitter.className("!!"))
        val taken = HashSet<String>()
        assertEquals("touchingIntervalsMerge", KotlinTestEmitter.testName("Touching intervals MERGE", taken) { "x" })
        assertEquals("touchingIntervalsMerge2", KotlinTestEmitter.testName("touching-intervals merge", taken) { "x" })
        assertEquals("witness07", KotlinTestEmitter.testName("  ", taken) { "witness07" })
        assertEquals("4,112", KotlinTestEmitter.formatCount(4_112))
        assertEquals("1,000,000", KotlinTestEmitter.formatCount(1_000_000))
        assertEquals("999", KotlinTestEmitter.formatCount(999))
        assertEquals("\"\\u0001\"", KotlinTestEmitter.stringLiteral("\u0001"))
    }

    /** Audit of Epic 8: `-2147483648` is a Long literal in Kotlin, so edge fields need `Int.MIN_VALUE` like every Int. */
    @Test
    fun edgeFieldsUseIntMinValue() {
        val m = Int.MIN_VALUE
        assertEquals("Edge(Int.MIN_VALUE, 0, -1)", KotlinTestEmitter.literal(ResultValue.EdgeR(m, 0, -1)))
        assertEquals(
            "Graph(2, directed = true, listOf(Edge(0, 1, Int.MIN_VALUE)))",
            KotlinTestEmitter.literal(ResultValue.GraphR(2, true, listOf(ResultValue.EdgeR(0, 1, m)))),
        )
        val probeGraph = ProbeValue.GraphV(2, listOf(EdgeV(1, 0, m)), directed = false)
        assertEquals("Graph(2, directed = false, listOf(Edge(1, 0, Int.MIN_VALUE)))", KotlinTestEmitter.literal(probeGraph, null))
    }

    /** End to end: fuzz-style classes on the max case, distilled and emitted through the facade. */
    @Test
    fun facadeDistillsAndEmitsASuite() {
        val engine = BenchEngine()
        val case = CaseFixtures.maxCase()
        val clusterer = DisagreementClusterer(case, emptyList())
        for (p in listOf(ints(-7, -3, -9, -2), ints(-5, -9), ints(3, 8))) {
            val outcome = engine.run(case, Probe(p))
            clusterer.add(Disagreement(outcome.probe, outcome.partition, emptyList()), epoch = 0)
        }
        val classes = clusterer.classes
        clusterer.setStatus(classes[2].id, ClassStatus.OpenClause) // skip-last on [0, 1]: ruled both acceptable
        val ruled = clusterer.classes
        val active = setOf(0, 1)
        val candidates = SetCoverDistiller.candidates(ruled).mapIndexed { i, c -> if (i == 0) c.copy(note = "all negative, max last") else c }
        val result = engine.distill(case, candidates, SetCoverDistiller.acceptedLane(case.claim, active), SetCoverDistiller.killLanes(case.claim, active))
        assertEquals(listOf(Obligation.Kill(2), Obligation.Kill(3)), result.matrix.obligations.take(2))
        assertEquals(listOf(0), result.set.tests, "[-2, -1] kills both struck lanes")
        val source = engine.testSuite(case, result, ruled, seed = 7, discriminatingProbes = 1_234)
        val expected = """
            // Distilled by Counterproof from 1,234 discriminating probes. Case: array-max. Seed: 7.
            import kotlin.test.Test
            import kotlin.test.assertEquals

            class ArrayMaxDistilledTest {
                @Test
                fun allNegativeMaxLast() {
                    assertEquals(-1, solve(intArrayOf(-2, -1)))
                }

                // OPEN CLAUSE: lanes disagree here and you ruled both acceptable.
                // solve(intArrayOf(0, 1)) -> 1  or  0
            }

        """.trimIndent()
        assertEquals(expected, source)
    }

    private fun probe(vararg v: dev.counterproof.app.engine.probe.ProbeValue) = Probe(v.toList())
}
