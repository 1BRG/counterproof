package dev.counterproof.app.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * JetBrains Mono (OFL, bundled under `composeResources/font/`) for source, values and captions, with ligatures off.
 * Legacy styles kept for existing screens; new code uses [CounterproofTypography]'s `code*` styles. The styles read the
 * font through Compose resources, so they are composable getters.
 */
object MonoType {
    val family: FontFamily
        @Composable get() = CounterproofFonts.mono

    /** Kite source in the lanes and the source pane: 13 sp. */
    val code: TextStyle
        @Composable get() = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontFeatureSettings = CounterproofFonts.NO_LIGATURES,
            color = BenchTokens.TextPrimary,
        )

    /** Probe values, outputs and gauge readouts: 12 sp. */
    val value: TextStyle
        @Composable get() = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontFeatureSettings = CounterproofFonts.NO_LIGATURES,
            color = BenchTokens.TextPrimary,
        )

    /** Labels and axis captions: 11 sp. */
    val caption: TextStyle
        @Composable get() = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontFeatureSettings = CounterproofFonts.NO_LIGATURES,
            color = BenchTokens.TextMuted,
        )
}
