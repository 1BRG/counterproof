package dev.counterproof.app.presentation.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier

/**
 * The one adaptive entry point (blueprint Section 1.3): derives the window class from its own measured bounds,
 * provides it as [LocalAppWindowClass], and hands it to [content]. No layout code lives in a platform source set.
 *
 * Measuring here (rather than reading window metrics) keeps the class in step with rotation: on Android the window
 * metrics read during a configuration change can still describe the previous orientation, while the constraints of
 * this layout pass are always the current ones.
 */
@Composable
fun AdaptiveRoot(content: @Composable (AppWindowClass) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val windowClass = if (constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
            appWindowClassFor(maxWidth.value.toInt(), maxHeight.value.toInt())
        } else {
            rememberAppWindowClass()
        }
        CompositionLocalProvider(LocalAppWindowClass provides windowClass) {
            content(windowClass)
        }
    }
}
