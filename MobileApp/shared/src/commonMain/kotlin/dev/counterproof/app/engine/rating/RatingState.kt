package dev.counterproof.app.engine.rating

import kotlin.math.roundToLong

/**
 * A Glicko-2 rating triple plus the epoch day it was last updated by a game: a falsifier's Rigor or a case's
 * Resilience (blueprint Section 4.5). Plain values; [Glicko2] produces updated states.
 */
data class RatingState(
    val rating: Double = DEFAULT_RATING,
    val deviation: Double = DEFAULT_DEVIATION,
    val volatility: Double = DEFAULT_VOLATILITY,
    val lastPlayedDay: Long = 0L,
) {
    /** The displayed rating: `round(r)` (0 for NaN, which `roundToLong` would throw on; the band is then Observer). */
    val displayRating: Int get() = if (rating.isNaN()) 0 else rating.roundToLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

    /** The displayed deviation: `round(RD)` (350 for NaN, like Glicko-2's clamp). */
    val displayDeviation: Int get() = if (deviation.isNaN()) DEFAULT_DEVIATION.toInt() else deviation.roundToLong().coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    /** True while `RD > 110` (or RD is NaN): the rating is shown with a question mark. */
    val isProvisional: Boolean get() = !(deviation <= PROVISIONAL_DEVIATION)

    /** `"1464"`, or `"1464?"` while provisional. */
    val displayText: String get() = if (isProvisional) "$displayRating?" else "$displayRating"

    /** The band of the displayed rating. */
    val band: RatingBand get() = RatingBands.of(rating)

    companion object {
        const val DEFAULT_RATING: Double = 1500.0
        const val DEFAULT_DEVIATION: Double = 350.0
        const val DEFAULT_VOLATILITY: Double = 0.06
        const val PROVISIONAL_DEVIATION: Double = 110.0

        /** A new falsifier or an uncalibrated case. */
        val Default: RatingState = RatingState()
    }
}
