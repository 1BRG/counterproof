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
 * 4. **Frontier** otherwise: the `(lane, atom, outcome)` with the highest chain proximity that neither the session's
 *    frontier nor this probe has produced; the closeness blends coverage with that proximity.
 *
 * Proximity is the maximum over the target's alternative chains; it is exactly 1.0 when the probe splits and otherwise
 * capped at [GaugeReading.NO_SPLIT_CAP] (Contract, Budget), [GaugeReading.REACHED_NO_SPLIT_CAP] (Authored) or
 * [GaugeReading.FRONTIER_CAP] (Frontier).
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
                    // An outcome this probe already produced is no longer a target: aim at one still out of reach.
                    if (aim.progress.reached) continue
                    if (bestAim == null || aim.proximity > bestAim.proximity) {
                        bestAim = aim
                        bestLane = lane.index
                    }
                }
            }
        }

        val aim = bestAim
        val frontierProximity = if (kind == TargetKind.Frontier) frontierProximity(case, stats, frontier, aim) else 0.0
        if (aim == null) {
            val proximity = if (kind == TargetKind.Frontier) {
                cap(frontierProximity, isSplit, GaugeReading.FRONTIER_CAP)
            } else if (isSplit) {
                1f
            } else {
                0f
            }
            return GaugeReading(true, proximity, 0, 0, null, null, null, kind, isSplit, outputs)
        }
        val chain = aim.progress.chain
        val gate = aim.progress.gate ?: chain.gates.lastOrNull()
        val chunk = case.lanes[bestLane].chunk
        return GaugeReading(
            valid = true,
            // An authored target never reads above the cap of a reached target that does not split, so reaching it
            // never moves the bar down.
            proximity = when (kind) {
                TargetKind.Frontier -> cap(frontierProximity, isSplit, GaugeReading.FRONTIER_CAP)
                else -> cap(aim.proximity, isSplit, GaugeReading.REACHED_NO_SPLIT_CAP)
            },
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

    /** [searchFitness] of a probe that splits: below every other value. */
    const val SPLIT_FITNESS = -1.0

    /** The floor of [searchFitness] for a probe the contract rejects: any valid probe scores below it. */
    const val INVALID_FITNESS = 1_000_000.0

    /** [searchFitness] of a probe the schema (not the contract) rejects: worse than any contract violation. */
    const val SCHEMA_INVALID_FITNESS = 2_000_000.0

    /**
     * The raw search fitness of a committed [outcome] (blueprint Sections 4.1 and 6.1), lower is better, for the
     * Gradient prober. Read-only: it never changes a reading, a session or the VM.
     *
     * - A split scores [SPLIT_FITNESS].
     * - An invalid probe scores [INVALID_FITNESS] plus the raw fitness of the failing rule's satisfying chains
     *   (`DistanceMode.Last`), so a search climbs *into* the contract; a schema violation scores [SCHEMA_INVALID_FITNESS].
     * - A Stress claim scores `1 - fuel / budget(n)` of its costliest stressed lane (0 on a cost trap).
     * - Otherwise the smallest raw fitness `(k - 1 - i) + norm(d)` over every lane's `//@target` chains; with no
     *   authored target, over the chains of every atom outcome [frontier] has not covered yet (all of them when null).
     *   A reached target whose outputs still agree scores 0.
     */
    fun searchFitness(case: CompiledCase, outcome: RunOutcome, frontier: CoverageFrontier? = null): Double {
        if (outcome.split != null) return SPLIT_FITNESS
        val contract = outcome.contract
        if (contract is ContractResult.Violation) {
            if (contract.siteId < 0) return SCHEMA_INVALID_FITNESS
            val chains = case.contractChains[contract.siteId]
            val stats = contract.atomStats
            var best = Double.MAX_VALUE
            if (chains != null && stats != null) {
                for (chain in chains) best = minOf(best, Normalizer.fitness(chain.progress(stats, DistanceMode.Last), case.magnitude))
            }
            if (best == Double.MAX_VALUE) best = Normalizer.norm(contract.distance, case.magnitude)
            return INVALID_FITNESS + best
        }
        val claim = case.claim
        if (claim is Claim.Stress) {
            val budget = SplitDetector.budgetFor(claim, outcome.probe)
            var worst = 0.0
            for (lane in claim.stressed) {
                val run = outcome.lane(lane) ?: continue
                val ratio = when {
                    run.trappedWith(TrapKind.OutOfFuel) || run.trappedWith(TrapKind.StackOverflow) -> 1.0
                    budget <= 0L -> if (run.fuel > 0L) 1.0 else 0.0
                    else -> minOf(1.0, run.fuel.toDouble() / budget.toDouble())
                }
                if (ratio > worst) worst = ratio
            }
            return 1.0 - worst
        }
        var best = Double.MAX_VALUE
        val authored = case.lanes.any { it.target != null }
        for (lane in case.lanes) {
            val atoms = outcome.lane(lane.index)?.atoms ?: continue
            if (authored) {
                val target = lane.target ?: continue
                for (chain in target.chains) best = minOf(best, rawFitness(chain, atoms, case.magnitude))
            } else {
                for (slot in 0 until lane.chunk.atoms.size * 2) {
                    if (frontier != null && frontier.isCovered(lane.index, slot / 2, slot % 2 == 1)) continue
                    for (chain in lane.outcomeChains[slot]) best = minOf(best, rawFitness(chain, atoms, case.magnitude))
                }
            }
        }
        return if (best == Double.MAX_VALUE) 0.0 else best
    }

    /** `(k - 1 - i) + norm(d)` of [chain] on a lane's recorded atoms (`DistanceMode.Minimum`). */
    private fun rawFitness(chain: GateChain, atoms: AtomSnapshot, magnitude: Long): Double {
        for ((i, gate) in chain.gates.withIndex()) {
            val d = if (gate.atomId in 0 until atoms.atomCount) atoms.minDistance(gate.atomId, gate.wanted) else Long.MAX_VALUE
            if (d != 0L) return Normalizer.fitness(ChainProgress(chain, i, d), magnitude)
        }
        return 0.0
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

    /**
     * The Frontier closeness `0.50 * coverage + 0.40 * unreached` (at most [GaugeReading.FRONTIER_CAP]): `coverage` is
     * the share of `(lane, atom, outcome)` triples covered by [frontier] or produced by this run ([stats]), and
     * `unreached` the chain proximity of [aim], the nearest triple neither covers (1.0 when none is left). Read-only:
     * nothing is absorbed into [frontier], and nothing is allocated.
     */
    private fun frontierProximity(case: CompiledCase, stats: List<AtomStats?>, frontier: CoverageFrontier?, aim: Aim?): Double {
        var total = 0
        var covered = 0
        for (lane in case.lanes) {
            val s = stats.getOrNull(lane.index)
            val seenAtoms = if (frontier != null && lane.index < frontier.laneCount) frontier.atomCount(lane.index) else 0
            for (slot in 0 until lane.chunk.atoms.size * 2) {
                val atom = slot / 2
                val outcome = slot % 2 == 1
                total++
                val seen = atom < seenAtoms && frontier != null && frontier.isCovered(lane.index, atom, outcome)
                if (seen || (s != null && s.distance(atom, outcome) == 0L)) covered++
            }
        }
        if (total == 0) return 0.0
        val coverage = covered.toDouble() / total.toDouble()
        val unreached = aim?.proximity ?: 1.0
        return FRONTIER_COVERAGE_WEIGHT * coverage + FRONTIER_UNREACHED_WEIGHT * unreached
    }

    private const val FRONTIER_COVERAGE_WEIGHT = 0.50
    private const val FRONTIER_UNREACHED_WEIGHT = 0.40

    private fun cap(proximity: Double, split: Boolean, limit: Float = GaugeReading.NO_SPLIT_CAP): Float = when {
        split -> 1f
        proximity >= limit -> limit
        proximity <= 0.0 -> 0f
        else -> proximity.toFloat()
    }
}
