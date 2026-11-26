package dev.counterproof.app.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.JetBrainsMono_Medium
import dev.counterproof.app.generated.resources.JetBrainsMono_Regular
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.newsreader_medium
import dev.counterproof.app.generated.resources.plus_jakarta_sans_medium
import dev.counterproof.app.generated.resources.plus_jakarta_sans_regular
import dev.counterproof.app.generated.resources.plus_jakarta_sans_semibold
import org.jetbrains.compose.resources.Font

/**
 * The three bundled OFL families, all static TTFs so Android and Desktop (Skiko) render identical weights:
 * Newsreader (editorial serif), Plus Jakarta Sans (humanist sans) and JetBrains Mono (code).
 */
object CounterproofFonts {
    /**
     * Ligatures and contextual alternates off, so `>=`, `!=` and `==` always show the exact ASCII. One character is
     * often the whole bug.
     *
     * Unquoted on purpose: Skia (Desktop) ignores the quoted CSS form `"calt" 0` and still draws `≥`, while the unquoted
     * `calt 0` is honoured by Skia and by Android (minikin hands each item to HarfBuzz's feature parser). Pinned by
     * `MonoLigaturesUiTest`.
     */
    const val NO_LIGATURES: String = "calt 0, liga 0"

    val serif: FontFamily
        @Composable get() = FontFamily(Font(Res.font.newsreader_medium, FontWeight.Medium))

    val sans: FontFamily
        @Composable get() = FontFamily(
            Font(Res.font.plus_jakarta_sans_regular, FontWeight.Normal),
            Font(Res.font.plus_jakarta_sans_medium, FontWeight.Medium),
            Font(Res.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
        )

    val mono: FontFamily
        @Composable get() = FontFamily(
            Font(Res.font.JetBrainsMono_Regular, FontWeight.Normal),
            Font(Res.font.JetBrainsMono_Medium, FontWeight.Medium),
        )
}

/**
 * The tri-font hierarchy of the North Star. Serif for puzzle titles, hero numbers and win headlines; sans for specs,
 * buttons, tabs, metadata and micro-cues; mono (ligatures off) for code lines, literal values and variable pills.
 * Styles carry [CounterproofColors.textPrimary]; callers override colour where the token rules say so.
 */
object CounterproofTypography {
    val displayHero: TextStyle
        @Composable get() = serif(36, 40, letterSpacingEm = -0.02f)

    val titleDesktop: TextStyle
        @Composable get() = serif(24, 28, letterSpacingEm = -0.015f)

    val titlePhone: TextStyle
        @Composable get() = serif(20, 24, letterSpacingEm = -0.015f)

    val titleCard: TextStyle
        @Composable get() = serif(18, 22, letterSpacingEm = 0f)

    val bodySpecDesktop: TextStyle
        @Composable get() = sans(15f, 22, FontWeight.Medium)

    val bodySpecPhone: TextStyle
        @Composable get() = sans(14f, 20, FontWeight.Medium)

    val uiLabel: TextStyle
        @Composable get() = sans(13f, 18, FontWeight.SemiBold)

    val uiBody: TextStyle
        @Composable get() = sans(13.5f, 19, FontWeight.Normal)

    val uiCaption: TextStyle
        @Composable get() = sans(12f, 16, FontWeight.Normal)

    val microOverline: TextStyle
        @Composable get() = sans(11f, 14, FontWeight.SemiBold).copy(letterSpacing = 0.06.em)

    val codeBodyDesktop: TextStyle
        @Composable get() = mono(13f, 20, FontWeight.Normal)

    val codeBodyPhone: TextStyle
        @Composable get() = mono(12.5f, 19, FontWeight.Normal)

    val codeInline: TextStyle
        @Composable get() = mono(12f, 16, FontWeight.Medium)

    @Composable
    private fun serif(size: Int, line: Int, letterSpacingEm: Float): TextStyle = TextStyle(
        fontFamily = CounterproofFonts.serif,
        fontWeight = FontWeight.Medium,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = letterSpacingEm.em,
        color = CounterproofColors.textPrimary,
    )

    @Composable
    private fun sans(size: Float, line: Int, weight: FontWeight): TextStyle = TextStyle(
        fontFamily = CounterproofFonts.sans,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        color = CounterproofColors.textPrimary,
    )

    @Composable
    private fun mono(size: Float, line: Int, weight: FontWeight): TextStyle = TextStyle(
        fontFamily = CounterproofFonts.mono,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        fontFeatureSettings = CounterproofFonts.NO_LIGATURES,
        color = CounterproofColors.textPrimary,
    )
}
