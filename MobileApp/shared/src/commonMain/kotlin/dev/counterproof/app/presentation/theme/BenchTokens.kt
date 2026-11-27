package dev.counterproof.app.presentation.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors

/**
 * Colours and dimensions of the Bench (blueprint Section 7.1), bridged to the North Star [CounterproofColors] so every
 * existing screen inherits the warm-charcoal ramp until Phases 2–4 rebuild it on the `studio` primitives.
 * New code reads [CounterproofTokens] directly.
 */
object BenchTokens {
    val Surface: Color = CounterproofColors.bgCanvas
    val SurfaceRaised: Color = CounterproofColors.bgSurface

    /** Opaque hairlines, chart baselines and the legacy gauge track. */
    val Grid: Color = CounterproofColors.closenessTrack
    val TextPrimary: Color = CounterproofColors.textPrimary
    val TextMuted: Color = CounterproofColors.textMuted

    /** Mismatches only; never used for anything else. */
    val Signal: Color = CounterproofColors.closenessHot

    /** Invalid input (outside the puzzle's rules) and distance to validity. */
    val Contract: Color = CounterproofColors.closenessCold
    val GaugeFill: Color = CounterproofColors.textPrimary
    val GaugeTrack: Color = CounterproofColors.closenessTrack

    val LaneHeight = 28.dp
    val LaneGap = 6.dp
    val TimelineHeight = 56.dp
    val GaugeHeight = 20.dp
    val MinTouch = 48.dp

    const val SplitPulseMs = 420
    const val GaugeStiffness = 380f
}
