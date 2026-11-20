package dev.counterproof.app.engine.tunnel

import dev.counterproof.app.domain.model.LaneStatus
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.guards.GuardChecker
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** The `ComplexityBounded` guard (blueprint Section 4.3) on A06 `sort-variants`, and its strikes in `ArbitrateUseCase`. */
class ComplexityGuardTest {
    private val engine = CaseFixtures.engine

    private suspend fun sortVariants() = CaseFixtures.compile(CaseFixtures.loadSpec(SORT_VARIANTS))

    private companion object {
        const val SORT_VARIANTS = "sort-variants"
        val QUADRATIC_LANES = setOf(1, 2, 3) // insertion, bubble, first-pivot quicksort
    }

    @Test
    fun sortVariantsStrikesTheThreeQuadraticSortsAndPassesTheMergeSorts() = runTest(timeout = 2.minutes) {
        val case = sortVariants()
        val guard = case.guards.filterIsInstance<Guard.ComplexityBounded>().single()
        assertEquals(ComplexityGuard.SIZES, ComplexityGuard.sizes(case, guard), "512 elements allowed: every size")
        val families = ComplexityGuard.families(case, guard)
        assertTrue("single" !in families && "empty" !in families && "random" in families && "sorted-up" in families, "$families")

        assertEquals(listOf("Merge sort", "Insertion sort", "Bubble sort", "Quicksort (first pivot)", "Merge dedup"), case.lanes.map { it.label })
        for (lane in case.lanes.indices) {
            val v = engine.checkComplexity(case, guard, lane)
            if (lane !in QUADRATIC_LANES) {
                assertNull(v, "lane $lane (${case.lanes[lane].label}): ${v?.detail}")
                continue
            }
            assertNotNull(v, "lane $lane (${case.lanes[lane].label}) is quadratic")
            assertEquals(guard, v.guard)
            assertEquals(lane, v.lane)
            val recipe = assertNotNull(v.recipe)
            assertEquals(256, recipe.size, "the witness is the largest swept size")
            assertEquals(v.probe, engine.expand(case, recipe), "the recipe reproduces the witness probe")
            assertEquals(256, ProbeSize.elementsOf(v.probe.values[0]))
            assertTrue("n^2" in v.detail && "traps" !in v.detail, v.detail)
            val run = case.lanes[lane].vm.run(v.probe, RunConfig.Sweep)
            assertNull(run.trap, "lane $lane: no StackOverflow at 256 (depth stays below MAX_DEPTH)")
            assertTrue(run.fuel > 400_000, "lane $lane spends ${run.fuel} on 256 elements")
            // The sweep of that family fits n^2 confidently.
            val fit = CurveFitter().fit(SizeSweep.points(case, lane, recipe.family, ComplexityGuard.SIZES, recipe.seed, "a"))!!
            assertEquals(ComplexityClass.N_SQUARED, fit.best)
            assertTrue(fit.confident)
        }
        // The engine's default GuardChecker decides the guard through the same sweep.
        assertEquals(engine.checkComplexity(case, guard, 3), GuardChecker().check(case, guard, 3, Probe(listOf(ProbeValue.IntArrV(listOf(0))))))
        assertNull(GuardChecker(complexityCheck = null).check(case, guard, 3, Probe(listOf(ProbeValue.IntArrV(listOf(0))))))
    }

    @Test
    fun aCostTrapViolatesAtItsSizeAndSmallSchemasCannotBeFitted() = runTest {
        val deep = """
            fun depth(k: Int): Int {
                if (k == 0) {
                    return 0
                }
                return depth(k - 1) + 1
            }

            fun solve(a: IntArray): Int {
                return depth(a.size * 10)
            }
        """
        val linear = """
            fun solve(a: IntArray): Int {
                return a.size
            }
        """
        val quadratic = """
            fun solve(a: IntArray): Int {
                var count = 0
                for (i in 0 until a.size) {
                    for (j in 0 until a.size) {
                        count++
                    }
                }
                return count
            }
        """
        val guard = Guard.ComplexityBounded(ComplexityClass.N, "a")
        val wide = CaseFixtures.compile(CaseFixtures.arbitrate("deep", listOf(deep, linear, quadratic), listOf(guard), contract = CaseFixtures.SWEEP_CONTRACT, schema = CaseFixtures.intArraySchema(minLength = 0, maxLength = 2048)))
        val trap = assertNotNull(engine.checkComplexity(wide, guard, 0))
        assertEquals(256, trap.recipe?.size, "depth 2,560 overflows only at 256")
        assertTrue("StackOverflow" in trap.detail, trap.detail)
        assertNull(engine.checkComplexity(wide, guard, 1))
        assertNotNull(engine.checkComplexity(wide, guard, 2))
        assertNull(engine.checkComplexity(wide, guard, 7), "no such lane")
        assertNull(engine.checkComplexity(wide, Guard.ComplexityBounded(ComplexityClass.N, "missing"), 2), "no such parameter")

        // A 64-element schema sweeps 16, 32, 64: too few points to fit, so only a trap could violate.
        val narrow = CaseFixtures.compile(CaseFixtures.arbitrate("narrow", listOf(quadratic, linear), listOf(guard)))
        assertEquals(listOf(16, 32, 64), ComplexityGuard.sizes(narrow, guard))
        assertNull(engine.checkComplexity(narrow, guard, 0))
    }

