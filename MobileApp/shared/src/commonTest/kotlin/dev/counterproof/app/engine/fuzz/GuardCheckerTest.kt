package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.guards.GuardCheck
import dev.counterproof.app.engine.fuzz.guards.GuardChecker
import dev.counterproof.app.engine.fuzz.guards.GuardViolation
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.Partition
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.shrink.FailureSignature
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class GuardCheckerTest {
    private val checker = GuardChecker()

    /** Lanes: 0 sort, 1 sorts the first two only, 2 drops the last, 3 appends a zero, 4 reverses. */
    private val case = CaseFixtures.compile(
        CaseFixtures.arbitrate(
            "guards",
            listOf(CaseFixtures.SORT_CORRECT, CaseFixtures.SORT_FIRST_TWO, CaseFixtures.DROP_LAST, CaseFixtures.APPEND_ZERO, CaseFixtures.REVERSE),
        ),
    )

    private fun probe(vararg v: Int) = Probe(ints(*v))

    private fun check(guard: Guard, lane: Int, vararg v: Int) = checker.check(case, guard, lane, probe(*v))

    @Test
    fun idempotentFeedsTheResultBack() {
        assertEquals(0, GuardChecker.idempotentParam(case, 0))
        assertNull(check(Guard.Idempotent, 0, 3, 1, 2), "sorting twice sorts once")
        assertNull(check(Guard.Idempotent, 1, 3, 2, 1), "[3,2,1] -> [2,3,1] -> [2,3,1]")
        val v = assertNotNull(check(Guard.Idempotent, 4, 1, 2, 3))
        assertEquals(Guard.Idempotent, v.guard)
        assertEquals(4, v.lane)
        assertEquals("f(x) = [3, 2, 1], but f(f(x)) = [1, 2, 3]", v.detail)
        assertNull(check(Guard.Idempotent, 4, 7, 7), "a palindrome reverses to itself")
    }

    @Test
    fun idempotentSkipsResultsTheContractRejects() {
        // DROP_LAST on one element returns an empty array, which the contract (size 1..64) rejects: not judged.
        assertNull(check(Guard.Idempotent, 2, 5))
        // On two elements the result [5] is fed back and gives [], not [5].
        val v = assertNotNull(check(Guard.Idempotent, 2, 5, 6))
        assertEquals("f(x) = [5], but f(f(x)) = []", v.detail)
    }

    @Test
    fun idempotentNeedsExactlyOneParameterOfTheReturnType() {
        val max = CaseFixtures.maxCase() // IntArray -> Int: no parameter matches
        assertEquals(-1, GuardChecker.idempotentParam(max, 0))
        assertNull(checker.check(max, Guard.Idempotent, 0, probe(1, 2)))
    }

    @Test
    fun orderInsensitiveTriesThreeReorderings() {
        val g = Guard.OrderInsensitive("a")
        assertNull(check(g, 0, 3, 1, 2), "sorting ignores order")
        val v = assertNotNull(check(g, 1, 3, 1, 2))
        assertEquals("a reversed gives [1, 2, 3], but a as given gives [1, 3, 2]", v.detail)
        assertNotNull(check(g, 4, 1, 2))
        assertNull(check(g, 4, 9), "one element has no other order")

        val reorderings = GuardChecker.reorderings(ints(1, 2, 3, 4), seed = 7)
        assertEquals(listOf("reversed", "rotated by one"), reorderings.take(2).map { it.first })
        assertEquals(ints(4, 3, 2, 1), reorderings[0].second)
        assertEquals(ints(2, 3, 4, 1), reorderings[1].second)
        assertTrue(reorderings.size <= 3)
        assertEquals(reorderings, GuardChecker.reorderings(ints(1, 2, 3, 4), seed = 7), "the shuffle is seeded")
        assertEquals(emptyList(), GuardChecker.reorderings(ints(5, 5, 5), seed = 1), "every reordering equals the input")
        assertEquals(emptyList(), GuardChecker.reorderings(ProbeValue.IntV(3), seed = 1))
    }

    @Test
    fun lengthPreservingComparesElementCounts() {
        val strict = Guard.LengthPreserving("a")
        val shorterOk = Guard.LengthPreserving("a", allowShorter = true)
        assertNull(check(strict, 0, 3, 1, 2))
        assertNull(check(shorterOk, 0, 3, 1, 2))

        val shorter = assertNotNull(check(strict, 2, 3, 1, 2))
        assertEquals("The result has 2 element(s) and differs in length from a, which has 3", shorter.detail)
        assertNull(check(shorterOk, 2, 3, 1, 2), "shorter is allowed")

        assertNotNull(check(strict, 3, 3, 1, 2))
        val longer = assertNotNull(check(shorterOk, 3, 3, 1, 2))
        assertEquals("The result has 4 element(s) and is longer than a, which has 3", longer.detail)
    }

    @Test
    fun sortedOutputAndPermutation() {
        assertNull(check(Guard.SortedOutput, 0, 3, 1, 2))
        val unsorted = assertNotNull(check(Guard.SortedOutput, 1, 3, 1, 2))
        assertEquals("The result is not sorted: 3 comes before 2 at index 2", unsorted.detail)
        assertNull(check(Guard.SortedOutput, 1, 2, 1), "two elements are always ordered by lane 1")

        val p = Guard.PermutationOfInput("a")
        assertNull(check(p, 0, 3, 1, 2, 1))
        assertNull(check(p, 1, 3, 1, 2, 1))
        assertNull(check(p, 4, 3, 1, 2, 1))
        assertEquals("The result [3, 1] is not a permutation of a", assertNotNull(check(p, 2, 3, 1, 2)).detail)
        assertNotNull(check(p, 3, 3, 1, 2))
    }

    @Test
    fun complexityIsTheWindTunnelSeam() {
        val g = Guard.ComplexityBounded(ComplexityClass.N, "a")
        // The default seam is the Wind Tunnel's ComplexityGuard: this 64-element schema sweeps 16, 32 and 64 only,
        // too few points to fit a curve, so nothing is decided.
        assertNull(check(g, 0, 1, 2))
        assertNull(GuardChecker(complexityCheck = null).check(case, g, 0, probe(1, 2)), "no seam: never violated")
        val seam = GuardChecker { _, guard, lane -> GuardViolation(guard, lane, probe(1), "too slow") }
        assertEquals("too slow", assertNotNull(seam.check(case, g, 2, probe(1, 2))).detail)
    }

    @Test
    fun boundCheckerAgreesWithTheStatelessOne() {
        val bound = checker.bind(case)
        val guards = listOf(Guard.Idempotent, Guard.OrderInsensitive("a"), Guard.LengthPreserving("a"), Guard.SortedOutput, Guard.PermutationOfInput("a"))
        val probes = listOf(probe(3, 1, 2), probe(5), probe(-4, 9, 9, 0), probe(1, 2, 3))
        for (g in guards) for (lane in case.lanes.indices) for (p in probes) assertEquals(checker.check(case, g, lane, p), bound.check(g, lane, p), "$g lane $lane $p")
    }

    /** Blueprint Section 4.3: when a class is found, a violating block gets a flag, even when it is the majority. */
    @Test
    fun majorityIsWrong() {
        val spec = CaseFixtures.arbitrate(
            "majority-wrong",
            listOf(CaseFixtures.SORT_CORRECT, CaseFixtures.SORT_FIRST_TWO, CaseFixtures.SORT_FIRST_TWO_ALT),
            guards = listOf(Guard.SortedOutput, Guard.PermutationOfInput("a")),
        )
        val majority = CaseFixtures.compile(spec)
        val clusterer = DisagreementClusterer(majority, majority.guards)
        val outcome = BenchEngine().run(majority, probe(3, 2, 1))
        clusterer.add(Disagreement(outcome.probe, outcome.partition, emptyList()), epoch = 0)
        val cls = clusterer.classes.single()
        assertEquals(Partition(listOf(listOf(0), listOf(1, 2))), cls.partition)
        assertEquals(listOf(1, 2), cls.partition.majority())
        assertEquals(listOf(GuardFlag(1, Guard.SortedOutput)), cls.guardFlags, "the majority breaks SortedOutput; everyone keeps the multiset")
        assertTrue(cls.flagsOf(0).isEmpty(), "the minority block is clean")
    }

    /** Every active lane agrees and every one breaks the guard: the fuzzer reports it once, since no vote can show it. */
    @Test
    fun unanimousGuardBreakIsReported() = runTest(timeout = 60.seconds) {
        val spec = CaseFixtures.arbitrate("unsorted-together", listOf(CaseFixtures.SORT_FIRST_TWO, CaseFixtures.SORT_FIRST_TWO_ALT), guards = listOf(Guard.SortedOutput))
        val together = CaseFixtures.compile(spec)
        val config = FuzzConfig(seed = 11, activeLanes = setOf(0, 1), guards = together.guards, batchSize = 32, batchesPerEpoch = 2, maxEpochs = 3)
        val events = BenchEngine().fuzz(together, config).toList()
        val broken = events.filterIsInstance<FuzzEvent.GuardBroken>()
        assertEquals(1, broken.size, "reported once per guard")
        val v = broken.single().violation
        assertEquals(Guard.SortedOutput, v.guard)
        assertEquals(0, v.lane)
        assertTrue(v.detail.startsWith("All 2 active lanes agree and break it. The result is not sorted"), v.detail)
        assertTrue(events.none { it is FuzzEvent.ClassFound }, "the lanes never disagree")
        // Each lane really breaks it on the witness.
        for (lane in 0..1) assertNotNull(checker.check(together, Guard.SortedOutput, lane, v.probe))
    }

    @Test
    fun engineUsesTheCheckerForGuardSplitsAndReductions() = runTest(timeout = 60.seconds) {
        // Two lanes that agree everywhere but break SortedOutput: no output split, but a guard split, reducible.
        val spec = CaseFixtures.arbitrate("unsorted-pair", listOf(CaseFixtures.SORT_FIRST_TWO, CaseFixtures.SORT_FIRST_TWO_ALT), guards = listOf(Guard.SortedOutput))
        val pair = CaseFixtures.compile(spec)
        val engine = BenchEngine()
        val outcome = engine.run(pair, probe(9, 4, 7, 1))
        assertEquals(Partition(listOf(listOf(0, 1))), outcome.partition)
        val split = assertIs<Split.Guarded>(outcome.split)
        assertEquals(Guard.SortedOutput, split.violation.guard)
        val last = engine.reduce(pair, outcome.probe, FailureSignature.GuardStill(Guard.SortedOutput, 0)).last()
        assertTrue(last.done)
        assertEquals(3, last.probe.values.single().let { (it as ProbeValue.IntArrV).values.size }, "three elements are needed to stay unsorted")

        // With no checker the engine stays sound and simply finds no guard split.
        val none = BenchEngine(guardCheck = GuardCheck.None)
        assertNull(none.run(pair, probe(9, 4, 7, 1)).split)
        assertEquals(1, none.reduce(pair, outcome.probe, FailureSignature.GuardStill(Guard.SortedOutput, 0)).toList().size)
    }
}
