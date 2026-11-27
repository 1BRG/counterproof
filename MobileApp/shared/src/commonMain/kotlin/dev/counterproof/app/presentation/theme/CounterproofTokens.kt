package dev.counterproof.app.presentation.theme

import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors

/**
 * The North Star tokens for app code: [Colors] are the locked colour tokens (defined once in the design system so
 * Material components read the same values), the rest are the fixed dimensions of the shared `studio` primitives
 * and the navigation chrome.
 */
object CounterproofTokens {
    val Colors = CounterproofColors

    // ── Navigation chrome ───────────────────────────────────────────────────────
    val RailWidth = 64.dp
    val BottomBarHeight = 64.dp
    val DividerWidth = 1.dp

    // ── Pills, cards and bars ───────────────────────────────────────────────────
    val PillHeight = 36.dp
    val PillHeightCompact = 32.dp
    val PillPaddingH = 14.dp
    val CardRadius = 14.dp
    val CardPadding = 14.dp
    val SelectionRing = 2.dp
    val ClosenessBarHeight = 8.dp

    /** The amber spec accent: 3 dp wide, inset from the card's rounded corner. */
    val SpecAccentWidth = 3.dp
    val SpecAccentInset = 12.dp

    /** The 2 dp gutter bar on active or highlighted code lines. */
    val CodeGutterBar = 2.dp
    val MinTouch = 48.dp
}
