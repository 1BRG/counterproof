package dev.counterproof.app.corpus

import dev.counterproof.app.engine.capsule.CapsuleOrigin
import dev.counterproof.app.engine.capsule.CapsuleSplitKind
import dev.counterproof.app.engine.capsule.ProofCapsule
import dev.counterproof.app.engine.capsule.VerifyOutcome
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.fuzz.DifferentialFuzzer
import dev.counterproof.app.engine.fuzz.FuzzConfig
import dev.counterproof.app.engine.fuzz.FuzzEvent
import dev.counterproof.app.engine.fuzz.guards.GuardChecker
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.brush.ThueMorseBrush
import dev.counterproof.app.engine.probe.extremeProbes
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.engine.run.BehaviourSignature
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.run.SplitContext
import dev.counterproof.app.engine.run.SplitDetector
import dev.counterproof.app.engine.shrink.FailureSignature
import dev.counterproof.app.engine.tunnel.BudgetChecker
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.engine.tunnel.SizeSweep
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.minutes

/**
 * Every bundled case compiles, its schema extremes are calibrated against the contract, its stored witnesses split,
 * its raw witness reduces to exactly its reference witness, and its runs hash deterministically (blueprint Section 5.3:
 * this test is the authority if a corpus row and the code disagree).
 *
 * Arbitrate cases (A01-A07) have no raw witness: their reference witness is already 1-minimal for its partition, their
 * `truthCorrect` lanes agree with each other and keep every per-probe guard, and the real fuzzer separates every other
 * lane from them or flags it with a guard (except the three quadratic sorts of `sort-variants`, whose fault only the
 * `ComplexityBounded` guard's Wind Tunnel sweep exposes).
 *
 * Stress cases (S01-S06) have no witness data: their reference recipe expands to a probe that breaks the budget and
 * is the smallest failing size of its family's sweep, and their best-case families stay within the budget.
 *
 * Lineage cases (L01-L04) have one pair witness per adjacent revision pair: `pairWitnesses[i]` separates revisions
 * `(i, i + 1)` under both Standard and Fuzz fuel, and every pair witness seals and verifies. Their desktop seals are
 * of `pairWitnesses[0]` (they have no reference witness).
 */
class CorpusIntegrityTest {
    private val engine = CaseFixtures.engine

    private suspend fun corpus(): List<Pair<CaseSpec, CompiledCase>> = CaseFixtures.loadCorpus().map { it to CaseFixtures.compile(it) }

    private suspend fun refute(): List<Pair<CaseSpec, CompiledCase>> = corpus().filter { it.first.manifest.claim == ClaimKind.REFUTE }

    private suspend fun arbitrate(): List<Pair<CaseSpec, CompiledCase>> = corpus().filter { it.first.manifest.claim == ClaimKind.ARBITRATE }

    private suspend fun stress(): List<Pair<CaseSpec, CompiledCase>> = corpus().filter { it.first.manifest.claim == ClaimKind.STRESS }

    private suspend fun lineage(): List<Pair<CaseSpec, CompiledCase>> = corpus().filter { it.first.manifest.claim == ClaimKind.LINEAGE }

    /** The probe a case's desktop seals are made from: its reference witness, else (Lineage) its first pair witness. */
    private fun sealedWitness(spec: CaseSpec): Probe? = spec.manifest.referenceWitness ?: spec.manifest.pairWitnesses.firstOrNull()

    private fun truthLanes(spec: CaseSpec): Set<Int> = spec.manifest.lanes.indices.filter { spec.manifest.lanes[it].truthCorrect == true }.toSet()

    private fun fuzzer(case: CompiledCase, lanes: Set<Int>, maxEpochs: Int): DifferentialFuzzer = engine.fuzzer(case, FuzzConfig(seed = FUZZ_SEED, activeLanes = lanes, guards = case.guards, batchSize = 64, batchesPerEpoch = 4, maxEpochs = maxEpochs))

