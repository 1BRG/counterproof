package dev.counterproof.app.engine.run

import dev.counterproof.app.engine.fuzz.guards.GuardViolation
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.proximity.GaugeReading

/** One committed probe: the contract verdict, every lane's run, how they split, and the Gauge reading. */
data class RunOutcome(
    val probe: Probe,
    val contract: ContractResult,
    val lanes: List<LaneRun>,
    val partition: Partition,
    val split: Split?,
    val pathSignature: Long,
    val reading: GaugeReading,
) {
    val valid: Boolean get() = contract is ContractResult.Ok

    fun lane(index: Int): LaneRun? = lanes.firstOrNull { it.lane == index }
}

/** Where lanes parted ways (blueprint Section 4.3). */
sealed interface Split {
    /** Different outputs (or trap kinds): the lanes fall into [partition]. */
    data class Output(val partition: Partition) : Split

    /** Same output but different state at an aligned step; filled in by `FirstDivergence` (Epic 6). */
    data class State(val laneA: Int, val laneB: Int, val stepA: Long, val stepB: Long, val line: Int, val what: String) : Split

    /** A Stress lane spent more than its budget, or trapped with `OutOfFuel` / `StackOverflow`. */
    data class Cost(val lane: Int, val fuel: Long, val budget: Long) : Split

    /** A lane broke an enabled guard. */
    data class Guarded(val violation: GuardViolation) : Split
}