    @Test
    fun openingSortVariantsStrikesTheQuadraticLanesWithGuardWitnesses() = runTest(timeout = 2.minutes) {
        val env = ArbitrateTestEnv(this)
        env.install(SORT_VARIANTS)
        val session = env.open(SORT_VARIANTS)

        assertEquals(setOf(0, 4), session.activeLanes)
        assertEquals(QUADRATIC_LANES.sorted(), session.guardWitnesses.map { it.lane })
        assertTrue(session.guardWitnesses.all { it.guard is Guard.ComplexityBounded && it.recipe != null })
        assertFalse(session.isComplete, "two lanes remain to arbitrate")
        for (lane in session.lanes) {
            val struck = lane.ordinal in QUADRATIC_LANES
            assertEquals(if (struck) LaneStatus.STRUCK else LaneStatus.ACTIVE, lane.status, "lane ${lane.ordinal} as the session sees it")
            assertNull(lane.struckByRulingId, "the guard strikes with no ruling")
        }
        val stored = env.cases.getLanes(SORT_VARIANTS).getOrThrow()
        assertEquals(QUADRATIC_LANES, stored.filter { it.isStruck }.map { it.ordinal }.toSet())

        val witnesses = env.witnesses.observeByCase(SORT_VARIANTS).first()
        assertEquals(3, witnesses.size)
        assertTrue(witnesses.all { it.splitKind == SplitKind.GUARD && !it.isMinimal && it.sessionId == null })
        assertEquals(session.guardWitnesses.map { it.recipe }.toSet(), witnesses.map { it.recipe }.toSet())
        assertEquals(session.guardWitnesses.map { it.probe }.toSet(), witnesses.map { it.probe }.toSet())

        // The fuzzer runs on the survivors only: merge sort and merge dedup disagree on [0, 0].
        session.runEpoch()
        assertTrue(session.openClasses.all { cls -> cls.partition.lanes.all { it in setOf(0, 4) } })

        // Reopening keeps the strikes (already STRUCK lanes are not swept again); a reset sweeps again without
        // storing the same witnesses twice.
        val reopened = env.open(SORT_VARIANTS)
        assertEquals(setOf(0, 4), reopened.activeLanes)
        assertEquals(emptyList(), reopened.guardWitnesses)
        env.arbitrate.reset(SORT_VARIANTS).getOrThrow()
        val rerun = env.open(SORT_VARIANTS)
        assertEquals(setOf(0, 4), rerun.activeLanes)
        assertEquals(3, rerun.guardWitnesses.size)
        assertEquals(3, env.witnesses.observeByCase(SORT_VARIANTS).first().size)
    }

    @Test
    fun aStoredGuardWitnessOfOneLaneDoesNotStandInForAnotherLaneStruckOnTheSameRecipe() = runTest(timeout = 2.minutes) {
        // Bubble (lane 2) and first-pivot quicksort (lane 3) are both exposed by sorted-up at n = 256.
        val first = ArbitrateTestEnv(this)
        first.install(SORT_VARIANTS)
        first.open(SORT_VARIANTS)
        val rows = first.witnesses.observeByCase(SORT_VARIANTS).first()
        val lane2 = rows.single { it.partitionSignature == "2" }
        assertEquals(lane2.recipe, rows.single { it.partitionSignature == "3" }.recipe, "precondition: one recipe, two lanes")

        // Only lane 2's witness got stored before (an open interrupted between the two lanes).
        val env = ArbitrateTestEnv(this)
        env.install(SORT_VARIANTS)
        env.witnesses.save(lane2.copy(id = "stored-lane-2")).getOrThrow()
        env.open(SORT_VARIANTS)

        val stored = env.witnesses.observeByCase(SORT_VARIANTS).first().filter { it.splitKind == SplitKind.GUARD }
        assertEquals(listOf("1", "2", "3"), stored.map { it.partitionSignature }.sorted(), "each struck lane keeps one witness")
    }

    @Test
    fun casesWithoutAComplexityGuardOpenUntouched() = runTest {
        val env = ArbitrateTestEnv(this)
        env.install(ArbitrateTestEnv.MERGE)
        val session = env.open(ArbitrateTestEnv.MERGE)
        assertEquals(session.case.lanes.indices.toSet(), session.activeLanes)
        assertEquals(emptyList(), session.guardWitnesses)
        assertTrue(env.witnesses.observeByCase(ArbitrateTestEnv.MERGE).first().isEmpty())
    }
}
