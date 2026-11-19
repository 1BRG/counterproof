package dev.counterproof.app.engine.tunnel

import dev.counterproof.app.engine.casefile.Budget
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Wind Tunnel's [SizeSweep] and [BudgetChecker] (blueprint Section 4.5) through the `BenchEngine` facade. */
class SizeSweepTest {
    private val engine = CaseFixtures.engine

    private suspend fun quicksort() = CaseFixtures.compile(CaseFixtures.loadSpec("quicksort-first-pivot"))

    private val quadratic = """
        fun solve(a: IntArray): Int {
            var count = 0
            for (i in 0 until a.size) {
                for (j in 0 until a.size) {
                    if (a[i] < a[j]) {
                        count++
                    }
                }
            }
            return count
        }
    """

    @Test
    fun sizesDoubleFromSixteenUpToTheSchemaMaximum() = runTest {
        assertEquals(listOf(16, 32, 64, 128, 256, 512, 1024), SizeSweep.defaultSizes(1024))
        assertEquals(SizeSweep.defaultSizes(1024), SizeSweep.defaultSizes(2047))
        assertEquals(emptyList(), SizeSweep.defaultSizes(15))
        assertEquals(listOf(16), SizeSweep.defaultSizes(31))
        val capped = SizeSweep.defaultSizes(Int.MAX_VALUE)
        assertEquals(SizeSweep.MAX_POINTS, capped.size)
        assertEquals(32_768, capped.last())
        assertEquals(SizeSweep.defaultSizes(1024), SizeSweep.defaultSizes(quicksort()))
    }

    @Test
    fun everyPointIsTheRunOfItsExpandedRecipe() = runTest {
        val case = quicksort()
        val points = engine.sweep(case, 0, "sorted-up", seed = 42L).toList()
        assertEquals(SizeSweep.defaultSizes(1024), points.map { it.n })
        for (p in points) {
            assertNull(p.recipeSeed, "structured families run once with the sweep seed")
            val recipe = ProbeRecipe("sorted-up", p.n, 42L, SizeSweep.defaults(case))
            val probe = assertNotNull(engine.expand(case, recipe))
            assertEquals(probe, RecipeExpander.expand(recipe, case.schema, "a"))
            assertEquals(p.n, ProbeSize.elementsOf(probe.values[0]))
            val run = case.lanes[0].vm.run(probe, RunConfig.Sweep)
            assertEquals(p.fuel, run.fuel, "n = ${p.n}")
            assertEquals(p.steps, run.steps, "n = ${p.n}")
        }
        // The same sweep through the blocking entry point and a second collection.
        assertEquals(points, SizeSweep.points(case, 0, "sorted-up", SizeSweep.defaultSizes(case), 42L))
        assertEquals(points, engine.sweep(case, 0, "sorted-up", seed = 42L).toList())
    }

    @Test
    fun randomKeepsTheMedianOfThreeSeedsAndItsSeedReproducesIt() = runTest {
        val case = quicksort()
        val points = engine.sweep(case, 0, SizeSweep.RANDOM_FAMILY, sizes = listOf(64, 256), seed = 100L).toList()
        assertEquals(listOf(64, 256), points.map { it.n })
        for (p in points) {
            val fuels = (100L..102L).map { s -> s to case.lanes[0].vm.run(engine.expand(case, SizeSweep.recipe(case, "random", p.n, s))!!, RunConfig.Sweep).fuel }
            val median = fuels.sortedBy { it.second }[1]
            assertEquals(median.second, p.fuel, "n = ${p.n}: $fuels")
            assertEquals(median.first, p.recipeSeed)
            val again = engine.expand(case, ProbeRecipe("random", p.n, p.recipeSeed!!, SizeSweep.defaults(case)))!!
            assertEquals(p.fuel, case.lanes[0].vm.run(again, RunConfig.Sweep).fuel, "a sealed recipe reproduces the median run")
        }
    }

    @Test
    fun sizesAndFamiliesTheContractRejectsAreSkipped() = runTest {
        val small = CaseFixtures.compile(
            CaseFixtures.stress(
                "small-contract",
                quadratic,
                contract = """
                    fun contract(a: IntArray) {
                        require(a.size <= 100) { "at most 100 values" }
                        for (i in 1 until a.size) require(a[i] != a[0]) { "the first value is unique" }
                    }
                """,
            ),
        )
        assertEquals(listOf(16, 32, 64), engine.sweep(small, 0, "distinct", seed = 1L).toList().map { it.n })
        assertEquals(emptyList(), engine.sweep(small, 0, "all-equal", seed = 1L).toList(), "every size rejected")
        assertEquals(emptyList(), engine.sweep(small, 0, "no-such-brush", seed = 1L).toList(), "an unknown family expands to nothing")
        assertFailsWith<IllegalArgumentException> { engine.sweep(small, 3, "distinct") }
    }