    private companion object {
        const val FUZZ_SEED = 7L
        const val SORT_VARIANTS = "sort-variants"
        const val MAX_EXPOSE_EPOCHS = 12
        const val STRESS_SEED = 42L

        /**
         * S01-S06: the family each reference recipe uses (its worst case), and the families that must stay within the
         * budget at every size of the sweep (the best cases; `string-build` has none, every long input is quadratic).
         */
        val STRESS_FAMILIES: Map<String, Pair<String, List<String>>> = mapOf(
            "quicksort-first-pivot" to ("sorted-up" to listOf("random", "distinct", "dup-pairs")),
            "ancestor-walk" to ("bamboo" to listOf("balanced", "star", "random-recursive")),
            "tree-height-recursive" to ("bamboo" to listOf("balanced", "star", "random-recursive", "caterpillar", "broom")),
            "range-sum-recompute" to ("nested" to listOf("point", "disjoint", "touching", "chain-overlap")),
            "string-build" to ("alternating" to emptyList()),
            "distinct-nested-scan" to ("distinct" to listOf("all-equal", "two-values")),
        )
    }

    @Test
    fun indexListsEachBundledCaseOnceAndIdsMatchFolders() = runTest {
        val ids = CaseFixtures.corpusIds()
        assertEquals(7, CaseFixtures.corpusVersion())
        assertEquals(42, ids.size)
        assertEquals(ids.distinct(), ids, "duplicate ids in index.json")
        assertEquals(
            listOf(
                // The showcase: the first seven puzzles the Docket lists.
                "first-occurrence", "interval-cover-longest", "two-bin-greedy", "anagrams", "quicksort-first-pivot", "bipartite-from-zero", "tree-height-recursive",
                "max-zero-seed", "mean-empty", "second-largest-equal", "window-last", "midpoint-overflow", "sum-int", // R01-R06
                "fraction-compare", "distance-abs", "floor-midpoint", "longest-run", "distinct-sorted", // R07-R11
                "two-sum-self", "coins-greedy", "activities-by-start", "knapsack-density", // R13-R16
                "connected-by-degree", "tree-by-edge-count", "bfs-on-weights", // R17, R18, R20
                "hash-overflow-64", "hash-small-mod", // R21, R22
                "merge-intervals", "kth-smallest", "min-coins", "lower-bound", "sort-variants", "dedup-keep-order", // A01-A03, A05-A07
                "count-components", // A08
                "ancestor-walk", "range-sum-recompute", "string-build", "distinct-nested-scan", // S02, S04-S06
                "lineage-merge-intervals", "lineage-first-bad", "lineage-max-subarray", "lineage-is-tree", // L01-L04
            ),
            ids,
        )
        for (id in ids) assertEquals(id, CaseFixtures.loadSpec(id).manifest.id, "case.json id of folder $id")
    }

    @Test
    fun everyCaseCompilesWithAResolvedClaim() = runTest {
        for ((spec, case) in corpus()) {
            assertEquals(spec.manifest.lanes.size, case.lanes.size)
            if (spec.manifest.claim == ClaimKind.ARBITRATE) {
                val claim = assertIs<Claim.Arbitrate>(case.claim, spec.id)
                assertEquals(spec.manifest.lanes.indices.toList(), claim.variants, spec.id)
                for (lane in spec.manifest.lanes) {
                    assertEquals(LaneRole.VARIANT, lane.role, "${spec.id} ${lane.label}")
                    assertFalse(lane.sealed, "${spec.id} ${lane.label}: Arbitrate lanes are open")
                    assertNotNull(lane.truthCorrect, "${spec.id} ${lane.label}: bundled Arbitrate lanes carry truthCorrect")
                }
                assertTrue(truthLanes(spec).isNotEmpty(), "${spec.id}: at least one correct lane")
                assertTrue(truthLanes(spec).size < spec.manifest.lanes.size, "${spec.id}: at least one wrong lane")
                assertEquals(spec.manifest.guards, case.guards, spec.id)
                assertNull(spec.manifest.rawWitness, "${spec.id}: Arbitrate cases ship only a reference witness")
                continue
            }
            if (spec.manifest.claim == ClaimKind.STRESS) {
                val claim = assertIs<Claim.Stress>(case.claim, spec.id)
                assertEquals(listOf(0), claim.stressed, "${spec.id}: one stressed lane")
                val budget = assertNotNull(spec.manifest.budget, spec.id)
                assertEquals(budget, claim.budget)
                assertEquals(spec.manifest.sizeParam, budget.sizeParam, spec.id)
                assertEquals(budget.sizeParam, case.schema.params[claim.sizeParam].name, spec.id)
                assertNull(spec.manifest.referenceWitness, "${spec.id}: a Stress witness is a recipe, not data")
                assertNull(spec.manifest.rawWitness, spec.id)
                val recipe = assertNotNull(spec.manifest.referenceRecipe, "${spec.id}: referenceRecipe missing")
                assertEquals(SizeSweep.defaults(case), recipe.defaults, "${spec.id}: the recipe uses the sweep defaults")
                assertEquals(STRESS_SEED, recipe.seed, spec.id)
                continue
            }
            if (spec.manifest.claim == ClaimKind.LINEAGE) {
                val claim = assertIs<Claim.Lineage>(case.claim, spec.id)
                assertEquals(spec.manifest.lanes.indices.toList(), claim.revisions, spec.id)
                for (lane in spec.manifest.lanes) {
                    assertEquals(LaneRole.REVISION, lane.role, "${spec.id} ${lane.label}")
                    assertFalse(lane.sealed, "${spec.id} ${lane.label}: Lineage revisions are open")
                }
                assertEquals(spec.manifest.lanes.size - 1, spec.manifest.pairWitnesses.size, "${spec.id}: one pair witness per adjacent pair")
                assertNull(spec.manifest.rawWitness, spec.id)
                assertNull(spec.manifest.referenceWitness, "${spec.id}: Lineage witnesses are pair witnesses")
                continue
            }
            assertTrue(spec.manifest.pairWitnesses.isEmpty(), "${spec.id}: pair witnesses are for Lineage cases only")
            val claim = assertIs<Claim.Refute>(case.claim, spec.id)
            assertEquals(0, claim.suspect, spec.id)
            assertEquals(1, claim.reference, spec.id)
            assertTrue(case.lanes[claim.reference].sealed, "${spec.id}: the Reference is sealed")
            assertNotNull(case.lanes[claim.suspect].target, "${spec.id}: the Suspect carries a //@target")
        }
    }

