package dev.counterproof.app.presentation.theme

import androidx.compose.ui.graphics.Color

/**
 * The locked per-mode accent hues: each tab and puzzle mode owns one, so screens read as distinct places instead of
 * flat gray. Tints are derived with [tint] so every surface uses the same alpha steps.
 *
 * - [Amber] Find the Bug · Daily · the Solve tab
 * - [Sky] Compare & Vote · Progress rating · the Puzzles tab
 * - [Coral] Stress Test
 * - [Violet] AI Lab · Version History
 * - [Mint] Solved · verified proofs · the Progress tab
 */
object ModeAccents {
    val Amber = Color(0xFFF2BE63)
    val Sky = Color(0xFF67B7FF)
    val Coral = Color(0xFFF57E67)
    val Violet = Color(0xFFB59CFF)
    val Mint = Color(0xFF63E2A6)

    /** The 14% fill behind an active nav destination or a tinted badge. */
    const val FILL_ALPHA = 0.14f

    /** The 22–24% hairline tint on a hero card's border. */
    const val BORDER_ALPHA = 0.24f

    fun tint(accent: Color, alpha: Float = FILL_ALPHA): Color = accent.copy(alpha = alpha)

    /** Difficulty bands: `< 950` Mint, `950–1199` Amber, `1200+` Coral. */
    fun forDifficulty(rating: Int): Color = when {
        rating < 950 -> Mint
        rating < 1200 -> Amber
        else -> Coral
    }
}
