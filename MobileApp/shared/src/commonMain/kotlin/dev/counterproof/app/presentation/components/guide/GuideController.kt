package dev.counterproof.app.presentation.components.guide

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** Whether the How It Works guide is open. Owned by the app root, which draws the [GuideSheet] over everything. */
@Stable
class GuideController {
    var isOpen: Boolean by mutableStateOf(false)
        private set

    fun open() {
        isOpen = true
    }

    fun close() {
        isOpen = false
    }
}

/**
 * The guide's entry actions, offered to every surface that links to it (the rail, the Solve `⋯` and `⌘K` menus,
 * Settings) without threading callbacks through each screen. [replayTour] runs the Quick Overview; [startTour] runs any
 * [TourKind] (the guide's chapter pills), and by default falls back to [replayTour].
 */
class GuideActions(
    val openGuide: () -> Unit,
    val replayTour: () -> Unit,
    val startTour: (TourKind) -> Unit = { replayTour() },
)

/** The app root's [GuideActions]; no-ops outside it (previews and tests). */
val LocalGuideActions = staticCompositionLocalOf { GuideActions(openGuide = {}, replayTour = {}) }