    /** Section 3.1 rule 6: each schema extreme is either accepted or rejected by a named `require`. */
    @Test
    fun schemaExtremesAreAcceptedOrRejectedByANamedRule() = runTest {
        for ((spec, case) in corpus()) {
            for (probe in case.schema.extremeProbes()) {
                assertTrue(SchemaValidator.isValid(probe, case.schema), "${spec.id}: extreme $probe must be schema valid")
                when (val r = case.contractRunner.run(probe)) {
                    is ContractResult.Ok -> Unit
                    is ContractResult.Violation -> assertTrue(r.isNamedRule, "${spec.id}: extreme $probe rejected by an unnamed rule (${r.kind}: ${r.message})")
                }
            }
        }
    }

    @Test
    fun storedWitnessesAreValidAndSplit() = runTest {
        for ((spec, case) in refute()) {
            for ((label, witness) in listOf("rawWitness" to spec.manifest.rawWitness, "referenceWitness" to spec.manifest.referenceWitness)) {
                val probe = witness ?: fail("${spec.id}: $label missing")
                val outcome = engine.run(case, probe)
                assertTrue(outcome.valid, "${spec.id}: $label is out of contract: ${outcome.contract}")
                val split = assertIs<Split.Output>(outcome.split, "${spec.id}: $label does not split (${outcome.lanes.map { it.valueText }})")
                assertEquals(2, split.partition.blocks.size, spec.id)
                assertEquals(1f, outcome.reading.proximity, "${spec.id}: $label proximity")
                assertEquals(TargetKind.Authored, outcome.reading.targetKind, spec.id)
                val gauged = engine.gauge(case, probe, engine.session(case))
                assertTrue(gauged.split, "${spec.id}: $label splits on the Gauge too")
            }
        }
    }

    @Test
    fun rawWitnessReducesToTheReferenceWitness() = runTest {
        for ((spec, case) in refute()) {
            if (spec.id in CaseFixtures.BUDGET_CAPPED) continue // hashOverflowWitnessesAreThueMorsePairs
            val raw = spec.manifest.rawWitness!!
            val expected = spec.manifest.referenceWitness!!
            val keep = FailureSignature.of(case, engine.run(case, raw)) ?: fail("${spec.id}: no failure signature")
            assertEquals(FailureSignature.PairSplit(0, 1), keep, spec.id)
            val frames = engine.reduce(case, raw, keep).toList()
            val last = frames.last()
            assertTrue(last.done, spec.id)
            assertTrue(last.minimal, "${spec.id}: reduction hit the evaluation budget")
            assertEquals(expected, last.probe, "${spec.id}: reduced ${ProbeSize.of(raw)} to ${last.probe}")
            var size = ProbeSize.of(raw)
            for (frame in frames.dropLast(1)) {
                assertTrue(ProbeSize.of(frame.probe) < size, "${spec.id}: ${frame.pass} did not shrink")
                size = ProbeSize.of(frame.probe)
            }
        }
    }

