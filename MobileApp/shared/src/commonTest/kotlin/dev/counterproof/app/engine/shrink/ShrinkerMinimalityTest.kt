package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.KiteTestSupport.int
import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.KiteTestSupport.str
import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Blueprint Section 4.4: each bundled case's raw witness reduces to its stored minimal witness, and the result is
 * 1-minimal: no candidate of any pass still fails.
 */
class ShrinkerMinimalityTest {
    private val engine = CaseFixtures.engine

    @Test
    fun corpusWitnessesReduceToTheStoredMinimalWitnessAndAreOneMinimal() = runTest {
        // Cases with a raw witness (Refute); an Arbitrate reference witness is already minimal (CorpusIntegrityTest).
        for (spec in CaseFixtures.loadCorpus().filter { it.manifest.rawWitness != null }) {
            if (spec.id in CaseFixtures.BUDGET_CAPPED) continue // hashOverflowPairIsOneMinimalButNotWithinTheDefaultBudget
            val case = CaseFixtures.compile(spec)
            val keep = FailureSignature.of(case, engine.run(case, spec.manifest.rawWitness!!))!!
            val last = engine.reduce(case, spec.manifest.rawWitness!!, keep).toList().last()
            assertTrue(last.minimal, spec.id)
            assertEquals(spec.manifest.referenceWitness, last.probe, spec.id)
            val holds = FailurePredicate(case, keep)
            assertTrue(holds.holds(last.probe), "${spec.id}: the reduced witness still fails")
            for (pass in ShrinkPasses.default) {
                for (candidate in pass.candidates(last.probe, case.schema)) {
                    assertFalse(holds.holds(candidate), "${spec.id}: ${pass.name} candidate $candidate still fails, so ${last.probe} is not 1-minimal")
                }
            }
        }
    }

    /**
     * R21 (blueprint Section 5.3 asks for the `thue-morse` brush pair of 2,048 characters). Under the default budget the
     * reduction of the 1,024-character reference pair stops after 2,000 evaluations without finding anything smaller and
     * says so (`minimal = false`); `drop-chunks` alone has 2,047 candidates per string. With 8,000 evaluations every
     * candidate of every pass is tried and fails, so the pair is certified 1-minimal. The 2,048-character raw pair is
     * not re-reduced here (it is twice as long and equally budget-capped).
     */
    @Test
    fun hashOverflowPairIsOneMinimalButNotWithinTheDefaultBudget() = runTest {
        val spec = CaseFixtures.loadSpec(CaseFixtures.HASH_OVERFLOW_ID)
        val case = CaseFixtures.compile(spec)
        val reference = spec.manifest.referenceWitness!!
        val keep = FailureSignature.of(case, engine.run(case, reference))!!

        val capped = engine.reduce(case, reference, keep).toList()
        assertEquals(1, capped.size, "nothing smaller fails")
        assertFalse(capped.last().minimal, "the default budget cannot certify it")
        assertEquals(ShrinkBudget.Default.maxEvaluations, capped.last().evaluations)
        assertEquals(reference, capped.last().probe)

        val certified = engine.reduce(case, reference, keep, ShrinkBudget(8_000)).toList().last()
        assertTrue(certified.minimal, "every candidate tried within 8,000 evaluations")
        assertTrue(certified.evaluations > ShrinkBudget.Default.maxEvaluations)
        assertEquals(reference, certified.probe)
    }

    @Test
    fun longestRunExampleOfTheBlueprint() = runTest {
        val case = CaseFixtures.longestRun()
        val raw = Probe(ints(7, 3, 3, 9, 4, 4, 8, 1, 6))
        val frames = engine.reduce(case, raw, FailureSignature.PairSplit(0, 1)).toList()
        assertEquals(Probe(ints(0, 0)), frames.last().probe)
        assertEquals("drop-chunks", frames.first().pass, "the coarse pass goes first")
        assertTrue(frames.dropLast(1).all { it.pass in ShrinkPasses.default.map { p -> p.name } })
        assertEquals(frames.last().sizeBefore, frames.last().sizeAfter)
    }

    @Test
    fun hittingTheBudgetIsNotMinimal() = runTest {
        val case = CaseFixtures.longestRun()
        val frames = engine.reduce(case, Probe(ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), FailureSignature.PairSplit(0, 1), ShrinkBudget(3)).toList()
        val last = frames.last()
        assertTrue(last.done)
        assertFalse(last.minimal)
        assertTrue(last.evaluations <= 3)
    }

