package dev.counterproof.app.presentation.navigation

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.window.core.layout.WindowSizeClass

/**
 * The three layouts of blueprint Section 1.3, by window width: Compact below 600 dp (phone portrait), Medium from
 * 600 dp (tablet portrait, narrow window), Expanded from 840 dp (desktop, tablet landscape).
 * This file is the only place the adaptive artifact is imported.
 */
enum class AppWindowClass { Compact, Medium, Expanded }

@Composable
fun rememberAppWindowClass(): AppWindowClass = currentWindowAdaptiveInfo().windowSizeClass.toAppWindowClass()

fun WindowSizeClass.toAppWindowClass(): AppWindowClass = when {
    isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) -> AppWindowClass.Expanded
    isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) -> AppWindowClass.Medium
    else -> AppWindowClass.Compact
}

/** The window class of the current window, provided by `AdaptiveRoot`. Previews and tests default to Compact. */
val LocalAppWindowClass = staticCompositionLocalOf { AppWindowClass.Compact }