    @Test
    fun referenceWitnessRunsHashDeterministically() = runTest {
        for ((spec, case) in corpus()) {
            val probe: Probe = sealedWitness(spec) ?: assertNotNull(engine.expand(case, spec.manifest.referenceRecipe!!), "${spec.id}: the recipe expands")
            val a = engine.run(case, probe, RunConfig.Standard)
            val b = engine.run(CaseFixtures.compile(spec), probe, RunConfig.Standard)
            assertEquals(a.lanes.size, b.lanes.size)
            for (i in a.lanes.indices) {
                val ha = assertNotNull(a.lanes[i].traceHash, "${spec.id}: lane $i hash")
                assertEquals(ha, b.lanes[i].traceHash, "${spec.id}: lane $i hash differs between compilations")
                assertEquals(a.lanes[i].result, b.lanes[i].result)
            }
            assertEquals(a.pathSignature, b.pathSignature, spec.id)
            assertNotNull(spec.manifest.referenceSeals[ProofCapsule.PLATFORM_DESKTOP], "${spec.id}: no desktop-jvm seals (run GoldenHashWriter)")
            for ((platform, seals) in spec.manifest.referenceSeals) {
                for (seal in seals) {
                    val run = a.lanes[seal.lane]
                    assertEquals(seal.fuel, run.fuel, "${spec.id} $platform lane ${seal.lane} fuel")
                    assertEquals(seal.steps, run.steps, "${spec.id} $platform lane ${seal.lane} steps")
                    assertEquals(seal.hashHi, run.traceHash!!.hi, "${spec.id} $platform lane ${seal.lane} hash")
                    assertEquals(seal.hashLo, run.traceHash!!.lo, "${spec.id} $platform lane ${seal.lane} hash")
                }
            }
        }
    }

    /** A01-A08: the reference witness splits the lanes, keeps the truth lanes together and is 1-minimal for its partition. */
    @Test
    fun arbitrateReferenceWitnessesSplitAndAreMinimal() = runTest(timeout = 5.minutes) {
        val cases = arbitrate()
        assertEquals(8, cases.size)
        for ((spec, case) in cases) {
            val probe = spec.manifest.referenceWitness ?: fail("${spec.id}: referenceWitness missing")
            val outcome = engine.run(case, probe)
            assertTrue(outcome.valid, "${spec.id}: out of contract: ${outcome.contract}")
            val split = assertIs<Split.Output>(outcome.split, "${spec.id}: does not split (${outcome.lanes.map { it.valueText }})")
            assertTrue(split.partition.blocks.size >= 2, spec.id)
            val truth = truthLanes(spec)
            assertEquals(1, split.partition.blocks.count { b -> b.any { it in truth } }, "${spec.id}: the truth lanes agree on ${split.partition}")
            assertTrue(engine.gauge(case, probe, engine.session(case)).split, "${spec.id}: splits on the Gauge too")

            val keep = assertIs<FailureSignature.SamePartition>(FailureSignature.of(case, outcome), spec.id)
            assertEquals(split.partition, keep.partition)
            val last = engine.reduce(case, probe, keep).toList().last()
            assertTrue(last.done && last.minimal, "${spec.id}: reduction did not certify the witness")
            assertEquals(probe, last.probe, "${spec.id}: the reference witness reduces further")
        }
    }