    @Test
    fun theSweepStopsAfterFiveMillionFuelOrACostTrap() = runTest {
        val quad = CaseFixtures.compile(CaseFixtures.stress("quad", quadratic))
        val points = engine.sweep(quad, 0, "all-equal", seed = 1L).toList()
        val last = points.last()
        assertTrue(last.fuel > SizeSweep.STOP_FUEL, "$points")
        assertTrue(points.dropLast(1).all { it.fuel <= SizeSweep.STOP_FUEL }, "$points")
        assertTrue(last.n < 2048, "sizes after the expensive point never run")

        val deep = CaseFixtures.compile(
            CaseFixtures.stress(
                "deep",
                """
                fun depth(k: Int): Int {
                    if (k == 0) {
                        return 0
                    }
                    return depth(k - 1) + 1
                }

                fun solve(a: IntArray): Int {
                    return depth(a.size)
                }
                """,
            ),
        )
        val trapped = engine.sweep(deep, 0, "all-equal", sizes = listOf(512, 2048, 1024), seed = 1L).toList()
        assertEquals(listOf(512, 2048), trapped.map { it.n })
        assertEquals(TrapKind.StackOverflow, trapped.last().trap)
        assertTrue(SizeSweep.stopsAfter(trapped.last()))
        assertFalse(SizeSweep.stopsAfter(SweepPoint(16, 10, 1, TrapKind.DivideByZero)))
        assertEquals(setOf(TrapKind.OutOfFuel, TrapKind.StackOverflow, TrapKind.HeapLimit), SizeSweep.COST_TRAPS)
    }

    @Test
    fun budgetVerdictsNameTheSmallestFailingSize() = runTest {
        val case = quicksort()
        val budget = assertNotNull(case.manifest.budget)
        val defaults = SizeSweep.defaults(case)

        val bad = engine.sweep(case, 0, "sorted-up", seed = 42L).toList()
        val verdict = BudgetChecker.check(budget, bad, "sorted-up", 42L, defaults)
        assertTrue(verdict.failed)
        val first = assertNotNull(verdict.violation)
        assertTrue(bad.filter { it.n < first.n }.none { BudgetChecker.breaks(budget, it) }, "the smallest failing size")
        assertTrue(first.fuel > budget.at(first.n))
        assertEquals(first.n, verdict.overBudgetAtN)
        assertEquals(ProbeRecipe("sorted-up", first.n, 42L, defaults), verdict.witnessRecipe)
        assertEquals(case.manifest.referenceRecipe, verdict.witnessRecipe, "S01's reference recipe is the checker's witness")
        assertEquals(ComplexityClass.N_SQUARED, verdict.fit?.best)
        assertTrue(verdict.classExceeded)

        val good = engine.sweep(case, 0, "random", seed = 42L).toList()
        val passing = BudgetChecker.check(budget, good, "random", 42L, defaults)
        assertFalse(passing.failed)
        assertNull(passing.witnessRecipe)
        assertEquals(ComplexityClass.N_LOG_N, passing.fit?.best)
        assertFalse(passing.classExceeded)

        // A cost trap breaks any budget; a random witness keeps its median seed.
        val generous = Budget(ComplexityClass.N_CUBED, 1e6, "a")
        val trap = BudgetChecker.check(generous, listOf(SweepPoint(16, 5, 1), SweepPoint(32, 7, 1, TrapKind.HeapLimit, recipeSeed = 9L)), "random", 1L, defaults, fit = null)
        assertEquals(32, trap.overBudgetAtN)
        assertEquals(9L, trap.witnessRecipe?.seed)
        assertFalse(trap.classExceeded, "no fit, no class verdict")
        // A confident fit above the bound exceeds the class even when every point is within budget.
        val quadFit = CurveFitter().fit(bad)!!
        assertTrue(BudgetChecker.check(Budget(ComplexityClass.N_LOG_N, 1e9, "a"), bad, "sorted-up", 42L, defaults).let { !it.failed && it.classExceeded })
        assertFalse(BudgetChecker.check(budget, bad, "sorted-up", 42L, defaults, fit = quadFit.copy(confident = false)).classExceeded)
    }

    @Test
    fun aCancelledSweepStopsBeforeTheNextRun() = runTest {
        val case = quicksort()
        val got = mutableListOf<SweepPoint>()
        val job = launch {
            engine.sweep(case, 0, "sorted-up", seed = 42L).collect {
                got += it
                if (got.size == 2) currentCoroutineContext().cancel()
            }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(listOf(16, 32), got.map { it.n })

        // The blocking sweep calls its hook before every run: once per size, three times per size for `random`.
        var calls = 0
        SizeSweep.points(case, 0, "sorted-up", listOf(16, 32, 64), 42L) { calls++ }
        assertEquals(3, calls)
        calls = 0
        SizeSweep.points(case, 0, "random", listOf(16, 32, 64), 42L) { calls++ }
        assertEquals(9, calls)
        calls = 0
        assertFailsWith<CancellationException> {
            SizeSweep.points(case, 0, "random", listOf(16, 32, 64), 42L) { if (++calls == 4) throw CancellationException("stop") }
        }
        assertEquals(4, calls)
    }
}
