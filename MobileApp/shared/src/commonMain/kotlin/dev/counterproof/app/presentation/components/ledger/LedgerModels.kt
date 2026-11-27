package dev.counterproof.app.presentation.components.ledger

import dev.counterproof.app.engine.rating.RatingBand
import kotlin.math.roundToInt

/** One point of a rating history: the rating and its deviation (RD) after a rated session. */
data class RatingPointUi(val rating: Float, val deviation: Float)

/**
 * A rating as Progress shows it: the bare number (never a trailing `?`); [provisional] (RD above 110) shows as a
 * separate `Provisional` pill. [band] is kept for the accessibility state only.
 */
data class RigorUi(
    val rating: Int = DEFAULT_RATING,
    val deviation: Int = DEFAULT_DEVIATION,
    val provisional: Boolean = true,
    val band: String = DEFAULT_BAND,
) {
    val text: String get() = "$rating"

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

    /** "2 of 3 solved · 78% efficiency", or "Not started". */
    val stateText: String
        get() = if (!probed) {
            NOT_PROBED
        } else {
            "$won of $played solved" + (meanEfficiency?.let { " · $it% efficiency" } ?: "")
        }

    /** The mastery bar: mean efficiency in `0..1` (the win rate when no efficiency is known). */
    val masteryFraction: Float get() = meanEfficiency?.let { (it / 100f).coerceIn(0f, 1f) } ?: winRate

    companion object {
        const val NOT_PROBED = "Not started"

        fun meanOf(value: Double?): Int? = value?.takeIf { !it.isNaN() }?.roundToInt()
    }
}

/** The rating bands' lower thresholds the chart draws as dashed lines (Tester to Falsifier). */
data class BandThresholdUi(val rating: Int, val label: String)

/** 900 Tester, 1200 Prober, 1500 Auditor, 1800 Red-Teamer, 2100 Falsifier. */
val DefaultBandThresholds: List<BandThresholdUi> = RatingBand.entries.filter { it.min > 0 }.map { BandThresholdUi(it.min, it.label) }
