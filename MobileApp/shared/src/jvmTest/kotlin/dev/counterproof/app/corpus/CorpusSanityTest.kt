package dev.counterproof.app.corpus

import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.shrink.FailureSignature
import dev.counterproof.app.engine.tunnel.BudgetChecker
import dev.counterproof.app.engine.tunnel.SizeSweep
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * Gameplay sanity of the whole bundled corpus: what a player meets before solving anything must not already be the
 * answer, the hint must never hand it over, every bundled proof must still split, the Stress puzzles' first preset must
 * stay within budget, the two signature puzzles must not fall to random input, and the closeness bar must not read
 * "almost there" for random input on the Frontier-gauged cases.
 */
class CorpusSanityTest {
    private val engine = CaseFixtures.engine

    private suspend fun corpus(): List<Pair<CaseSpec, CompiledCase>> = CaseFixtures.loadCorpus().map { it to CaseFixtures.compile(it) }

    private companion object {
        const val CORPUS_SIZE = 42
        val HINT_SEEDS = 1L..10L

        /** The Stress puzzles whose fault only shows on one input shape. */
        val SHAPE_DEPENDENT_STRESS = listOf("quicksort-first-pivot", "ancestor-walk", "tree-height-recursive", "range-sum-recompute", "distinct-nested-scan")

        /**
         * The signature puzzles and the most of their random input that may split. The largest-first greedy of
         * `two-bin-greedy` is wrong on roughly a third of random inputs of 5 or more jobs (never below 5), so its
         * ceiling is looser by design.
         */
        val SIGNATURE_PUZZLES = mapOf("two-bin-greedy" to 0.20, "interval-cover-longest" to 0.10)
        const val RANDOM_SEEDS = 60
        const val CLOSENESS_SEEDS = 120
        const val MIN_CLOSENESS_SAMPLES = 8

        /** Cases gauged by coverage (no authored target) whose random-input closeness must stay honest. */
        val FRONTIER_CASES = listOf("anagrams", "merge-intervals", "lower-bound", "sort-variants", "dedup-keep-order", "count-components", "lineage-is-tree")
        const val MAX_MEDIAN_RANDOM_CLOSENESS = 0.80f
    }

    private fun describe(outcome: RunOutcome): String = "${outcome.contract} ${outcome.lanes.map { it.valueText }}"

    /** The brush size the Bench uses: the value's own size, at least 8, within the builder. */
    private fun brushSize(case: CompiledCase, probe: Probe, param: Int): Int {
        val target = maxOf(ProbeSize.elementsOf(probe.values[param]), BenchEngine.HINT_BRUSH_SIZE)
        return case.schema.params[param].builderMax?.let { minOf(target, it) } ?: target
    }

    @Test
    fun corpusHas42Cases() = runTest {
        assertEquals(CORPUS_SIZE, CaseFixtures.corpusIds().size)
    }

    /** 1. The probe each case opens with is valid and does not split: nothing is solved before the first move. */
    @Test
    fun noCaseOpensPreSolvedOrOutOfContract() = runTest(timeout = 5.minutes) {
        for ((spec, case) in corpus()) {
            val probe = engine.initialProbe(case)
            val outcome = engine.run(case, probe, RunConfig.Standard)
            assertTrue(outcome.valid, "${spec.id}: the initial probe $probe is out of contract: ${outcome.contract}")
            assertNull(outcome.split, "${spec.id}: the initial probe $probe already splits: ${describe(outcome)}")
            val reading = engine.gauge(case, probe, engine.session(case))
            assertTrue(reading.valid && !reading.split, "${spec.id}: the initial Gauge reading is solved or invalid: $reading")
        }
    }

    /** Every featured brush id exists and applies to one of the case's parameters (no silent typo drops it). */
    @Test
    fun everyFeaturedBrushExistsAndApplies() = runTest {
        for ((spec, case) in corpus()) {
            for (id in spec.manifest.featuredBrushes) {
                val brush = assertNotNull(BrushRegistry.byId(id), "${spec.id}: unknown featured brush $id")
                assertTrue(case.schema.params.any { brush.appliesTo(it.type) }, "${spec.id}: featured brush $id applies to no parameter")
            }
        }
    }

    /** 2. The Hint's one-tap brush is never the answer, and choosing it leaves the session's frontier untouched. */
    @Test
    fun hintBrushesNeverSpoilThePuzzle() = runTest(timeout = 10.minutes) {
        for ((spec, case) in corpus()) {
            val start = engine.initialProbe(case)
            for (param in case.schema.params.indices) {
                for (seed in HINT_SEEDS) {
                    val session = engine.session(case)
                    val choice = engine.selectHintBrush(session, start, param, brushSize(case, start, param)) { Rng(seed) } ?: continue
                    assertEquals(0, session.frontier.covered, "${spec.id}: choosing a hint brush changed the frontier")
                    val outcome = engine.run(case, choice.probe, RunConfig.Standard)
                    assertTrue(outcome.valid, "${spec.id} ${choice.brush.id} (seed $seed): the hint probe is out of contract")
                    assertNull(outcome.split, "${spec.id} ${choice.brush.id} (seed $seed): the hint probe ${choice.probe} splits: ${describe(outcome)}")
                }
            }
        }
    }