    /** A01-A08: the correct lanes never disagree under the real fuzzer and keep every per-probe guard on its probes. */
    @Test
    fun arbitrateTruthLanesAgreeAndKeepTheirGuards() = runTest(timeout = 5.minutes) {
        for ((spec, case) in arbitrate()) {
            val truth = truthLanes(spec)
            if (truth.size >= 2) {
                val events = engine.fuzz(case, FuzzConfig(seed = FUZZ_SEED, activeLanes = truth, guards = case.guards, batchSize = 64, batchesPerEpoch = 4, maxEpochs = 4)).toList()
                assertTrue(events.none { it is FuzzEvent.ClassFound }, "${spec.id}: the truth lanes ${truth.sorted()} disagree: ${events.filterIsInstance<FuzzEvent.ClassFound>().map { it.cls.representative }}")
                assertTrue(events.none { it is FuzzEvent.GuardBroken }, "${spec.id}: the truth lanes break a guard together")
            }
            // Fuzz every lane, so the queue also holds probes that cover the wrong lanes' paths.
            val all = fuzzer(case, spec.manifest.lanes.indices.toSet(), maxEpochs = 3)
            repeat(3) { all.runEpoch() }
            // Plus brushed probes: a branch-poor lane (merge sort) keeps the coverage queue short.
            val brushed = case.schema.params.indices.flatMap { param ->
                (spec.manifest.featuredBrushes + "random").flatMap { brush ->
                    listOf(1, 3, 8).mapNotNull { n -> engine.applyBrush(case, engine.initialProbe(case), param, brush, n, Rng(FUZZ_SEED + n)) }
                }
            }
            val probes = (all.queue().map { it.probe } + all.classes.map { it.representative } + brushed + listOfNotNull(spec.manifest.referenceWitness))
                .distinct()
                .filter { engine.run(case, it, RunConfig.Fuzz).valid }
            assertTrue(probes.size >= 10, "${spec.id}: only ${probes.size} probes")
            val guards = case.guards.filter { it !is Guard.ComplexityBounded }
            val check = GuardChecker().bind(case)
            for (probe in probes) {
                val runs = engine.run(case, probe, RunConfig.Fuzz)
                val truthOutputs = runs.lanes.filter { it.lane in truth }.map { it.valueText }.distinct()
                assertEquals(1, truthOutputs.size, "${spec.id}: truth lanes disagree on $probe: $truthOutputs")
                for (guard in guards) {
                    for (lane in truth) assertNull(check.check(guard, lane, probe), "${spec.id}: truth lane $lane violates $guard on $probe")
                }
            }
        }
    }

    /**
     * A01-A08: the real fuzzer separates every lane with `truthCorrect = false` from the truth lanes, or flags its block
     * with a per-probe guard. The insertion, bubble and first-pivot quick sorts of `sort-variants` return correct
     * output; only the complexity guard exposes them (see [sortVariantsComplexityGuardStrikesTheThreeQuadraticSorts]),
     * so here they must agree with merge sort.
     */
    @Test
    fun theFuzzerExposesEveryWrongArbitrateLane() = runTest(timeout = 10.minutes) {
        for ((spec, case) in arbitrate()) {
            val truth = truthLanes(spec)
            val lanes = spec.manifest.lanes.indices.toSet()
            val complexityOnly = if (spec.id == SORT_VARIANTS) setOf(1, 2, 3) else emptySet()
            val wrong = lanes - truth - complexityOnly
            val fuzzer = fuzzer(case, lanes, maxEpochs = MAX_EXPOSE_EPOCHS)
            val exposed = HashSet<Int>()
            var epochs = 0
            while (!exposed.containsAll(wrong) && fuzzer.finished == null) {
                fuzzer.runEpoch()
                epochs++
                for (cls in fuzzer.classes) {
                    val truthBlock = cls.partition.blocks.indexOfFirst { b -> b.any { it in truth } }
                    for ((i, block) in cls.partition.blocks.withIndex()) {
                        if (i != truthBlock || cls.flagsOf(i).isNotEmpty()) exposed += block.filter { it !in truth }
                    }
                }
            }
            assertTrue(exposed.containsAll(wrong), "${spec.id}: lanes ${(wrong - exposed).sorted()} not exposed after $epochs epochs")
            assertTrue(exposed.none { it in complexityOnly }, "${spec.id}: a complexity-only lane split: ${exposed.intersect(complexityOnly)}")
        }
    }

    /**
     * A06: the `ComplexityBounded(n log n)` guard, swept by the Wind Tunnel, strikes exactly the three quadratic sorts
     * the fuzzer cannot expose (their output is right) and keeps both merge sorts.
     */
    @Test
    fun sortVariantsComplexityGuardStrikesTheThreeQuadraticSorts() = runTest(timeout = 2.minutes) {
        val (spec, case) = arbitrate().first { it.first.id == SORT_VARIANTS }
        val guard = case.guards.filterIsInstance<Guard.ComplexityBounded>().single()
        assertEquals(ComplexityClass.N_LOG_N, guard.bound)
        val struck = case.lanes.indices.filter { engine.checkComplexity(case, guard, it) != null }.toSet()
        assertEquals(setOf(1, 2, 3), struck)
        assertTrue(truthLanes(spec).none { it in struck }, "the truth lane keeps the guard")
    }

