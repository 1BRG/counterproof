package dev.counterproof.app.engine.run

import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.guards.GuardCheck
import dev.counterproof.app.engine.fuzz.guards.GuardViolation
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
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.VmState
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
 *
 * The remaining facade functions arrive with the engines they front, with these signatures:
 * `fuzz(case, config: FuzzConfig): Flow<FuzzEvent>` (Epic 8),
 * `sweep(case, lane, family, sizes, seed): Flow<SweepPoint>` (Epic 9), `seal(case, probe, origin): ProofCapsule` and
 * `verify(capsule): VerifyOutcome` (Epic 7).
 *
 * [parallelism] is the worker count of the parallel engines (the fuzzer); [guardCheck] decides per-probe guards.
 */
class BenchEngine(val parallelism: Int = 1, private val guardCheck: GuardCheck = GuardCheck.None) {
    init {
        require(parallelism >= 1) { "parallelism must be at least 1" }
    }

    fun compile(spec: CaseSpec): CompileOutcome = CaseCompiler.compile(spec)

    companion object {
        /** The pass name of the single frame [reduce] emits for a probe that does not fail. */
        const val NOT_FAILING = "not-failing"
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
     */
    fun record(case: CompiledCase, probe: Probe, lanes: List<Int> = case.lanes.map { it.index }): RecordedRun {
        val contract = admit(case, probe, VmState(), null)
        if (contract is ContractResult.Violation) return RecordedRun(case, probe, contract, emptyList(), emptySet(), null, null)
        val base = lanes.distinct().map { index ->
            val lane = case.lanes[index]
            RecordedLane.of(index, TraceRecorder.record(lane.vm, probe, RunConfig.Forensic), case.spec.laneSources[index].lines().size)
        }
        val runs = base.map { it.run }
        val context = SplitContext.Default.copy(guardViolations = guardViolations(case, probe, null))
        val split = SplitDetector.detect(case.claim, probe, runs, context)
        val aligned = LinkedHashSet<Pair<Int, Int>>()
        val ordered = base.sortedBy { it.lane }
        for (i in ordered.indices) {
            for (j in i + 1 until ordered.size) {
                if (TraceAlignment.areAligned(ordered[i], ordered[j])) aligned += ordered[i].lane to ordered[j].lane
            }
        }
        val divergence = divergencePair(case.claim, base, aligned)?.let { (a, b) -> FirstDivergence.find(base.first { it.lane == a }, base.first { it.lane == b }) }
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
     * first aligned pair (claim order) whose outputs differ, else the first aligned pair. Both lanes must be recorded and
     * aligned; Stress has no pair.
     */
    private fun divergencePair(claim: Claim, lanes: List<RecordedLane>, aligned: Set<Pair<Int, Int>>): Pair<Int, Int>? {
        val candidates: List<Pair<Int, Int>> = when (claim) {
            is Claim.Refute -> listOf(claim.suspect to claim.reference)
            is Claim.Lineage -> claim.pairs
            is Claim.Arbitrate -> claim.variants.flatMapIndexed { i, a -> claim.variants.drop(i + 1).map { b -> a to b } }
            is Claim.Stress -> emptyList()
        }
        val usable = candidates.filter { (a, b) -> (minOf(a, b) to maxOf(a, b)) in aligned && lanes.any { it.lane == a } && lanes.any { it.lane == b } }
        fun run(lane: Int) = lanes.first { it.lane == lane }.run
        return usable.firstOrNull { (a, b) -> !BehaviourSignature.same(run(a), run(b)) } ?: usable.firstOrNull()
    }

    /** The empty probe a case opens with: every parameter at its schema default. */
    fun initialProbe(case: CompiledCase): Probe = case.schema.defaultProbe()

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

    /** The per-probe guards (all but complexity) checked on every claim lane still active. */
    private fun guardViolations(case: CompiledCase, probe: Probe, active: Set<Int>?): List<GuardViolation> {
        if (case.guards.isEmpty()) return emptyList()
        val out = ArrayList<GuardViolation>()
        for (guard in case.guards) {
            if (guard is Guard.ComplexityBounded) continue
            for (lane in case.claim.lanes) {
                if (active != null && lane !in active) continue
                guardCheck.check(case, guard, lane, probe)?.let { out += it }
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
