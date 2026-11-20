package dev.counterproof.app.engine.bots

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.engine.run.BenchEngine

/**
 * A deterministic local search strategy (blueprint Section 6.1). Probers need no network, are rated on the same
 * Glicko-2 scale as people and double as regression tests for the engine. They play Refute, Stress and Lineage cases;
 * an Arbitrate case opens an empty session (Arbitrate uses the differential fuzzer).
 */
interface Prober {
    /** `"scatter"`, `"edgewalker"`, `"gradient"` or `"saboteur"`. */
    val id: String
    val displayName: String

    /** The shipped rating (from calibration). */
    val rigor: RatingState

    /** Pacing when a Bout reveals the session. */
    val probesPerSecond: Double

    /** Every probe the session evaluates counts against this. */
    val maxProbes: Int

    /**
     * A fresh session on [case]: the same [seed] yields the same steps. [lineagePair] aims a Lineage session at one
     * adjacent pair (null = the first pair that separates).
     */
    fun open(case: CompiledCase, engine: BenchEngine, seed: Long, lineagePair: Int? = null): ProberSession

    companion object {
        const val DEFAULT_MAX_PROBES = 400

        /** The deviation of the provisional ratings. */
        const val PROVISIONAL_DEVIATION = 80.0

        fun provisional(rating: Double): RatingState = RatingState(rating = rating, deviation = PROVISIONAL_DEVIATION, volatility = RatingState.DEFAULT_VOLATILITY)
    }
}
