package dev.counterproof.app.engine.proximity

import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.LaneRun
import dev.counterproof.app.engine.run.Partition
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.run.SplitContext
import dev.counterproof.app.engine.run.SplitDetector
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.VmState

/**
 * The reusable state of one Bench session on one case: a preallocated [VmState] and [AtomStats] for the contract and
 * for every lane (reset in place by each run, so a Gauge frame allocates no VM memory), the [frontier] of atom outcomes
 * the session's committed probes produced, which sealed lanes were revealed, and the Arbitrate / Lineage context.
 *
 * Not thread-safe: confine a session to the gauge dispatcher.
 */
class GaugeSession(val case: CompiledCase) {
    internal val contractState = VmState()
    internal val contractStats = AtomStats(case.contract.atoms.size)
    internal val laneStates = Array(case.lanes.size) { VmState() }
    internal val laneStats = Array(case.lanes.size) { AtomStats(case.lanes[it].chunk.atoms.size) }

    val frontier = CoverageFrontier(case.lanes.map { it.chunk.atoms.size })

    private val revealed = BooleanArray(case.lanes.size)

    /** Arbitrate lanes still standing (null = all). */
    var activeLanes: Set<Int>? = null

    /** The Lineage pair being separated (null = any). */
    var lineagePair: Int? = null

    /** Spends a Reveal on a sealed lane: its gate texts become visible. */
    fun reveal(lane: Int) {
        revealed[lane] = true
    }

    fun isRevealed(lane: Int): Boolean = !case.lanes[lane].sealed || revealed[lane]

    val splitContext: SplitContext get() = SplitContext(activeLanes, lineagePair)

    /** Adds a committed probe's atom outcomes to the frontier; returns the coverage gain. */
    fun commit(outcome: RunOutcome): Int = if (outcome.valid) frontier.absorb(outcome.lanes) else 0
}

/**
 * Turns lane runs into a [GaugeReading] (blueprint Section 4.1). Targets, in order of precedence:
 *
 * 1. **Contract** for an invalid probe: the failed rule's satisfying chains, read with [DistanceMode.Last].
 * 2. **Budget** for a Stress claim: `min(1, fuel / budget(n))` of the costliest stressed lane.
 * 3. **Authored** when any lane has a `//@target`: the best chain over every such lane.
 * 4. **Frontier** otherwise: the uncovered `(lane, atom, outcome)` with the highest chain proximity.
 *
 * Proximity is the maximum over the target's alternative chains; it is exactly 1.0 when the probe splits and capped
 * at 0.99 otherwise.
 */
object ProximityEngine {
    /** The best chain of a target on one run: its proximity and progress, or null when there are no chains. */
    data class Aim(val proximity: Double, val progress: ChainProgress)

    fun best(chains: List<GateChain>, stats: AtomStats, mode: DistanceMode, magnitude: Long): Aim? {
        var best: Aim? = null
        for (chain in chains) {
            val p = chain.progress(stats, mode)
            val prox = Normalizer.chainProximity(p, magnitude)
            if (best == null || prox > best.proximity) best = Aim(prox, p)
        }
        return best
    }

    /** The reading of a probe the schema or contract rejected. */
    fun invalid(case: CompiledCase, violation: ContractResult.Violation): GaugeReading {
        val chains = case.contractChains[violation.siteId]
        val stats = violation.atomStats
        val aim = if (chains != null && stats != null) best(chains, stats, DistanceMode.Last, case.magnitude) else null
        return GaugeReading(
            valid = false,
            proximity = cap(aim?.proximity ?: 0.0, split = false),
            gateIndex = aim?.progress?.index ?: 0,
            gateCount = aim?.progress?.chain?.size ?: 1,
            gateText = violation.message,
            gateLane = null,
            gateLine = violation.line,
            targetKind = TargetKind.Contract,
            split = false,
            outputs = emptyList(),
        )
    }

