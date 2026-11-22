package dev.counterproof.app.presentation.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Soft Graphite Studio (`DESIGN.md` at the repo root): the colours and dimensions of the Play arena and every other
 * screen. The app is dark-only; the design system's dark colour values are set to match these tokens.
 *
 * Three surface steps ([Surface] -> [SurfaceRaised] -> [SurfaceElevated]) and 1 dp [Grid] hairlines make the hierarchy;
 * no card sits inside another card.
 */
object BenchTokens {
    /** The canvas. */
    val Surface = Color(0xFF15161B)

    /** Nav rail, right panel, the collapsible code plate's header, bottom sheets. */
    val SurfaceRaised = Color(0xFF1B1D24)

    /** Secondary buttons, the active row, selected tabs. */
    val SurfaceElevated = Color(0xFF252832)

    /** 1 dp full-bleed hairlines and chart baselines. */
    val Grid = Color(0xFF2C303D)

    val TextPrimary = Color(0xFFECEFF4)
    val TextSecondary = Color(0xFFA8B0C2)
    val TextMuted = Color(0xFF6E768A)

    /** At most one filled CTA per screen, and the active nav indicator. */
    val PrimaryAction = Color(0xFF4F7CFF)
    val OnPrimaryAction = Color(0xFFFFFFFF)

    /** Bugs, mismatches and over-budget only; never a solid fill behind text (see [SignalFill] and [SignalBorder]). */
    val Signal = Color(0xFFFF6B4A)

    /** 13% Signal: the fault-line highlight and pill fills. */
    val SignalFill = Signal.copy(alpha = 0.13f)

    /** 40% Signal: pill borders. */
    val SignalBorder = Signal.copy(alpha = 0.40f)

    /** Invalid input (outside the puzzle's rules) and distance to validity. */
    val Contract = Color(0xFF9AA8FF)

    /** The Eval Bar's fill and empty track. */
    val GaugeFill = Color(0xFFECEFF4)
    val GaugeTrack = Color(0xFF252832)

    // ── Array bars (the input editor) ──
    val BarFill = Color(0xFF2B3040)
    val BarCap = Color(0xFF7C86A2)
    val BarCapActive = PrimaryAction
    val BarCapMarked = Signal

    // ── Kite / Kotlin syntax colours (presentation only) ──
    val SyntaxKeyword = Color(0xFFC792EA)
    val SyntaxType = Color(0xFF82AAFF)
    val SyntaxLiteral = Color(0xFFF78C6C)
    val SyntaxComment = Color(0xFF6E768A)
    val SyntaxDefault = TextPrimary

    // ── Move-grade badges (one hue per AttemptGrade; the glyph and label carry the meaning too) ──
    val GradeMinimal = Color(0xFF2DD4BF)
    val GradeBugFound = Color(0xFF34D399)
    val GradeSoClose = Color(0xFFFBBF24)
    val GradeWarmer = Color(0xFF60A5FA)
    val GradeSame = Color(0xFF8B94A8)
    val GradeColder = Color(0xFFFB923C)
    val GradeInvalid = Color(0xFFF87171)

    val LaneHeight = 28.dp
    val LaneGap = 6.dp
    val TimelineHeight = 56.dp
    val GaugeHeight = 20.dp

    /** The vertical Eval Bar's width beside the input stage. */
    val EvalRailWidth = 22.dp
    val MinTouch = 48.dp

    /** Header row heights: the slim screen header, and the Compact dock. */
    val HeaderHeight = 48.dp
    val DockHeight = 64.dp

    /** Tight radii for technical plates, rails and pills; soft radii for buttons, sheets and dialogs. */
    val RadiusTight = 6.dp
    val RadiusSoft = 12.dp

    /** The fault line's left accent strip. */
    val AccentStrip = 2.dp

    const val SplitPulseMs = 420
    const val GaugeStiffness = 380f
}
