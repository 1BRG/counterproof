package dev.counterproof.app.presentation.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Colours and dimensions of the Bench (blueprint Section 7.1). The app is dark-only; the design system's dark colour
 * values are set to match these tokens.
 */
object BenchTokens {
    val Surface = Color(0xFF0F1216)
    val SurfaceRaised = Color(0xFF171B21)
    val Grid = Color(0xFF262C35)
    val TextPrimary = Color(0xFFE8ECF1)
    val TextMuted = Color(0xFF8A94A3)

    /** Splits only; never used for anything else. */
    val Signal = Color(0xFFFF5A36)

    /** Out of Contract and distance to validity. */
    val Contract = Color(0xFF9AA7FF)
    val GaugeFill = Color(0xFFE8ECF1)
    val GaugeTrack = Color(0xFF262C35)

    val LaneHeight = 28.dp
    val LaneGap = 6.dp
    val TimelineHeight = 56.dp
    val GaugeHeight = 20.dp
    val MinTouch = 48.dp

    const val SplitPulseMs = 420
    const val GaugeStiffness = 380f
}
