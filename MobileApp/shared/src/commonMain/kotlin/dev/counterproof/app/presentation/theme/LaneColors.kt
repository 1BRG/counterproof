package dev.counterproof.app.presentation.theme

import androidx.compose.ui.graphics.Color

/**
 * One hue per lane. Okabe-Ito hues, minus vermilion (too close to [BenchTokens.Signal]), plus a neutral.
 * A struck lane keeps its hue at [STRUCK_ALPHA] with a strike line; colour is never the only signal.
 */
object LaneColors {
    val palette: List<Color> = listOf(
        Color(0xFF56B4E9),
        Color(0xFFE69F00),
        Color(0xFF009E73),
        Color(0xFFF0E442),
        Color(0xFFCC79A7),
        Color(0xFF0072B2),
        Color(0xFFB8C0CC),
    )

    const val STRUCK_ALPHA = 0.35f

    fun of(lane: Int): Color = palette[lane.mod(palette.size)]

    fun struck(lane: Int): Color = of(lane).copy(alpha = STRUCK_ALPHA)
}