    @Test
    fun dropChunksTriesHalvesThenSmallerAlignedBlocks() {
        val schema = InputSchema(listOf(ParamSpec("a", ParamType.IntArrP(0, 8, -9, 9))))
        val got = DropChunks.candidates(Probe(ints(1, 2, 3, 4)), schema).map { (it.values[0] as ProbeValue.IntArrV).values }.toList()
        assertEquals(
            listOf(emptyList(), listOf(3, 4), listOf(1, 2), listOf(2, 3, 4), listOf(1, 3, 4), listOf(1, 2, 4), listOf(1, 2, 3)),
            got,
        )
        val strings = InputSchema(listOf(ParamSpec("s", ParamType.StrP("ab", 1, 8))))
        assertEquals(listOf("b", "a"), DropChunks.candidates(Probe(str("ab")), strings).map { (it.values[0] as ProbeValue.StrV).value }.toList())
    }

    @Test
    fun scalarPassesSearchTowardTheSimplestLegalValue() {
        val schema = InputSchema(listOf(ParamSpec("n", ParamType.IntP(3, 1000))))
        val got = ScalarToTarget.candidates(Probe(int(100)), schema).map { (it.values[0] as ProbeValue.IntV).value }.toList()
        assertEquals(3, got.first(), "the in-range value nearest zero first")
        assertEquals(listOf(3, 52, 76, 88, 94, 97, 99), got)

        val arrays = InputSchema(listOf(ParamSpec("a", ParamType.IntArrP(1, 4, -5, 5))))
        val elements = ElementToSimple.candidates(Probe(ints(4, -4)), arrays).map { (it.values[0] as ProbeValue.IntArrV).values }.toList()
        assertEquals(listOf(0, -4), elements[0])
        assertEquals(listOf(4, 0), elements[1], "breadth first: every slot's simplest value before any second choice")
        assertTrue(listOf(4, -1) in elements && listOf(1, -4) in elements)
    }

    @Test
    fun treeAndGraphPassesKeepTheirInvariants() {
        // 0 <- 1 <- 2, 0 <- 3
        val parent = listOf(-1, 0, 1, 0)
        assertEquals(listOf(-1, 0, 0), ContractTree.remove(parent, 1), "node 2 moves to node 1's parent; 3 renumbers to 2")
        assertEquals(listOf(-1, 0, 1), ContractTree.remove(parent, 3))
        assertEquals(listOf(-1, 0), ContractTree.removeRoot(listOf(-1, 0, 1)))
        val treeSchema = InputSchema(listOf(ParamSpec("t", ParamType.TreeP(1, 10))))
        for (c in ContractTree.candidates(Probe(ProbeValue.TreeV(parent)), treeSchema)) {
            val p = (c.values[0] as ProbeValue.TreeV).parent
            assertEquals(-1, p[0])
            assertTrue((1 until p.size).all { p[it] in 0 until it }, "$p")
        }

        val g = ProbeValue.GraphV(4, listOf(EdgeV(3, 1), EdgeV(1, 2)), directed = false)
        assertEquals(ProbeValue.GraphV(3, listOf(EdgeV(2, 1)), false), DropNodes.removeNode(g, 2))
        // BFS from 0 visits 0, 2, 3, then the isolated 1: labels 0->0, 2->1, 3->2, 1->3.
        assertEquals(ProbeValue.GraphV(4, listOf(EdgeV(0, 1), EdgeV(1, 2)), false), Relabel.bfsRelabel(ProbeValue.GraphV(4, listOf(EdgeV(0, 2), EdgeV(2, 3)), false)))
        val graphSchema = InputSchema(listOf(ParamSpec("g", ParamType.GraphP(1, 6, 10, false, 1, 9, true))))
        val first = DropNodes.candidates(Probe(g), graphSchema).first().values[0] as ProbeValue.GraphV
        assertEquals(3, first.n, "the isolated node 0 goes first")
        assertEquals(listOf(EdgeV(2, 0), EdgeV(0, 1)), first.edges)
    }

    @Test
    fun canonicalFormsPreserveEveryComparison() {
        assertEquals(listOf(listOf(0L, 3L, 0L, 6L), listOf(0L, 1L, 0L, 2L)), ShiftAndRank.canonicalForms(listOf(4, 7, 4, 10), -100, 100))
        assertEquals(listOf(listOf(1L, 2L, 3L)), ShiftAndRank.canonicalForms(listOf(1, 3, 4), 1, 100), "already at the floor: rank only")
        val schema = InputSchema(listOf(ParamSpec("iv", ParamType.IntervalsP(1, 4, 0, 50))))
        val shifted = ShiftAndRank.candidates(Probe(ProbeValue.IntervalsV(listOf(IntervalV(10, 20), IntervalV(15, 30)))), schema).first()
        assertEquals(ProbeValue.IntervalsV(listOf(IntervalV(0, 10), IntervalV(5, 20))), shifted.values[0])
    }
}
