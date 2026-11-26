package dev.counterproof.app.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import dev.counterproof.app.designsystem.theme.AppTypography
import dev.counterproof.app.designsystem.theme.LocalAppTypography
import dev.counterproof.app.designsystem.theme.appTypography

/**
 * Re-provides the design system's typography (and Material's) in Plus Jakarta Sans, so legacy screens that still read
 * `AppTheme.typography` pick up the North Star sans. Colours already come from `CounterproofColors` through
 * `AppTheme`'s dark palette. Must sit inside `AppTheme`.
 */
@Composable
fun CounterproofTheme(content: @Composable () -> Unit) {
    val sans = CounterproofFonts.sans
    val legacy = appTypography
    val material = MaterialTheme.typography
    CompositionLocalProvider(LocalAppTypography provides legacy.withFamily(sans)) {
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme,
            shapes = MaterialTheme.shapes,
            typography = material.withFamily(sans),
            content = content,
        )
    }
}

private fun TextStyle.on(family: FontFamily): TextStyle = copy(fontFamily = family)

private fun AppTypography.withFamily(family: FontFamily): AppTypography = AppTypography(
    h1 = h1.on(family),
    h2 = h2.on(family),
    h3 = h3.on(family),
    h4 = h4.on(family),
    h5 = h5.on(family),
    h6 = h6.on(family),
    bodyExtraLarge = bodyExtraLarge.on(family),
    bodyLarge = bodyLarge.on(family),
    bodyMedium = bodyMedium.on(family),
    bodySmall = bodySmall.on(family),
    bodyExtraSmall = bodyExtraSmall.on(family),
)

private fun Typography.withFamily(family: FontFamily): Typography = Typography(
    displayLarge = displayLarge.on(family),
    displayMedium = displayMedium.on(family),
    displaySmall = displaySmall.on(family),
    headlineLarge = headlineLarge.on(family),
    headlineMedium = headlineMedium.on(family),
    headlineSmall = headlineSmall.on(family),
    titleLarge = titleLarge.on(family),
    titleMedium = titleMedium.on(family),
    titleSmall = titleSmall.on(family),
    bodyLarge = bodyLarge.on(family),
    bodyMedium = bodyMedium.on(family),
    bodySmall = bodySmall.on(family),
    labelLarge = labelLarge.on(family),
    labelMedium = labelMedium.on(family),
    labelSmall = labelSmall.on(family),
)