    /**
     * S01-S06: each reference recipe expands to a probe whose Standard run breaks the budget (a `Split.Cost`): over the
     * budget well inside Standard fuel, or (S03) a StackOverflow. It is the smallest failing size of its family's
     * sweep, that sweep fits n^2 confidently (S03: n, truncated by the trap), and the recipe seals and verifies.
     */
    @Test
    fun stressReferenceRecipesBreakTheirBudgetsAndSealCleanly() = runTest(timeout = 5.minutes) {
        val cases = stress()
        assertEquals(STRESS_FAMILIES.keys, cases.map { it.first.id }.toSet())
        for ((spec, case) in cases) {
            val recipe = spec.manifest.referenceRecipe!!
            val budget = spec.manifest.budget!!
            assertEquals(STRESS_FAMILIES.getValue(spec.id).first, recipe.family, spec.id)
            val probe = assertNotNull(engine.expand(case, recipe), spec.id)
            assertEquals(recipe.size, ProbeSize.elementsOf(probe.values[0]), spec.id)
            val outcome = engine.run(case, probe, RunConfig.Standard)
            assertTrue(outcome.valid, "${spec.id}: out of contract: ${outcome.contract}")
            val split = assertIs<Split.Cost>(outcome.split, "${spec.id}: no cost split (${outcome.lanes.map { it.fuel to it.trap }})")
            assertEquals(budget.at(recipe.size), split.budget, spec.id)
            val run = outcome.lanes.single()
            if (spec.id == "tree-height-recursive") {
                assertEquals(TrapKind.StackOverflow, run.trap?.kind, spec.id)
                assertEquals(2048, recipe.size)
            } else {
                assertNull(run.trap, "${spec.id}: ${run.trap}")
                assertTrue(run.fuel > budget.at(recipe.size), "${spec.id}: ${run.fuel} within ${budget.at(recipe.size)}")
                assertTrue(run.fuel < RunConfig.Standard.fuelLimit, "${spec.id}: ${run.fuel} must stay inside Standard fuel")
            }

            val sweep = engine.sweep(case, 0, recipe.family, seed = recipe.seed).toList()
            val verdict = BudgetChecker.check(budget, sweep, recipe.family, recipe.seed, SizeSweep.defaults(case))
            assertEquals(recipe, verdict.witnessRecipe, "${spec.id}: the reference recipe is the smallest failing size: ${sweep.map { it.n to it.fuel }}")
            val fit = assertNotNull(verdict.fit, spec.id)
            if (spec.id == "tree-height-recursive") {
                assertEquals(ComplexityClass.N, fit.best)
                assertTrue(fit.truncated)
                assertTrue(sweep.dropLast(1).none { BudgetChecker.breaks(budget, it) }, "bamboo stays linear through 1024")
            } else {
                assertEquals(ComplexityClass.N_SQUARED, fit.best, "${spec.id}: ${sweep.map { it.n to it.fuel }}")
                assertTrue(fit.confident, "${spec.id}: runner-up ${fit.runnerUp}")
                assertTrue(verdict.classExceeded, spec.id)
            }

            val capsule = engine.seal(case, probe, CapsuleOrigin(ProofCapsule.PLATFORM_DESKTOP, "test", 0L), recipe = recipe)
            assertEquals(recipe, capsule.recipe)
            assertNull(capsule.probe, "${spec.id}: a Stress capsule stores the recipe")
            assertEquals(CapsuleSplitKind.COST, capsule.split.kind)
            assertIs<VerifyOutcome.Verified>(engine.verify(capsule), spec.id)
            assertEquals(spec.manifest.referenceSeals[ProofCapsule.PLATFORM_DESKTOP], capsule.expected, spec.id)
        }
    }

    /** S01-S06: the best-case families stay within the budget at every size of their sweep. */
    @Test
    fun stressBestCaseFamiliesStayWithinBudget() = runTest(timeout = 5.minutes) {
        for ((spec, case) in stress()) {
            val budget = spec.manifest.budget!!
            for (family in STRESS_FAMILIES.getValue(spec.id).second) {
                val sweep = engine.sweep(case, 0, family, seed = STRESS_SEED).toList()
                assertEquals(SizeSweep.defaultSizes(case), sweep.map { it.n }, "${spec.id} $family: every size runs")
                val verdict = BudgetChecker.check(budget, sweep, family, STRESS_SEED, SizeSweep.defaults(case))
                assertFalse(verdict.failed, "${spec.id} $family breaks the budget at ${verdict.overBudgetAtN}: ${sweep.map { it.n to it.fuel }}")
                assertFalse(verdict.classExceeded, "${spec.id} $family: ${verdict.fit}")
            }
        }
    }

