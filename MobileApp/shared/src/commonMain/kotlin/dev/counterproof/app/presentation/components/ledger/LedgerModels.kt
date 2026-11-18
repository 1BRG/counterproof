package dev.counterproof.app.presentation.components.ledger

import dev.counterproof.app.engine.rating.RatingBand
import kotlin.math.roundToInt

/** One point of a rating history: the rating and its deviation (RD) after a rated session. */
data class RatingPointUi(val rating: Float, val deviation: Float)

/**
 * A rating as the Ledger shows it: `1562?` while provisional (RD above 110), with its band label.
 */
data class RigorUi(
    val rating: Int = DEFAULT_RATING,
    val deviation: Int = DEFAULT_DEVIATION,
    val provisional: Boolean = true,
    val band: String = DEFAULT_BAND,
) {
    val text: String get() = if (provisional) "$rating?" else "$rating"

    companion object {
        const val DEFAULT_RATING = 1500
        const val DEFAULT_DEVIATION = 350
        const val DEFAULT_BAND = "Auditor"
        val Default = RigorUi()
    }
}

/** One tile of the [FamilyGrid]: a fault family and the player's finished sessions on it. */
data class FamilyTileUi(
    val id: String,
    val label: String,
    val played: Int = 0,
    val won: Int = 0,
    /** Mean Efficiency over the family's finished sessions that have one; null when none does. */
    val meanEfficiency: Int? = null,
) {
    val probed: Boolean get() = played > 0

    /** `won / played` in `0..1`; 0 when unplayed. */
    val winRate: Float get() = if (played <= 0) 0f else (won.toFloat() / played).coerceIn(0f, 1f)

    /** "2 of 3 won · mean Efficiency 78", or "Not yet probed". */
    val stateText: String
        get() = if (!probed) {
            NOT_PROBED
        } else {
            "$won of $played won" + (meanEfficiency?.let { " · mean Efficiency $it" } ?: "")
        }

    companion object {
        const val NOT_PROBED = "Not yet probed"

        fun meanOf(value: Double?): Int? = value?.takeIf { !it.isNaN() }?.roundToInt()
    }
}

/** The rating bands' lower thresholds the chart draws as dashed lines (Tester to Falsifier). */
data class BandThresholdUi(val rating: Int, val label: String)

/** 900 Tester, 1200 Prober, 1500 Auditor, 1800 Red-Teamer, 2100 Falsifier. */
val DefaultBandThresholds: List<BandThresholdUi> = RatingBand.entries.filter { it.min > 0 }.map { BandThresholdUi(it.min, it.label) }
