package dev.counterproof.app.presentation.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchViewModel
import org.koin.compose.viewmodel.koinViewModel

/** Access the [Navigator] from any screen without threading it through every composable. */
val LocalNavigator = compositionLocalOf<Navigator> { error("No Navigator provided") }

// Top-level switches should be instant — no enter/exit animation (unlike pushes, which animate).
private val noAnimationTransition = EnterTransition.None togetherWith ExitTransition.None
private val noAnimationMetadata =
    NavDisplay.transitionSpec { noAnimationTransition } +
        NavDisplay.popTransitionSpec { noAnimationTransition } +
        NavDisplay.predictivePopTransitionSpec { noAnimationTransition }

// Top-level destinations, in display order. Epic 5 adds the remaining three and the adaptive
// nav chrome (bottom bar on Compact, rail on Medium/Expanded).
private val TOP_LEVEL_ROUTES: Set<TopLevelScreenRoute> = linkedSetOf(BenchScreenRoute)

/**
 * The single nav host: owns the [Navigator] and renders the current back stack via [NavDisplay].
 * Starts on the Bench.
 */
@Composable
fun AppNavigation() {
    val navigationState = rememberNavigationState(
        startRoute = BenchScreenRoute,
        topLevelRoutes = TOP_LEVEL_ROUTES,
        primaryTopLevelRoute = BenchScreenRoute,
    )
    val navigator = remember(navigationState) { Navigator(navigationState) }

    val entryProvider = remember(navigator) { entryProvider { screens(navigator) } }

    CompositionLocalProvider(LocalNavigator provides navigator) {
        Box(modifier = Modifier.fillMaxSize()) {
            NavDisplay(
                entries = navigationState.toDecoratedEntries(entryProvider),
                onBack = { navigator.goBack() },
            )
        }
    }
}

// Maps each route to its screen. Every `entry<X>` wires the screen's navigation callbacks to the
// Navigator; ViewModels are obtained per-entry via koinViewModel<…>().
@Suppress("UNUSED_PARAMETER") // `navigator` is unused until the first pushed destination lands.
private fun EntryProviderScope<ScreenRoute>.screens(navigator: Navigator) {
    // ── Top-level (no animation when switching) ─────────────────────────────────

    entry<BenchScreenRoute>(metadata = noAnimationMetadata) {
        val viewModel = koinViewModel<BenchViewModel>()
        BenchScreen(viewModel = viewModel)
    }

    // ── Pushed destinations ─────────────────────────────────────────────────────

    // Add new screen entries below — generate_screen.sh inserts here.
}