    /**
     * The reading of a valid probe. [stats] holds each lane's atom stats by lane index (null when not tracked);
     * [frontier] is the session's coverage (null = nothing covered yet).
     */
    fun valid(
        case: CompiledCase,
        probe: Probe,
        runs: List<LaneRun>,
        stats: List<AtomStats?>,
        partition: Partition,
        split: Split?,
        frontier: CoverageFrontier?,
        isRevealed: (Int) -> Boolean,
    ): GaugeReading {
        val isSplit = split != null
        val outputs = runs.map { OutputPreview(it.lane, it.valueText, it.trapped, partition.blockOf(it.lane)) }
        val claim = case.claim
        if (claim is Claim.Stress) return budgetReading(claim, probe, runs, isSplit, outputs)

        var kind = TargetKind.Authored
        var bestLane = -1
        var bestAim: Aim? = null
        for (lane in case.lanes) {
            val target = lane.target ?: continue
            val s = stats.getOrNull(lane.index) ?: continue
            val aim = best(target.chains, s, DistanceMode.Minimum, case.magnitude) ?: continue
            if (bestAim == null || aim.proximity > bestAim.proximity) {
                bestAim = aim
                bestLane = lane.index
            }
        }
        if (case.lanes.none { it.target != null }) {
            kind = TargetKind.Frontier
            for (lane in case.lanes) {
                val s = stats.getOrNull(lane.index) ?: continue
                for (slot in 0 until lane.chunk.atoms.size * 2) {
                    val atom = slot / 2
                    val outcome = slot % 2 == 1
                    if (frontier != null && frontier.isCovered(lane.index, atom, outcome)) continue
                    val aim = best(lane.outcomeChains[slot], s, DistanceMode.Minimum, case.magnitude) ?: continue
                    if (bestAim == null || aim.proximity > bestAim.proximity) {
                        bestAim = aim
                        bestLane = lane.index
                    }
                }
            }
        }

        val aim = bestAim
        if (aim == null) {
            return GaugeReading(true, if (isSplit) 1f else 0f, 0, 0, null, null, null, kind, isSplit, outputs)
        }
        val chain = aim.progress.chain
        val gate = aim.progress.gate ?: chain.gates.lastOrNull()
        val chunk = case.lanes[bestLane].chunk
        return GaugeReading(
            valid = true,
            proximity = cap(aim.proximity, isSplit),
            gateIndex = aim.progress.index,
            gateCount = chain.size,
            gateText = if (gate != null && isRevealed(bestLane)) gateText(chunk, gate) else null,
            gateLane = bestLane,
            gateLine = gate?.let { case.lanes[bestLane].lineOf(it.atomId) },
            targetKind = kind,
            split = isSplit,
            outputs = outputs,
        )
    }

    /** A gate in Kite source: the atom's text, negated as `!(...)` when the wanted outcome is false. */
    fun gateText(chunk: Chunk, gate: Gate): String? {
        val text = chunk.atoms.getOrNull(gate.atomId)?.text ?: return null
        return if (gate.wanted) text else "!($text)"
    }

    private fun budgetReading(claim: Claim.Stress, probe: Probe, runs: List<LaneRun>, isSplit: Boolean, outputs: List<OutputPreview>): GaugeReading {
        val budget = SplitDetector.budgetFor(claim, probe)
        var worst = 0.0
        var worstLane: Int? = null
        for (lane in claim.stressed) {
            val run = runs.firstOrNull { it.lane == lane } ?: continue
            val ratio = when {
                run.trappedWith(TrapKind.OutOfFuel) || run.trappedWith(TrapKind.StackOverflow) -> 1.0
                budget <= 0L -> if (run.fuel > 0L) 1.0 else 0.0
                else -> minOf(1.0, run.fuel.toDouble() / budget.toDouble())
            }
            if (worstLane == null || ratio > worst) {
                worst = ratio
                worstLane = lane
            }
        }
        return GaugeReading(
            valid = true,
            proximity = cap(worst, isSplit),
            gateIndex = if (isSplit) 1 else 0,
            gateCount = 1,
            gateText = "fuel <= $budget",
            gateLane = worstLane,
            gateLine = null,
            targetKind = TargetKind.Budget,
            split = isSplit,
            outputs = outputs,
        )
    }

    private fun cap(proximity: Double, split: Boolean): Float = when {
        split -> 1f
        proximity >= GaugeReading.NO_SPLIT_CAP -> GaugeReading.NO_SPLIT_CAP
        proximity <= 0.0 -> 0f
        else -> proximity.toFloat()
    }
}
