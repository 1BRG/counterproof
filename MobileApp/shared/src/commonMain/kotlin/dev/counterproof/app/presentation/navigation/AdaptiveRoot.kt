package dev.counterproof.app.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * The one adaptive entry point (blueprint Section 1.3): reads the window size class, provides it as
 * [LocalAppWindowClass], and hands it to [content]. No layout code lives in a platform source set.
 */
@Composable
fun AdaptiveRoot(content: @Composable (AppWindowClass) -> Unit) {
    val windowClass = rememberAppWindowClass()
    CompositionLocalProvider(LocalAppWindowClass provides windowClass) {
        content(windowClass)
    }
}
