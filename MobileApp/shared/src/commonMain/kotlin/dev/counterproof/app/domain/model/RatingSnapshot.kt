package dev.counterproof.app.domain.model

/**
 * A Glicko-2 rating triple: the player's Rigor, or a case's Resilience.
 * Plain data; the engine's `Glicko2` turns these into updated snapshots.
 */
data class RatingSnapshot(
    val rating: Double,
    val deviation: Double,
    val volatility: Double,
) {
    companion object {
        const val DEFAULT_RATING = 1500.0
        const val DEFAULT_DEVIATION = 350.0
        const val DEFAULT_VOLATILITY = 0.06

        /** The starting point for a new player or a case without a calibrated rating. */
        val Default = RatingSnapshot(DEFAULT_RATING, DEFAULT_DEVIATION, DEFAULT_VOLATILITY)
    }
}
