package dev.counterproof.app.engine.run

import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.fuzz.guards.GuardViolation
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.vm.TrapKind

/**
 * The session state a split depends on beyond the runs themselves.
 *
 * - [activeLanes]: Arbitrate lanes not yet struck (null = every variant).
 * - [lineagePair]: index of the Lineage pair `(S_i, S_i+1)` being worked on (null = the first pair that separates).
 * - [guardViolations]: per-probe guard violations already found for this probe (see `GuardCheck`).
 */
data class SplitContext(
    val activeLanes: Set<Int>? = null,
    val lineagePair: Int? = null,
    val guardViolations: List<GuardViolation> = emptyList(),
) {
    companion object {
        val Default = SplitContext()
    }
}

/**
 * Decides whether a probe's lane runs form a split (blueprint Section 4.3):
 *
 * | Claim     | A split exists when                                                                          |
 * | --------- | -------------------------------------------------------------------------------------------- |
 * | Refute    | Suspect and Reference fall into two blocks                                                   |
 * | Arbitrate | the partition restricted to the active lanes is not unanimous                                |
 * | Stress    | `fuel > budget(n)`, or the lane trapped with `OutOfFuel` / `StackOverflow`                   |
 * | Lineage   | the current pair `(S_i, S_i+1)` falls into two blocks                                        |
 * | any       | an enabled guard is violated                                                                 |
 *
 * Behaviour is compared with [BehaviourSignature.same], which confirms equal keys byte by byte, so hash collisions
 * cannot hide or invent a split. A lane that trapped with `ContractViolation` (its own `require` rejected the input)
 * never takes part in a split: that is the input's fault, not a difference in behaviour.
 */
object SplitDetector {
    fun detect(claim: Claim, probe: Probe, runs: List<LaneRun>, context: SplitContext = SplitContext.Default): Split? {
        val output = when (claim) {
            is Claim.Refute -> pair(runs, claim.suspect, claim.reference)

            is Claim.Arbitrate -> {
                val active = context.activeLanes ?: claim.variants.toSet()
                val lanes = claim.variants.filter { it in active && !excluded(runs, it) }
                val p = Partition.of(runs, lanes.toSet())
                if (p.blocks.size >= 2) Split.Output(p) else null
            }

            is Claim.Stress -> cost(claim, probe, runs)

            is Claim.Lineage -> {
                val pairs = claim.pairs
                val chosen = context.lineagePair
                if (chosen != null) {
                    pairs.getOrNull(chosen)?.let { (a, b) -> pair(runs, a, b) }
                } else {
                    pairs.firstNotNullOfOrNull { (a, b) -> pair(runs, a, b) }
                }
            }
        }
        return output ?: context.guardViolations.firstOrNull()?.let { Split.Guarded(it) }
    }

    /** The budget a Stress claim allows for [probe] (by the element count of its size parameter). */
    fun budgetFor(claim: Claim.Stress, probe: Probe): Long {
        val n = probe.values.getOrNull(claim.sizeParam)?.let { ProbeSize.elementsOf(it) } ?: 0
        return claim.budget.at(n)
    }

    /** Whether one Stress lane run is over budget or trapped with a cost trap. */
    fun overBudget(run: LaneRun, budget: Long): Boolean = run.trappedWith(TrapKind.OutOfFuel) || run.trappedWith(TrapKind.StackOverflow) || run.fuel > budget

    /** Lanes [a] and [b] fall into two blocks (neither trapped with `ContractViolation`). */
    fun pair(runs: List<LaneRun>, a: Int, b: Int): Split.Output? {
        if (excluded(runs, a) || excluded(runs, b)) return null
        val p = Partition.of(runs, setOf(a, b))
        return if (p.blocks.size == 2) Split.Output(p) else null
    }

    private fun cost(claim: Claim.Stress, probe: Probe, runs: List<LaneRun>): Split.Cost? {
        val budget = budgetFor(claim, probe)
        for (lane in claim.stressed) {
            val run = runs.firstOrNull { it.lane == lane } ?: continue
            if (overBudget(run, budget)) return Split.Cost(lane, run.fuel, budget)
        }
        return null
    }

    /** A lane that did not run, or trapped with `ContractViolation`, takes no part in a split. */
    private fun excluded(runs: List<LaneRun>, lane: Int): Boolean = runs.firstOrNull { it.lane == lane }?.trappedWith(TrapKind.ContractViolation) ?: true
}
