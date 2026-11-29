package dev.counterproof.app.engine.run

import dev.counterproof.app.engine.capsule.CapsuleLane
import dev.counterproof.app.engine.capsule.CapsuleOrigin
import dev.counterproof.app.engine.capsule.CapsuleSplitKind
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.capsule.LaneSeal
import dev.counterproof.app.engine.capsule.ProofCapsule
import dev.counterproof.app.engine.capsule.SplitSummary
import dev.counterproof.app.engine.capsule.VerifyOutcome
import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.distill.DistillCandidate
import dev.counterproof.app.engine.distill.DistillResult
import dev.counterproof.app.engine.distill.EmittedTest
import dev.counterproof.app.engine.distill.ExpectedOutcome
import dev.counterproof.app.engine.distill.KillMatrix
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.engine.distill.OpenClauseNote
import dev.counterproof.app.engine.distill.SetCoverDistiller
import dev.counterproof.app.engine.distill.TestSuiteSpec
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.fuzz.DifferentialFuzzer
import dev.counterproof.app.engine.fuzz.EquivalenceClass
import dev.counterproof.app.engine.fuzz.FuzzConfig
import dev.counterproof.app.engine.fuzz.FuzzEvent
import dev.counterproof.app.engine.fuzz.guards.GuardCheck
import dev.counterproof.app.engine.fuzz.guards.GuardChecker
import dev.counterproof.app.engine.fuzz.guards.GuardViolation
import dev.counterproof.app.engine.kite.CompileResult
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.ValidationResult
import dev.counterproof.app.engine.probe.brush.Brush
import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.probe.defaultProbe
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.proximity.GaugeReading
import dev.counterproof.app.engine.proximity.GaugeSession
import dev.counterproof.app.engine.proximity.ProximityEngine
import dev.counterproof.app.engine.shrink.FailurePredicate
import dev.counterproof.app.engine.shrink.FailureSignature
import dev.counterproof.app.engine.shrink.ShrinkBudget
import dev.counterproof.app.engine.shrink.ShrinkFrame
import dev.counterproof.app.engine.shrink.ShrinkPasses
import dev.counterproof.app.engine.shrink.Shrinker
import dev.counterproof.app.engine.slice.FirstDivergence
import dev.counterproof.app.engine.slice.ForkRequest
import dev.counterproof.app.engine.slice.ForkResult
import dev.counterproof.app.engine.slice.TraceAlignment
import dev.counterproof.app.engine.slice.WhatIfFork
import dev.counterproof.app.engine.tunnel.ComplexityGuard
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import dev.counterproof.app.engine.tunnel.RecipeExpander
import dev.counterproof.app.engine.tunnel.SizeSweep
import dev.counterproof.app.engine.tunnel.SweepPoint
import dev.counterproof.app.engine.vm.RecordLevel
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.VmState
import dev.counterproof.app.engine.vm.trace.ScrubLimits
import dev.counterproof.app.engine.vm.trace.TraceRecorder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * The only door into the engine (blueprint Section 4.3): ViewModels, probers and agent tools call these functions and
 * nothing below them.
 *
 * - [compile]: a [CaseSpec] into a [CompiledCase], or every diagnostic.
 * - [gauge]: the drag-time reading; reuses the session's VM states and atom stats, runs the lanes with
 *   [RunConfig.Gauge], never consults guards and never changes the session.
 * - [run]: a committed probe with full results; with a session, its outcomes join the coverage frontier.
 * - [reduce]: a cold flow of [ShrinkFrame]s shrinking a witness under a [FailureSignature].
 * - [record]: a probe recorded forensically for Trace Replay and the slicer; [fork] runs a what-if fork of it.
 * - [seal]: a splitting probe as a [ProofCapsule]; [verify] re-runs a capsule from its embedded sources.
 * - [fuzz]: a cold, deterministic flow of [FuzzEvent]s; [fuzzer] the resumable session behind it (Arbitrate rulings).
 * - [distill]: the kill matrix and greedy set cover over candidate probes; [testSuite] its `kotlin.test` source.
 * - [sweep]: a cold Wind Tunnel size sweep of one lane on one brush family; [checkComplexity] the complexity guard.
 *
 * [parallelism] is the worker count of the parallel engines (the fuzzer); [guardCheck] decides per-probe guards
 * ([GuardChecker] by default, whose complexity seam is the Wind Tunnel's [ComplexityGuard]).
 */
class BenchEngine(val parallelism: Int = 1, private val guardCheck: GuardCheck = GuardChecker()) {
    init {
        require(parallelism >= 1) { "parallelism must be at least 1" }
    }

    fun compile(spec: CaseSpec): CompileOutcome = CaseCompiler.compile(spec)

    /**
     * Compiles one Kite source on its own (the Foundry's `compile_kite`): the checked program and its chunk, or every
     * front-end diagnostic. Read-only; nothing runs.
     */
    fun compileKite(source: String): CompileResult = Kite.compile(source)

    /**
     * Compiles a Foundry draft (see [CaseCompiler.compileDraft]): an Arbitrate case with zero to seven `VARIANT` lanes.
     * [run] handles any lane count: with none it admits the probe and reports an empty, unanimous run with no split.
     */
    fun compileFoundryDraft(spec: CaseSpec): CompileOutcome = CaseCompiler.compileDraft(spec)

    companion object {
        /** The pass name of the single frame [reduce] emits for a probe that does not fail. */
        const val NOT_FAILING = "not-failing"

        /** Distill runs: standard fuel, nothing recorded or hashed. */
        val DISTILL_RUN = RunConfig(RunConfig.Standard.fuelLimit, trackAtoms = false, record = RecordLevel.None, hash = false)

        /** The default seed of Wind Tunnel sweeps and complexity guards. */
        const val SWEEP_SEED = ComplexityGuard.DEFAULT_SEED

        /** The default element count of a [selectHintBrush] preview. */
        const val HINT_BRUSH_SIZE = 8

        /** The default seed of a [selectHintBrush] preview. */
        const val HINT_SEED = 1L
    }

    /** A fresh session for [case]: preallocated VM state for the Gauge and an empty coverage frontier. */
    fun session(case: CompiledCase): GaugeSession = GaugeSession(case)

    /**
     * The Gauge reading for [probe]: schema and contract (100,000 fuel, see [admit]), then every lane with [config]
     * (default [RunConfig.Gauge]; the Bench halves its fuel on a slow device), all on the session's reusable state.
     * Read-only with respect to the session.
     */
    fun gauge(case: CompiledCase, probe: Probe, session: GaugeSession, config: RunConfig = RunConfig.Gauge): GaugeReading {
        require(session.case === case) { "The session belongs to case ${session.case.id}, not ${case.id}" }
        val contract = admit(case, probe, session.contractState, session.contractStats)
        if (contract is ContractResult.Violation) return ProximityEngine.invalid(case, contract)
        val runs = ArrayList<LaneRun>(case.lanes.size)
        for (lane in case.lanes) {
            val r = lane.vm.run(probe, config, state = session.laneStates[lane.index], atoms = session.laneStats[lane.index])
            runs += LaneRun.of(lane.index, r, keepAtoms = false)
        }
        val partition = Partition.of(runs)
        val split = SplitDetector.detect(case.claim, probe, runs, session.splitContext)
        return ProximityEngine.valid(case, probe, runs, session.laneStats.toList(), partition, split, session.frontier, session::isRevealed)
    }

    /**
     * Runs a committed probe: schema, contract, every lane with [config], the enabled per-probe guards, the partition,
     * the split and the reading. With a [session], the split context (active lanes, Lineage pair) comes from it and the
     * lanes' atom outcomes are added to its frontier after the reading is taken.
     */
    fun run(case: CompiledCase, probe: Probe, config: RunConfig = RunConfig.Standard, session: GaugeSession? = null): RunOutcome {
        val contract = admit(case, probe, VmState(), null)
        if (contract is ContractResult.Violation) {
            return RunOutcome(probe, contract, emptyList(), Partition.Empty, null, BehaviourSignature.pathSignature(emptyList()), ProximityEngine.invalid(case, contract))
        }
        val stats = ArrayList<AtomStats?>(case.lanes.size)
        val runs = case.lanes.map { lane ->
            val r = lane.vm.run(probe, config)
            stats += r.atomStats
            LaneRun.of(lane.index, r)
        }
        val partition = Partition.of(runs)
        val base = session?.splitContext ?: SplitContext.Default
        val context = base.copy(guardViolations = guardViolations(case, probe, base.activeLanes))
        val split = SplitDetector.detect(case.claim, probe, runs, context)
        val reading = ProximityEngine.valid(case, probe, runs, stats, partition, split, session?.frontier) { session?.isRevealed(it) ?: !case.lanes[it].sealed }
        val outcome = RunOutcome(probe, contract, runs, partition, split, BehaviourSignature.pathSignature(runs), reading)
        session?.commit(outcome)
        return outcome
    }

    /**
     * Reduces [witness] while [keep] still holds (schema valid, contract accepted, signature true under
     * [RunConfig.Fuzz]). Cold: each collection gets its own predicate state and runs the passes from the start.
     *
     * A [witness] that does not fail under [keep] is not reduced (a smaller probe that fails some other way is not a
     * reduction of it): the flow emits one done, non-minimal frame with pass [NOT_FAILING].
     */
    fun reduce(case: CompiledCase, witness: Probe, keep: FailureSignature, budget: ShrinkBudget = ShrinkBudget.Default): Flow<ShrinkFrame> = flow {
        val predicate = FailurePredicate(case, keep, guardCheck)
        if (!predicate.holds(witness)) {
            val size = ProbeSize.of(witness)
            emit(ShrinkFrame(witness, NOT_FAILING, 1, size, size, done = true, minimal = false))
            return@flow
        }
        emitAll(Shrinker(ShrinkPasses.default, case.schema, predicate::holds).reduce(witness, budget))
    }

    /**
     * [reduce] for a committed [outcome], keeping its own [FailureSignature]; null when the outcome has no split (or a
     * split no signature describes).
     */
    fun reduce(case: CompiledCase, outcome: RunOutcome, budget: ShrinkBudget = ShrinkBudget.Default): Flow<ShrinkFrame>? {
        val keep = FailureSignature.of(case, outcome) ?: return null
        return reduce(case, outcome.probe, keep, budget)
    }

    /**
     * Records [probe] on [lanes] (default: every lane) at `RecordLevel.Forensic`: keyframes for seeking, the dependence
     * graph and default slice, line heat, the aligned pairs, the first state divergence of the claim's pair and the
     * split. Each lane's result, fuel, steps and trace hash equal those of [run] with [RunConfig.Forensic] (same fuel
     * as [RunConfig.Standard]); recording only observes. A probe the contract rejects records no lane.
     *
     * [preferredPair] is the pair of lanes the caller is focused on (a Lineage session on pair `(S_i, S_i+1)`): when
     * both are recorded and aligned its first divergence is the one marked, and when it is one of a Lineage claim's
     * pairs the split is that pair's (as [SplitContext.lineagePair]). Null keeps the claim's own choice.
     */
    fun record(case: CompiledCase, probe: Probe, lanes: List<Int> = case.lanes.map { it.index }, preferredPair: Pair<Int, Int>? = null): RecordedRun {
        val contract = admit(case, probe, VmState(), null)
        if (contract is ContractResult.Violation) return RecordedRun(case, probe, contract, emptyList(), emptySet(), null, null)
        val base = lanes.distinct().map { index ->
            val lane = case.lanes[index]
            RecordedLane.of(index, TraceRecorder.record(lane.vm, probe, RunConfig.Forensic), case.spec.laneSources[index].lines().size)
        }
        val runs = base.map { it.run }
        val focusedPair = preferredPair?.let { p -> (case.claim as? Claim.Lineage)?.pairs?.indexOf(p)?.takeIf { it >= 0 } }
        val context = SplitContext.Default.copy(lineagePair = focusedPair, guardViolations = guardViolations(case, probe, null))
        val split = SplitDetector.detect(case.claim, probe, runs, context)
        val aligned = LinkedHashSet<Pair<Int, Int>>()
        val ordered = base.sortedBy { it.lane }
        for (i in ordered.indices) {
            for (j in i + 1 until ordered.size) {
                if (TraceAlignment.areAligned(ordered[i], ordered[j])) aligned += ordered[i].lane to ordered[j].lane
            }
        }
        val divergence = divergencePair(case.claim, base, aligned, preferredPair)?.let { (a, b) -> FirstDivergence.find(base.first { it.lane == a }, base.first { it.lane == b }) }
        // A trapped lane keeps its trapping step as the slice criterion; the others start from the divergence.
        val recorded = if (divergence == null) {
            base
        } else {
            base.map {
                when {
                    it.run.trapped -> it
                    it.lane == divergence.laneA -> it.withCriterion(divergence.stepA.toInt())
                    it.lane == divergence.laneB -> it.withCriterion(divergence.stepB.toInt())
                    else -> it
                }
            }
        }
        return RecordedRun(case, probe, contract, recorded, aligned, divergence, split)
    }

    /** A what-if fork of one lane of [recorded] (see [WhatIfFork]). */
    fun fork(recorded: RecordedRun, request: ForkRequest): ForkResult {
        val lane = recorded.lane(request.lane) ?: throw IllegalArgumentException("Lane ${request.lane} was not recorded")
        return WhatIfFork.run(recorded.case, recorded.probe, lane, request)
    }

    /**
     * The pair whose first divergence the Replay marks: Refute's Suspect and Reference; for Lineage and Arbitrate the
     * first aligned pair (claim order) whose outputs differ, else the first aligned pair. A usable [preferred] pair wins
     * over all of them. Both lanes must be recorded and aligned; Stress has no pair.
     */
    private fun divergencePair(claim: Claim, lanes: List<RecordedLane>, aligned: Set<Pair<Int, Int>>, preferred: Pair<Int, Int>? = null): Pair<Int, Int>? {
        val candidates: List<Pair<Int, Int>> = when (claim) {
            is Claim.Refute -> listOf(claim.suspect to claim.reference)
            is Claim.Lineage -> claim.pairs
            is Claim.Arbitrate -> claim.variants.flatMapIndexed { i, a -> claim.variants.drop(i + 1).map { b -> a to b } }
            is Claim.Stress -> emptyList()
        }
        fun usable(a: Int, b: Int) = a != b && (minOf(a, b) to maxOf(a, b)) in aligned && lanes.any { it.lane == a } && lanes.any { it.lane == b }
        if (preferred != null && claim !is Claim.Stress && usable(preferred.first, preferred.second)) return preferred
        val usable = candidates.filter { (a, b) -> usable(a, b) }
        fun run(lane: Int) = lanes.first { it.lane == lane }.run
        return usable.firstOrNull { (a, b) -> !BehaviourSignature.same(run(a), run(b)) } ?: usable.firstOrNull()
    }

    /**
     * Seals [probe] as a [ProofCapsule]: runs every lane with [RunConfig.Standard], records each lane's [LaneSeal]
     * (result or trap, steps, fuel, trace hash) and a [SplitSummary], and embeds the case's claim, schema, contract and
     * lane sources with `Kite.VM_VERSION`. An output split whose pair is aligned also records forensically to name the
     * first divergence (step, line, text); otherwise the summary lists each lane's output, the cost against the budget,
     * or the guard detail.
     *
     * With a Stress [recipe], the capsule stores the recipe instead of the data; the recipe must expand to [probe].
     *
     * @throws IllegalArgumentException when the contract rejects the probe, the lanes do not split, or [recipe] does not
     * expand to [probe].
     */
    fun seal(case: CompiledCase, probe: Probe, origin: CapsuleOrigin, note: String? = null, recipe: ProbeRecipe? = null): ProofCapsule {
        val sizeParam = sizeParamName(case)
        if (recipe != null) {
            require(expand(case, recipe) == probe) { "The recipe ${recipe.family}@${recipe.size} does not expand to the sealed probe" }
        }
        val outcome = run(case, probe, RunConfig.Standard)
        val contract = outcome.contract
        if (contract is ContractResult.Violation) throw IllegalArgumentException("The contract rejects the probe: ${contract.message}")
        val split = requireNotNull(outcome.split) { "The lanes do not split on this probe" }
        val expected = outcome.lanes.map { run ->
            val hash = checkNotNull(run.traceHash) { "Lane ${run.lane} ran without a trace hash" }
            LaneSeal(run.lane, run.result?.hex, run.trap?.kind, run.steps, run.fuel, hash.hi, hash.lo)
        }
        return ProofCapsule(
            vmVersion = Kite.VM_VERSION,
            caseId = case.id,
            title = case.manifest.title,
            claim = case.manifest.claim,
            schema = case.schema,
            contractSource = case.spec.contractSource,
            lanes = case.lanes.map { CapsuleLane(it.label, it.role, it.sealed, case.spec.laneSources[it.index]) },
            probe = if (recipe == null) probe else null,
            recipe = recipe,
            expected = expected,
            split = summarize(case, outcome, split),
            origin = origin,
            note = note,
            budget = case.manifest.budget,
            sizeParam = sizeParam,
            guards = case.guards,
            hashHint = case.manifest.hashHint,
        )
    }

    /** The probe [recipe] expands to on [case] (see [RecipeExpander]); null when it does not expand. */
    fun expand(case: CompiledCase, recipe: ProbeRecipe): Probe? = RecipeExpander.expand(recipe, case.schema, sizeParamName(case), case.manifest.hashHint)

    /** Re-runs [capsule] from its embedded sources on this device (see [CapsuleVerifier]). */
    fun verify(capsule: ProofCapsule): VerifyOutcome = CapsuleVerifier(this).verify(capsule)

    private fun sizeParamName(case: CompiledCase): String? = SizeSweep.sizeParamName(case)

    private fun summarize(case: CompiledCase, outcome: RunOutcome, split: Split): SplitSummary = when (split) {
        is Split.Output -> {
            val small = outcome.lanes.all { it.steps <= ScrubLimits.MAX_SCRUB_STEPS }
            val divergence = if (small) record(case, outcome.probe).firstDivergence else null
            if (divergence != null) {
                SplitSummary(CapsuleSplitKind.OUTPUT, listOf(divergence.laneA, divergence.laneB), divergence.stepA, divergence.line, divergence.what)
            } else {
                SplitSummary(
                    kind = CapsuleSplitKind.OUTPUT,
                    lanes = split.partition.blocks.mapNotNull { it.firstOrNull() },
                    text = outcome.lanes.joinToString(" · ") { "${case.lanes[it.lane].label} ${it.valueText}" },
                )
            }
        }

        is Split.State -> SplitSummary(CapsuleSplitKind.STATE, listOf(split.laneA, split.laneB), split.stepA, split.line, split.what)

        is Split.Cost -> SplitSummary(CapsuleSplitKind.COST, listOf(split.lane), text = "${case.lanes[split.lane].label} spent ${split.fuel} of ${split.budget}")

        is Split.Guarded -> SplitSummary(CapsuleSplitKind.GUARD, listOf(split.violation.lane), text = split.violation.detail)
    }

    /**
     * Admission only: the schema, then the contract (100,000 fuel), exactly as [run] admits [probe] before any lane runs.
     * Read-only; no lane runs and nothing is recorded. A schema violation names the schema parameter.
     */
    fun checkContract(case: CompiledCase, probe: Probe): ContractResult = admit(case, probe, VmState(), null)

    /** The probe a case opens with: the manifest's `initialProbe`, else every parameter at its schema default. */
    fun initialProbe(case: CompiledCase): Probe = case.manifest.initialProbe ?: case.schema.defaultProbe()

    /**
     * The brush the Hint popover offers for parameter [param] of [current]: every brush of [brushes] (featured first)
     * is previewed in memory with [size] elements and a fresh [rng] each, exactly as [applyBrush] would apply it. A
     * candidate is discarded when its probe is out of contract or splits (on the Gauge, or as a committed run with
     * guards), so a hint never hands over the answer; of the rest, the one with the highest Gauge closeness wins
     * (ties keep the featured order). Null when no brush qualifies.
     *
     * Read-only with respect to [session]: its frontier, reveals and context are never changed (its reusable VM state
     * is, so call it on the session's gauge dispatcher).
     */
    fun selectHintBrush(session: GaugeSession, current: Probe, param: Int, size: Int = HINT_BRUSH_SIZE, rng: () -> Rng = { Rng(HINT_SEED) }): HintBrush? {
        val case = session.case
        if (param !in case.schema.params.indices) return null
        var best: HintBrush? = null
        for (brush in brushes(case, param)) {
            val probe = applyBrush(case, current, param, brush.id, size, rng()) ?: continue
            val reading = gauge(case, probe, session)
            if (!reading.valid || reading.split) continue
            if (best != null && reading.proximity <= best.reading.proximity) continue
            if (run(case, probe, RunConfig.Standard).split != null) continue
            best = HintBrush(brush, probe, reading)
        }
        return best
    }

    /** The brushes offered for parameter [param]: the case's featured brushes first, then the rest in registry order. */
    fun brushes(case: CompiledCase, param: Int): List<Brush> = BrushRegistry.forType(case.schema.params[param].type, case.manifest.featuredBrushes)

    /**
     * Applies brush [brushId] to parameter [param] of [probe] with [size] elements (transforms ignore it) and [rng];
     * the result is repaired to the schema. Null when the brush is unknown or does not apply to the parameter.
     */
    fun applyBrush(case: CompiledCase, probe: Probe, param: Int, brushId: String, size: Int, rng: Rng): Probe? {
        val brush = BrushRegistry.byId(brushId) ?: return null
        if (!brush.appliesTo(case.schema.params[param].type)) return null
        return brush.applyToProbe(probe, param, case.schema, size, rng, case.manifest.hashHint)
    }

    /**
     * A cold, deterministic fuzzing flow over [case] (blueprint Section 4.3): each collection runs a fresh
     * [DifferentialFuzzer] with this engine's [parallelism] until it finishes. The event list for a seed is the same
     * for every worker count.
     */
    fun fuzz(case: CompiledCase, config: FuzzConfig): Flow<FuzzEvent> = flow { emitAll(fuzzer(case, config).events()) }

    /** A resumable fuzzing session (pause by cancelling its flow, rule with `applyStrike` / `setStatus`, resume). */
    fun fuzzer(case: CompiledCase, config: FuzzConfig): DifferentialFuzzer = DifferentialFuzzer(case, config, parallelism, guardCheck)

    /**
     * Distills [candidates] (see [SetCoverDistiller.candidates]): drops duplicates and those the schema or contract
     * rejects, runs each survivor once on every lane of [lanes] (and [accepted]) with [DISTILL_RUN], builds the
     * [KillMatrix] against the [accepted] behaviour with a Kill obligation per lane of [killLanes], and runs the greedy
     * set cover.
     */
    fun distill(
        case: CompiledCase,
        candidates: List<DistillCandidate>,
        accepted: Int = SetCoverDistiller.acceptedLane(case.claim),
        killLanes: List<Int> = SetCoverDistiller.killLanes(case.claim),
        lanes: List<Int> = case.claim.lanes,
    ): DistillResult {
        val contractState = VmState()
        val laneStates = arrayOfNulls<VmState>(case.lanes.size)
        val kept = ArrayList<DistillCandidate>()
        val seen = HashSet<Probe>() // membership only
        val runs = ArrayList<List<LaneRun>>()
        val ordered = (lanes + accepted).distinct().sorted()
        for (candidate in candidates) {
            if (!seen.add(candidate.probe)) continue
            if (admit(case, candidate.probe, contractState, null) !is ContractResult.Ok) continue
            kept += candidate
            runs += ordered.map { lane ->
                val state = laneStates[lane] ?: VmState().also { laneStates[lane] = it }
                LaneRun.of(lane, case.lanes[lane].vm.run(candidate.probe, DISTILL_RUN, state = state))
            }
        }
        val matrix = KillMatrix.build(kept.map { it.probe }, runs, accepted, killLanes, ordered)
        return DistillResult(kept, runs, accepted, matrix, SetCoverDistiller().distill(matrix))
    }

    /**
     * The `kotlin.test` source of a distilled suite: one test per chosen candidate asserting the accepted lane's
     * behaviour (named by the candidate's note), then one `OPEN CLAUSE` comment per class of [openClauses] whose status
     * is [ClassStatus.OpenClause], showing each block's outcome on its representative.
     */
    fun testSuite(
        case: CompiledCase,
        result: DistillResult,
        openClauses: List<EquivalenceClass> = emptyList(),
        seed: Long? = null,
        discriminatingProbes: Long = result.candidates.size.toLong(),
    ): String {
        val tests = result.set.tests.map { t ->
            val run = checkNotNull(result.acceptedRun(t)) { "The accepted lane did not run on candidate $t" }
            EmittedTest(result.candidates[t].note, result.candidates[t].probe, ExpectedOutcome.of(run))
        }
        val state = VmState()
        val notes = openClauses.filter { it.status == ClassStatus.OpenClause }.map { cls ->
            OpenClauseNote(
                cls.representative,
                cls.partition.blocks.map { block -> ExpectedOutcome.of(LaneRun.of(block[0], case.lanes[block[0]].vm.run(cls.representative, DISTILL_RUN, state = state))) },
            )
        }
        val paramTypes = case.lanes[result.accepted].chunk.function(CaseCompiler.SOLVE)?.paramTypes.orEmpty()
        return KotlinTestEmitter.emit(TestSuiteSpec(case.id, case.manifest.title, paramTypes, tests, notes, discriminatingProbes, seed))
    }

    /**
     * A cold Wind Tunnel sweep of [lane] on brush [family] over [sizes] (default: doublings from 16 up to the schema
     * maximum of the size parameter, at most 12), one [SweepPoint] per size the contract accepts (see [SizeSweep]).
     * Checks for cancellation before every run.
     */
    fun sweep(case: CompiledCase, lane: Int, family: String, sizes: List<Int> = SizeSweep.defaultSizes(case), seed: Long = SWEEP_SEED): Flow<SweepPoint> {
        require(lane in case.lanes.indices) { "No lane $lane in case ${case.id}" }
        return SizeSweep.sweep(case, lane, family, sizes, seed)
    }

    /**
     * The `ComplexityBounded` [guard] judged for [lane] (see [ComplexityGuard]): a violation carrying the recipe of the
     * witness size, or null. Runs to completion on the calling thread; [checkCancel] is called before every lane run.
     */
    fun checkComplexity(case: CompiledCase, guard: Guard.ComplexityBounded, lane: Int, seed: Long = SWEEP_SEED, checkCancel: () -> Unit = {}): GuardViolation? = ComplexityGuard.check(case, guard, lane, seed, checkCancel)

    /** The per-probe guards (all but complexity) checked on every claim lane still active. */
    private fun guardViolations(case: CompiledCase, probe: Probe, active: Set<Int>?): List<GuardViolation> {
        if (case.guards.isEmpty()) return emptyList()
        val bound = guardCheck.bind(case)
        val out = ArrayList<GuardViolation>()
        for (guard in case.guards) {
            if (guard is Guard.ComplexityBounded) continue
            for (lane in case.claim.lanes) {
                if (active != null && lane !in active) continue
                bound.check(guard, lane, probe)?.let { out += it }
            }
        }
        return out
    }

    /**
     * Schema, then contract. A schema-valid probe is judged by the contract alone. A schema-invalid probe whose values
     * still marshal into the contract's parameters (a bound or length broken, not a type) runs the contract too, so the
     * Gauge can name the failing rule and its distance; if the contract accepts it, the schema reason is reported.
     */
    private fun admit(case: CompiledCase, probe: Probe, state: VmState, stats: AtomStats?): ContractResult {
        val schema = SchemaValidator.validate(probe, case.schema)
        if (schema is ValidationResult.Valid) return case.contractRunner.run(probe, state, stats)
        val invalid = schema as ValidationResult.Invalid
        if (!marshals(probe, case.schema)) return schemaViolation(invalid)
        return case.contractRunner.run(probe, state, stats) as? ContractResult.Violation ?: schemaViolation(invalid)
    }

    private fun schemaViolation(v: ValidationResult.Invalid): ContractResult.Violation = ContractResult.Violation(
        siteId = -1,
        line = null,
        message = if (v.paramName.isEmpty()) v.reason else "${v.paramName}: ${v.reason}",
        distance = 1L,
        fuel = 0L,
        atomStats = null,
        kind = TrapKind.ContractViolation,
    )

    /** Whether every value has the shape the VM marshals for its schema parameter (graph endpoints in range). */
    private fun marshals(probe: Probe, schema: InputSchema): Boolean {
        if (probe.values.size != schema.params.size) return false
        return probe.values.zip(schema.params).all { (v, p) ->
            when (p.type) {
                is ParamType.IntP -> v is ProbeValue.IntV
                is ParamType.LongP -> v is ProbeValue.LongV || v is ProbeValue.IntV
                ParamType.BoolP -> v is ProbeValue.BoolV
                is ParamType.StrP -> v is ProbeValue.StrV
                is ParamType.IntArrP -> v is ProbeValue.IntArrV
                is ParamType.LongArrP -> v is ProbeValue.LongArrV
                is ParamType.IntervalsP -> v is ProbeValue.IntervalsV
                is ParamType.TreeP -> v is ProbeValue.TreeV
                is ParamType.GraphP -> v is ProbeValue.GraphV && v.n >= 0 && v.edges.all { it.u in 0 until v.n && it.v in 0 until v.n }
            }
        }
    }
}
