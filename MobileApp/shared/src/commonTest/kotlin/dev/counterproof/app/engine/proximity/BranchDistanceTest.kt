package dev.counterproof.app.engine.proximity

import dev.counterproof.app.engine.KiteTestSupport.compileOk
import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.kite.compile.CmpKind
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.ContractRunner
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.Vm
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BranchDistanceTest {
    @Test
    fun numericComparisonsFollowTheBlueprintTable() {
        // a == b
        assertEquals(5, BranchDistance.distTrue(CmpKind.EQ, 4, 9))
        assertEquals(0, BranchDistance.distFalse(CmpKind.EQ, 4, 9))
        assertEquals(0, BranchDistance.distTrue(CmpKind.EQ, 7, 7))
        assertEquals(1, BranchDistance.distFalse(CmpKind.EQ, 7, 7))
        // a != b
        assertEquals(1, BranchDistance.distTrue(CmpKind.NE, 7, 7))
        assertEquals(3, BranchDistance.distFalse(CmpKind.NE, 7, 4))
        // a < b
        assertEquals(0, BranchDistance.distTrue(CmpKind.LT, 2, 5))
        assertEquals(3, BranchDistance.distFalse(CmpKind.LT, 2, 5))
        assertEquals(4, BranchDistance.distTrue(CmpKind.LT, 8, 5))
        assertEquals(1, BranchDistance.distTrue(CmpKind.LT, 5, 5))
        // a <= b
        assertEquals(0, BranchDistance.distTrue(CmpKind.LE, 5, 5))
        assertEquals(1, BranchDistance.distFalse(CmpKind.LE, 5, 5))
        assertEquals(3, BranchDistance.distTrue(CmpKind.LE, 8, 5))
        // > and >= mirror < and <=
        assertEquals(BranchDistance.distTrue(CmpKind.LT, 5, 8), BranchDistance.distTrue(CmpKind.GT, 8, 5))
        assertEquals(BranchDistance.distTrue(CmpKind.LE, 5, 8), BranchDistance.distTrue(CmpKind.GE, 8, 5))
        assertEquals(4, BranchDistance.distTrue(CmpKind.GT, 5, 8))
        assertEquals(3, BranchDistance.distTrue(CmpKind.GE, 5, 8))
    }

    @Test
    fun distancesSaturateInsteadOfOverflowing() {
        assertEquals(Long.MAX_VALUE, BranchDistance.distTrue(CmpKind.EQ, Long.MIN_VALUE, Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, BranchDistance.distTrue(CmpKind.LT, Long.MAX_VALUE, Long.MIN_VALUE))
        assertEquals(Long.MAX_VALUE, BranchDistance.distFalse(CmpKind.NE, Long.MIN_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun booleansStringsAndRecords() {
        assertEquals(0, BranchDistance.boolTrue(true))
        assertEquals(1, BranchDistance.boolTrue(false))
        assertEquals(1, BranchDistance.boolFalse(true))
        assertEquals(0, BranchDistance.stringDistance("abc", "abc"))
        assertEquals(1, BranchDistance.stringDistance("abc", "abd"))
        assertEquals(3, BranchDistance.stringDistance("ab", "xbzz"))
        assertEquals(7, BranchDistance.recordDistance(1, 2, 0, 4, 6, 0))
    }

    @Test
    fun atomStatsKeepTheMinimumAndTheLastEvaluation() {
        val s = AtomStats(1)
        s.record(0, 5, 0)
        s.record(0, 0, 1)
        s.record(0, 7, 0)
        assertEquals(0, s.minTrue[0])
        assertEquals(0, s.distance(0, true, DistanceMode.Minimum))
        assertEquals(7, s.distance(0, true, DistanceMode.Last))
        assertEquals(0, s.distance(0, false, DistanceMode.Last))
        assertEquals(3, s.hits[0])
        assertTrue(s.wasTrue(0) && s.wasFalse(0))
        assertEquals(Long.MAX_VALUE, s.distance(5, true), "an atom of another program reads as never evaluated")
        s.reset()
        assertEquals(Long.MAX_VALUE, s.lastTrue[0])
        assertEquals(0, s.hits[0])
    }

    @Test
    fun vmRecordsDistancesIntoSuppliedStats() {
        val chunk = compileOk("fun solve(a: IntArray): Int {\n    var n = 0\n    for (x in a) {\n        if (x == 10) {\n            n++\n        }\n    }\n    return n\n}").chunk
        val stats = AtomStats(chunk.atoms.size)
        val r = Vm(chunk).run(Probe(ints(3, 8, 12)), RunConfig.Gauge, atoms = stats)
        assertTrue(r.atomStats === stats)
        val eq = chunk.atoms.single { it.text == "x == 10" }.atomId
        assertEquals(2, stats.minTrue[eq])
        assertEquals(2, stats.lastTrue[eq], "the last evaluation is x = 12")
        // reuse resets
        Vm(chunk).run(Probe(ints(10)), RunConfig.Gauge, atoms = stats)
        assertEquals(0, stats.minTrue[eq])
        assertEquals(1, stats.hits[eq])
    }

    /** Audit note 1: a failing `require` inside a loop is measured at the iteration that failed. */
    @Test
    fun loopRequireDistanceIsMeasuredAtTheFailingIteration() {
        val compiled = compileOk(
            """
            fun contract(a: IntArray) {
                require(a.size in 1..64) { "length must be 1 to 64" }
                for (x in a) require(x in 0..1000) { "values must be within 0..1000" }
            }
            """,
        )
        val runner = ContractRunner.of(compiled)
        val v = assertIs<ContractResult.Violation>(runner.run(Probe(ints(0, 1500))))
        assertEquals("values must be within 0..1000", v.message)
        assertEquals(500, v.distance, "x = 1500 is 500 above the bound; the passing x = 0 must not mask it")
        assertTrue(v.isNamedRule)
        // Without chains the fallback also reads the last evaluation.
        assertEquals(500, assertIs<ContractResult.Violation>(ContractRunner(compiled.chunk).run(Probe(ints(0, 1500)))).distance)
        // Closer values read closer.
        assertEquals(1, assertIs<ContractResult.Violation>(runner.run(Probe(ints(7, 1001)))).distance)
        assertEquals(3, assertIs<ContractResult.Violation>(runner.run(Probe(ints(5, -3, 20)))).distance)
        assertIs<ContractResult.Ok>(runner.run(Probe(ints(0, 1000))))
    }

    @Test
    fun violationDistanceFollowsTheRuleLogic() {
        val negated = ContractRunner.of(compileOk("fun contract(a: IntArray) {\n    require(!(a.size > 2)) { \"at most two\" }\n}"))
        assertEquals(3, assertIs<ContractResult.Violation>(negated.run(Probe(ints(1, 2, 3, 4, 5)))).distance, "5 elements: 3 too many")
        val either = ContractRunner.of(compileOk("fun contract(x: Int) {\n    require(x == 10 || x == 50) { \"x must be 10 or 50\" }\n}"))
        assertEquals(3, assertIs<ContractResult.Violation>(either.run(Probe(int(47)))).distance)
        assertEquals(2, assertIs<ContractResult.Violation>(either.run(Probe(int(12)))).distance)
    }

    @Test
    fun unnamedAndRuntimeViolationsAreNotNamedRules() {
        val bare = ContractRunner.of(compileOk("fun contract(a: IntArray) {\n    require(a.size > 0)\n}"))
        assertTrue(!assertIs<ContractResult.Violation>(bare.run(Probe(ints()))).isNamedRule)
        val index = ContractRunner.of(compileOk("fun contract(a: IntArray) {\n    require(a[0] > 0) { \"first positive\" }\n}"))
        assertTrue(!assertIs<ContractResult.Violation>(index.run(Probe(ints()))).isNamedRule, "an IndexOutOfBounds trap is not a named rule")
    }
}
