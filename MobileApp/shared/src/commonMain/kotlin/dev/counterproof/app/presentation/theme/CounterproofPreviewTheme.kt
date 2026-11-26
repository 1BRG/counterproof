package dev.counterproof.app.presentation.theme

import androidx.compose.runtime.Composable
import dev.counterproof.app.designsystem.theme.AppTheme

/**
 * The theme every rebuilt `@Preview` (and headless UI test of a rebuilt screen) renders in: the dark [AppTheme] with
 * [CounterproofTheme] inside, so Newsreader, Plus Jakarta Sans and JetBrains Mono show exactly as in the app.
 */
@Composable
fun CounterproofPreviewTheme(content: @Composable () -> Unit) {
    AppTheme(isDarkMode = true) {
        CounterproofTheme(content)
    }
}