    /**
     * R21: the raw witness is exactly what the `thue-morse` brush puts on the Bench (2,048 characters each), and the
     * reference is the shortest Thue-Morse collision for base 131: `t(10)`, 1,024 characters, because
     * `v2(131 - 1) + sum over i in 1..9 of (v2(131^2 - 1) + i - 1) = 1 + 63 = 64` while `t(9)` reaches only 53 bits.
     */
    @Test
    fun hashOverflowWitnessesAreThueMorsePairs() = runTest {
        val spec = CaseFixtures.loadSpec(CaseFixtures.HASH_OVERFLOW_ID)
        val case = CaseFixtures.compile(spec)
        val brushed = engine.applyBrush(case, engine.initialProbe(case), 0, "thue-morse", 8, Rng(42L))
        assertEquals(spec.manifest.rawWitness, brushed, "the raw witness is the brush pair")
        fun pair(k: Int) = Probe(ProbeValue.StrV(ThueMorseBrush.sequence(k, 'a', 'b')), ProbeValue.StrV(ThueMorseBrush.sequence(k, 'b', 'a')))
        assertEquals(pair(11), spec.manifest.rawWitness)
        assertEquals(pair(10), spec.manifest.referenceWitness)

        fun hash64(s: String): Long = s.fold(0L) { h, c -> h * 131L + c.code.toLong() }
        for (k in 10..11) {
            val (s, t) = pair(k).values.map { (it as ProbeValue.StrV).value }
            assertEquals(hash64(s), hash64(t), "t($k) collides in 64 bits")
            assertNotNull(engine.run(case, pair(k)).split, "t($k) splits")
        }
        val (s9, t9) = pair(9).values.map { (it as ProbeValue.StrV).value }
        assertTrue(hash64(s9) != hash64(t9), "t(9) does not collide")
        assertNull(engine.run(case, pair(9)).split, "so t(9) does not split")
    }

    /** R22: the stored pair is the `collision-pair` brush output for seed 42 (8 letters each). */
    @Test
    fun smallModulusWitnessIsTheCollisionPairBrushOutput() = runTest {
        val spec = CaseFixtures.loadSpec("hash-small-mod")
        val case = CaseFixtures.compile(spec)
        val brushed = engine.applyBrush(case, engine.initialProbe(case), 0, "collision-pair", 8, Rng(42L))
        assertEquals(spec.manifest.rawWitness, brushed)
        assertEquals(spec.manifest.referenceWitness, brushed, "already 1-minimal: no pass breaks the pair and keeps the collision")
        val (s, t) = brushed!!.values.map { (it as ProbeValue.StrV).value }
        assertEquals(8, s.length)
        assertFalse(s == t)
    }

    /**
     * L01-L04: `pairWitnesses[i]` is schema valid, passes the contract and separates revisions `(i, i + 1)` under both
     * Standard and Fuzz fuel; with `lineagePair = i` the split detector reports exactly that pair. L02's first pair is
     * `bad = n = 10`: S1's search starts with `hi = n - 1`, so it never returns version n.
     */
    @Test
    fun lineagePairWitnessesSeparateTheirAdjacentPair() = runTest(timeout = 5.minutes) {
        val cases = lineage()
        assertEquals(listOf("lineage-merge-intervals", "lineage-first-bad", "lineage-max-subarray", "lineage-is-tree"), cases.map { it.first.id })
        for ((spec, case) in cases) {
            val claim = assertIs<Claim.Lineage>(case.claim)
            assertEquals(claim.pairs.size, spec.manifest.pairWitnesses.size, spec.id)
            for ((i, witness) in spec.manifest.pairWitnesses.withIndex()) {
                assertTrue(SchemaValidator.isValid(witness, case.schema), "${spec.id} pair $i: schema")
                assertIs<ContractResult.Ok>(case.contractRunner.run(witness), "${spec.id} pair $i: contract")
                val (a, b) = claim.pairs[i]
                assertEquals(i to i + 1, a to b)
                for (config in listOf(RunConfig.Standard, RunConfig.Fuzz)) {
                    val outcome = engine.run(case, witness, config)
                    assertTrue(outcome.valid, "${spec.id} pair $i")
                    assertNotNull(SplitDetector.pair(outcome.lanes, a, b), "${spec.id} pair $i does not separate ($a, $b): ${outcome.lanes.map { it.valueText }}")
                    val chosen = SplitDetector.detect(case.claim, witness, outcome.lanes, SplitContext(lineagePair = i))
                    assertEquals(setOf(a, b), assertIs<Split.Output>(chosen, spec.id).partition.lanes.toSet(), spec.id)
                }
            }
        }
        val (firstBadSpec, firstBad) = cases.first { it.first.id == "lineage-first-bad" }
        for (config in listOf(RunConfig.Standard, RunConfig.Fuzz)) {
            val runs = engine.run(firstBad, firstBadSpec.manifest.pairWitnesses[0], config).lanes
            assertEquals(listOf("9", "10", "10"), runs.map { it.valueText }, "S1's hi = n - 1 never tries version n")
        }
        val overflow = engine.run(firstBad, firstBadSpec.manifest.pairWitnesses[1]).lanes
        assertEquals("2147483647", overflow[2].valueText, "S3's safe midpoint finds the last version")
        assertFalse(BehaviourSignature.same(overflow[1], overflow[2]), "S2's (lo + hi) / 2 overflows")
    }

