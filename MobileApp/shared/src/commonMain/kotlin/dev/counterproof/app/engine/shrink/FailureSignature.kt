package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.guards.GuardCheck
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.run.LaneRun
import dev.counterproof.app.engine.run.Partition
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.run.SplitDetector
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.VmState

/** What a reduction must keep failing (blueprint Section 4.4). */
sealed interface FailureSignature {
    /** Refute and Lineage: these two lanes still disagree. */
    data class PairSplit(val laneA: Int, val laneB: Int) : FailureSignature

    /** Arbitrate: the active lanes still fall into exactly this partition. */
    data class SamePartition(val partition: Partition) : FailureSignature

    /** Stress: the lane still exceeds its budget at the probe's own size. */
    data class OverBudget(val lane: Int) : FailureSignature

    /** Guards: the same guard still fails for the same lane. */
    data class GuardStill(val guard: Guard, val lane: Int) : FailureSignature

    /** The same lane still traps with the same kind. */
    data class SameTrap(val lane: Int, val kind: TrapKind) : FailureSignature

    companion object {
        /** The signature a committed split should be reduced under, or null when the outcome has no reducible split. */
        fun of(case: CompiledCase, outcome: RunOutcome): FailureSignature? = when (val split = outcome.split) {
            null, is Split.State -> null

            is Split.Output -> when (case.claim) {
                is Claim.Arbitrate -> SamePartition(split.partition)
                else -> split.partition.blocks.takeIf { it.size == 2 }?.let { PairSplit(it[0][0], it[1][0]) }
            }

            is Split.Cost -> OverBudget(split.lane)

            is Split.Guarded -> GuardStill(split.violation.guard, split.violation.lane)
        }
    }
}

/**
 * The shrinker's predicate `holds(probe)`: the probe is schema valid, the contract accepts it, and [signature] holds
 * under [RunConfig.Fuzz]. Only the lanes the signature names are run. Owns one [VmState] and [AtomStats] per lane and
 * for the contract, so it must not be shared between concurrent reductions.
 */
class FailurePredicate(
    private val case: CompiledCase,
    private val signature: FailureSignature,
    private val guardCheck: GuardCheck = GuardCheck.None,
) {
    private val contractState = VmState()
    private val contractStats = AtomStats(case.contract.atoms.size)
    private val laneStates = arrayOfNulls<VmState>(case.lanes.size)
    private val laneStats = arrayOfNulls<AtomStats>(case.lanes.size)
    private val guards by lazy(LazyThreadSafetyMode.NONE) { guardCheck.bind(case) }

    /** Number of predicate evaluations so far. */
    var evaluations: Int = 0
        private set

    fun holds(probe: Probe): Boolean {
        evaluations++
        if (!SchemaValidator.isValid(probe, case.schema)) return false
        if (case.contractRunner.run(probe, contractState, contractStats) !is ContractResult.Ok) return false
        return when (val s = signature) {
            is FailureSignature.PairSplit -> SplitDetector.pair(listOf(run(s.laneA, probe), run(s.laneB, probe)), s.laneA, s.laneB) != null

            is FailureSignature.SamePartition -> {
                val lanes = s.partition.lanes
                val runs = lanes.map { run(it, probe) }
                runs.none { it.trappedWith(TrapKind.ContractViolation) } && Partition.of(runs) == s.partition
            }

            is FailureSignature.OverBudget -> {
                val claim = case.claim
                val budget = if (claim is Claim.Stress) SplitDetector.budgetFor(claim, probe) else Long.MAX_VALUE
                SplitDetector.overBudget(run(s.lane, probe), budget)
            }

            is FailureSignature.GuardStill -> guards.check(s.guard, s.lane, probe) != null

            is FailureSignature.SameTrap -> run(s.lane, probe).trappedWith(s.kind)
        }
    }

    private fun run(lane: Int, probe: Probe): LaneRun {
        val compiled = case.lanes[lane]
        val state = laneStates[lane] ?: VmState().also { laneStates[lane] = it }
        val stats = laneStats[lane] ?: AtomStats(compiled.chunk.atoms.size).also { laneStats[lane] = it }
        return LaneRun.of(lane, compiled.vm.run(probe, RunConfig.Fuzz, state = state, atoms = stats), keepAtoms = false)
    }
}