    /** 3. Every bundled witness, pair witness and reference recipe is valid and splits. */
    @Test
    fun everyBundledProofIsValidAndSplits() = runTest(timeout = 5.minutes) {
        for ((spec, case) in corpus()) {
            val m = spec.manifest
            val probes = buildList {
                m.rawWitness?.let { add("rawWitness" to it) }
                m.referenceWitness?.let { add("referenceWitness" to it) }
                m.pairWitnesses.forEachIndexed { i, p -> add("pairWitnesses[$i]" to p) }
                m.referenceRecipe?.let { add("referenceRecipe" to assertNotNull(engine.expand(case, it), "${spec.id}: the recipe does not expand")) }
            }
            assertTrue(probes.isNotEmpty(), "${spec.id}: no bundled proof")
            for ((label, probe) in probes) {
                val outcome = engine.run(case, probe, RunConfig.Standard)
                assertTrue(outcome.valid, "${spec.id}: $label is out of contract: ${outcome.contract}")
                assertNotNull(outcome.split, "${spec.id}: $label does not split: ${describe(outcome)}")
            }
        }
    }

    /** 4. A shape-dependent Stress puzzle's first featured preset stays within budget, as a sweep and on the Bench. */
    @Test
    fun stressFirstFeaturedPresetDoesNotSplit() = runTest(timeout = 5.minutes) {
        val cases = corpus().filter { it.first.id in SHAPE_DEPENDENT_STRESS }
        assertEquals(SHAPE_DEPENDENT_STRESS.toSet(), cases.map { it.first.id }.toSet())
        for ((spec, case) in cases) {
            val family = spec.manifest.featuredBrushes.first()
            val budget = assertNotNull(spec.manifest.budget, spec.id)
            val sweep = engine.sweep(case, 0, family).toList()
            val verdict = BudgetChecker.check(budget, sweep, family, BenchEngine.SWEEP_SEED, SizeSweep.defaults(case))
            assertFalse(verdict.failed, "${spec.id}: featured[0] $family breaks the budget at ${verdict.overBudgetAtN}: ${sweep.map { it.n to it.fuel }}")
            val start = engine.initialProbe(case)
            for (seed in HINT_SEEDS) {
                val probe = assertNotNull(engine.applyBrush(case, start, 0, family, brushSize(case, start, 0), Rng(seed)), "${spec.id} $family")
                assertNull(engine.run(case, probe, RunConfig.Standard).split, "${spec.id}: featured[0] $family splits on the Bench (seed $seed)")
            }
        }
    }

    /** 5. The signature puzzles do not fall to random input, and their raw witness shrinks to the reference cleanly. */
    @Test
    fun signaturePuzzlesResistRandomInputAndShrinkCleanly() = runTest(timeout = 5.minutes) {
        for ((id, maxRate) in SIGNATURE_PUZZLES) {
            val spec = CaseFixtures.loadSpec(id)
            val case = CaseFixtures.compile(spec)
            val start = engine.initialProbe(case)
            val builderMax = case.schema.params[0].builderMax ?: BenchEngine.HINT_BRUSH_SIZE
            var valid = 0
            var solved = 0
            for (n in 1..builderMax) {
                for (seed in 1..RANDOM_SEEDS) {
                    val probe = engine.applyBrush(case, start, 0, "random", n, Rng(seed * 1_000L + n)) ?: continue
                    val outcome = engine.run(case, probe, RunConfig.Standard)
                    if (!outcome.valid) continue
                    valid++
                    if (outcome.split != null) solved++
                }
            }
            assertTrue(valid >= builderMax * RANDOM_SEEDS / 2, "$id: only $valid random probes are valid")
            val rate = solved.toDouble() / valid
            assertTrue(rate < maxRate, "$id: random input solves $solved of $valid ($rate)")

            val raw = assertNotNull(spec.manifest.rawWitness, id)
            val keep = assertNotNull(FailureSignature.of(case, engine.run(case, raw)), "$id: the raw witness does not fail")
            val last = engine.reduce(case, raw, keep).toList().last()
            assertTrue(last.done && last.minimal, "$id: the reduction did not finish minimal")
            assertEquals(spec.manifest.referenceWitness, last.probe, "$id: the raw witness shrinks to ${last.probe}")
        }
    }

    /** 6. On coverage-gauged cases, random input reads well short of "almost there". */
    @Test
    fun randomInputClosenessStaysHonestOnFrontierCases() = runTest(timeout = 5.minutes) {
        for (id in FRONTIER_CASES) {
            val spec = CaseFixtures.loadSpec(id)
            val case = CaseFixtures.compile(spec)
            val start = engine.initialProbe(case)
            val readings = ArrayList<Float>()
            for (seed in 1..CLOSENESS_SEEDS) {
                var probe = start
                for (param in case.schema.params.indices) {
                    val brush = BrushRegistry.byId("random")!!
                    if (!brush.appliesTo(case.schema.params[param].type)) continue
                    val n = 1 + seed % (case.schema.params[param].builderMax ?: BenchEngine.HINT_BRUSH_SIZE)
                    probe = engine.applyBrush(case, probe, param, "random", n, Rng(seed.toLong() * 31 + param)) ?: probe
                }
                val reading = engine.gauge(case, probe, engine.session(case))
                if (reading.valid && !reading.split) readings += reading.proximity
            }
            assertTrue(readings.size >= MIN_CLOSENESS_SAMPLES, "$id: only ${readings.size} random probes are valid and unsolved")
            val median = readings.sorted()[readings.size / 2]
            assertTrue(median < MAX_MEDIAN_RANDOM_CLOSENESS, "$id: median random closeness $median (of ${readings.size})")
        }
    }
}