    /**
     * L01-L04: every pair witness seals into a capsule that verifies here (commonTest runs on the JVM and on the Android
     * host); the first pair's seals are the stored desktop reference seals.
     */
    @Test
    fun lineagePairWitnessesSealAndVerify() = runTest(timeout = 5.minutes) {
        val origin = CapsuleOrigin(ProofCapsule.PLATFORM_DESKTOP, "test", 0L)
        for ((spec, case) in lineage()) {
            for ((i, witness) in spec.manifest.pairWitnesses.withIndex()) {
                val capsule = engine.seal(case, witness, origin)
                assertEquals(CapsuleSplitKind.OUTPUT, capsule.split.kind, spec.id)
                assertEquals(spec.manifest.lanes.size, capsule.expected.size)
                assertIs<VerifyOutcome.Verified>(engine.verify(capsule), "${spec.id} pair $i")
                if (i == 0) assertEquals(spec.manifest.referenceSeals[ProofCapsule.PLATFORM_DESKTOP], capsule.expected, spec.id)
            }
        }
    }

    /**
     * R17-R20 and A08: the featured graph brushes land on the faults at the blueprint sizes: `two-components` (4 nodes)
     * on R17 and A08, `triangle-plus-isolated` (4 nodes) on R18 and R19, `heavy-direct-edge` (3 nodes) on R20. The stored
     * reference witnesses are blueprint 5.3's minimal witnesses as the shrinker canonicalises them.
     */
    @Test
    fun featuredGraphBrushesExposeTheGraphFaults() = runTest {
        val expected = mapOf(
            "connected-by-degree" to ("two-components" to 4),
            "tree-by-edge-count" to ("triangle-plus-isolated" to 4),
            "bipartite-from-zero" to ("triangle-plus-isolated" to 4),
            "bfs-on-weights" to ("heavy-direct-edge" to 3),
            "count-components" to ("two-components" to 4),
        )
        for ((id, brushAndSize) in expected) {
            val (brush, n) = brushAndSize
            val spec = CaseFixtures.loadSpec(id)
            val case = CaseFixtures.compile(spec)
            // Featured slot 0 is a clean setup (never the answer), but the fault brush stays one tap away.
            assertTrue(engine.brushes(case, 0).any { it.id == brush }, "$id offers $brush")
            val probe = assertNotNull(engine.applyBrush(case, engine.initialProbe(case), 0, brush, n, Rng(FUZZ_SEED)), "$id $brush")
            val outcome = engine.run(case, probe)
            assertTrue(outcome.valid, "$id $brush: ${outcome.contract}")
            assertNotNull(outcome.split, "$id: $brush at n = $n does not split (${outcome.lanes.map { it.valueText }})")
        }
        suspend fun edges(id: String) = (CaseFixtures.loadSpec(id).manifest.referenceWitness!!.values[0] as ProbeValue.GraphV).edges.map { it.u to it.v }
        assertEquals(listOf(0 to 1, 2 to 3), edges("connected-by-degree"))
        assertEquals(listOf(0 to 1, 1 to 2, 0 to 2), edges("tree-by-edge-count"))
        assertEquals(listOf(1 to 2, 2 to 3, 1 to 3), edges("bipartite-from-zero"))
        assertEquals(listOf(0 to 2, 0 to 1, 1 to 2), edges("bfs-on-weights"))
        assertEquals(listOf(0 to 1, 2 to 3), edges("count-components"))
    }
}
