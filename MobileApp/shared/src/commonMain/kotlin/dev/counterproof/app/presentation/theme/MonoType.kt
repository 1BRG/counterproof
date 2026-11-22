package dev.counterproof.app.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.counterproof.app.generated.resources.JetBrainsMono_Medium
import dev.counterproof.app.generated.resources.JetBrainsMono_Regular
import dev.counterproof.app.generated.resources.Res
import org.jetbrains.compose.resources.Font

/**
 * JetBrains Mono (OFL, bundled under `composeResources/font/`) for source, values and captions. The styles read the
 * font through Compose resources, so they are composable getters.
 *
 * Ligatures and contextual alternates are off everywhere: `>=`, `<=`, `!=` and `==` must show the exact ASCII the
 * puzzle's code contains, since one character is often the whole bug.
 */
object MonoType {
    /** No ligatures, no contextual alternates. */
    const val NO_LIGATURES: String = "\"liga\" 0, \"calt\" 0"

    val family: FontFamily
        @Composable get() = FontFamily(
            Font(Res.font.JetBrainsMono_Regular, FontWeight.Normal),
            Font(Res.font.JetBrainsMono_Medium, FontWeight.Medium),
        )

    /** Kite source in the code plate and the source pane: 13 sp. */
    val code: TextStyle
        @Composable get() = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = BenchTokens.TextPrimary,
            fontFeatureSettings = NO_LIGATURES,
        )

    /** Input values, outputs and Eval Bar readouts: 12 sp. */
    val value: TextStyle
        @Composable get() = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = BenchTokens.TextPrimary,
            fontFeatureSettings = NO_LIGATURES,
        )

    /** Labels and axis captions: 11 sp. */
    val caption: TextStyle
        @Composable get() = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = BenchTokens.TextMuted,
            fontFeatureSettings = NO_LIGATURES,
        )
}
