package dev.counterproof.app.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * The locked colour tokens of the Counterproof Visual North Star (frame `01 — Tokens & Components`). The app is
 * dark-only. These live in the design system so [darkModeAppColors] (and so every Material component) reads the same
 * values as the app's own `CounterproofTokens`.
 *
 * Rules the values alone cannot enforce:
 * - No glows, no shadows, no stroke soup. Borders are [borderDivider] (structural splits) and [borderSubtle]: dashed
 *   ghost "+ Add" slots and unstarted mastery tiles, plus the 1 dp hairline on cards, toggle chips and tonal buttons.
 * - [textMuted] only on [bgCanvas], [bgRail] or [bgSurface]; on [bgElevated] or any tint use [textSecondary].
 * - The closeness ramp is the only gradient in the app, and it lives only inside `ClosenessBar`.
 */
object CounterproofColors {
    // ── Surfaces: lifted warm charcoal ──────────────────────────────────────────
    val bgCanvas = Color(0xFF121215)
    val bgRail = Color(0xFF16161A)
    val bgSurface = Color(0xFF1C1C21)

    /** Selected rows and the stacked-deck peek strip. */
    val bgSelected = Color(0xFF222229)
    val bgElevated = Color(0xFF25252C)
    val bgHover = Color(0xFF2E2E37)

    // ── Borders: strictly scoped ────────────────────────────────────────────────

    /** 8% white: rail, column, drawer and bottom-bar splits only. */
    val borderDivider = Color(0x14FFFFFF)

    /** 12% white: dashed ghost slots, and the 1 dp hairline on cards, toggle chips and tonal buttons. */
    val borderSubtle = Color(0x1FFFFFFF)

    // ── Text (WCAG AA) ──────────────────────────────────────────────────────────
    val textPrimary = Color(0xFFF4F3EE)

    /** Required on [bgElevated] and on tinted fills. */
    val textSecondary = Color(0xFFC2C1CC)

    /** Only on [bgCanvas], [bgSurface] or [bgRail]. */
    val textMuted = Color(0xFF9A99A6)

    // ── The single primary CTA ──────────────────────────────────────────────────
    val ctaPrimaryFill = Color(0xFFF5F4EF)
    val ctaPrimaryInk = Color(0xFF0B0B0D)

    // ── Closeness spectrum (ClosenessBar only) ──────────────────────────────────
    val closenessCold = Color(0xFF6E85F7)
    val closenessWarm = Color(0xFFF2BE63)
    val closenessHot = Color(0xFFF57E67)
    val closenessHit = Color(0xFF63E2A6)
    val closenessTrack = Color(0xFF2B2B33)

    // ── Semantic and output accents ─────────────────────────────────────────────
    val buggyAccent = Color(0xFF67B7FF)
    val buggyTint = Color(0x2467B7FF)
    val expectedAccent = Color(0xFFF2BE63)
    val expectedTint = Color(0x24F2BE63)
    val solved = Color(0xFF63E2A6)
    val solvedTint = Color(0x2463E2A6)
    val rootCause = Color(0xFFC792EA)
    val rootCauseTint = Color(0x29C792EA)
    val warning = Color(0xFFF2BE63)
    val warningTint = Color(0x24F2BE63)
    val error = Color(0xFFF06A6A)
    val errorTint = Color(0x24F06A6A)

    // ── Translucent code highlights (never opaque) ──────────────────────────────
    val codeActiveLineBg = Color(0x1F67B7FF)
    val codeHeatLowBg = Color(0x12F2BE63)
    val codeHeatHighBg = Color(0x29F57E67)
    val codeMismatchLineBg = Color(0x2963E2A6)
    val codeRootCauseLineBg = Color(0x29C792EA)

    // ── Charts ──────────────────────────────────────────────────────────────────
    val chartGrid = Color(0x0FFFFFFF)
    val chartBand = Color(0x1A67B7FF)

    // ── Kotlin syntax (on bgSurface) ────────────────────────────────────────────
    val syntaxKeyword = Color(0xFFC792EA)
    val syntaxFunction = Color(0xFF82AAFF)
    val syntaxType = Color(0xFF7FDBCA)
    val syntaxNumber = Color(0xFFF7B977)
    val syntaxString = Color(0xFFA9DC76)
    val syntaxOperator = Color(0xFFB8B7C2)
    val syntaxIdent = Color(0xFFEAE9E4)
    val syntaxComment = Color(0xFF84838E)
}
