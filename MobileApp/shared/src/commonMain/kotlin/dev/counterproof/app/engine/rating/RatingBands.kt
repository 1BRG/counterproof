package dev.counterproof.app.engine.rating

import kotlin.math.roundToLong

/** The Rigor bands of blueprint Section 1.1, lowest first. [min] is the smallest displayed rating in the band. */
enum class RatingBand(val label: String, val min: Int) {
    Observer("Observer", Int.MIN_VALUE),
    Tester("Tester", 900),
    Prober("Prober", 1200),
    Auditor("Auditor", 1500),
    RedTeamer("Red-Teamer", 1800),
    Falsifier("Falsifier", 2100),
}

object RatingBands {
    /**
     * The band of [rating]. Bands are decided on the displayed (rounded) rating, so the number on screen and the band
     * name always agree: 899.5 shows as 900 and is a Tester.
     */
    fun of(rating: Double): RatingBand {
        if (rating.isNaN()) return RatingBand.Observer
        return ofDisplayed(rating.roundToLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt())
    }

    /** The band of an already rounded rating: `< 900` Observer, `900..1199` Tester, ..., `>= 2100` Falsifier. */
    fun ofDisplayed(rating: Int): RatingBand = RatingBand.entries.last { rating >= it.min }
}
