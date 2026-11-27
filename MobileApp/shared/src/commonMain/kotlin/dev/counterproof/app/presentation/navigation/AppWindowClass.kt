package dev.counterproof.app.presentation.navigation

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.window.core.layout.WindowSizeClass

/**
 * The three layouts of blueprint Section 1.3, by window width: Compact below 600 dp (phone portrait), Medium from
 * 600 dp (tablet portrait, narrow window, phone landscape), Expanded from 840 dp wide and 480 dp tall (desktop,
 * tablet landscape). This file is the only place the adaptive artifact is imported.
 */
enum class AppWindowClass { Compact, Medium, Expanded }

private const val MEDIUM_MIN_WIDTH_DP = 600
private const val EXPANDED_MIN_WIDTH_DP = 840
private const val EXPANDED_MIN_HEIGHT_DP = 480

/**
 * Maps a window's size in dp to its [AppWindowClass]. Expanded also needs [EXPANDED_MIN_HEIGHT_DP] of height, so a
 * long phone held sideways (wide but short) stays Medium instead of getting the desktop workbench.
 */
internal fun appWindowClassFor(widthDp: Int, heightDp: Int): AppWindowClass = when {
    widthDp >= EXPANDED_MIN_WIDTH_DP && heightDp >= EXPANDED_MIN_HEIGHT_DP -> AppWindowClass.Expanded
    widthDp >= MEDIUM_MIN_WIDTH_DP -> AppWindowClass.Medium
    else -> AppWindowClass.Compact
}

/**
 * The window class of the whole window. Prefers the live [LocalWindowInfo] container size; falls back to the
 * adaptive window size class before the window has a size. `AdaptiveRoot` derives its class from its own measured
 * bounds instead, which is exact on every layout pass.
 */
@Composable
fun rememberAppWindowClass(): AppWindowClass {
    val containerSize = LocalWindowInfo.current.containerSize
    if (containerSize.width > 0 && containerSize.height > 0) {
        val density = LocalDensity.current.density
        return appWindowClassFor((containerSize.width / density).toInt(), (containerSize.height / density).toInt())
    }
    return currentWindowAdaptiveInfo().windowSizeClass.toAppWindowClass()
}

fun WindowSizeClass.toAppWindowClass(): AppWindowClass = appWindowClassFor(minWidthDp, minHeightDp)

/** The window class of the current window, provided by `AdaptiveRoot`. Previews and tests default to Compact. */
val LocalAppWindowClass = staticCompositionLocalOf { AppWindowClass.Compact }
