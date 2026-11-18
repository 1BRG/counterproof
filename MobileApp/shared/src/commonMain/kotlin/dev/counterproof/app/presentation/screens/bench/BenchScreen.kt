package dev.counterproof.app.presentation.screens.bench

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bench_empty_description
import dev.counterproof.app.generated.resources.bench_empty_title
import dev.counterproof.app.generated.resources.bench_loading
import dev.counterproof.app.generated.resources.title_screen_bench
import dev.counterproof.app.presentation.components.common.BenchKeyAction
import dev.counterproof.app.presentation.components.common.PlaceholderPane
import dev.counterproof.app.presentation.components.common.benchKeyMap
import dev.counterproof.app.presentation.components.replay.traceActionFor
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.navigation.LocalNavigator
import dev.counterproof.app.presentation.navigation.ReplayScreenRoute
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import org.jetbrains.compose.resources.stringResource

@Composable
fun BenchScreen(
    viewModel: BenchViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val navigator = LocalNavigator.current
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is BenchEffect.Haptic -> haptics.performHapticFeedback(
                    when (effect.kind) {
                        HapticKind.GateTick -> HapticFeedbackType.SegmentTick
                        HapticKind.SplitConfirm -> HapticFeedbackType.Confirm
                        HapticKind.ContractReject -> HapticFeedbackType.Reject
                    },
                )

                is BenchEffect.OpenReplay -> navigator.navigate(ReplayScreenRoute(effect.witnessId))

                // Debrief and Capsule routes land in Epic 7; messages get a snackbar with them.
                is BenchEffect.OpenDebrief, is BenchEffect.OpenCapsule, is BenchEffect.Message -> Unit
            }
        }
    }

    BenchScreen(
        modifier = modifier.fillMaxSize(),
        uiState = uiState,
        onUiEvent = viewModel::onUiEvent,
        windowClass = LocalAppWindowClass.current,
    )
}

/**
 * Pure overload for `@Preview`, store screenshots and headless UI tests. [windowClass] picks the layout
 * ([BenchCompact], [BenchMedium] or [BenchExpanded]); the keyboard map is installed on the root.
 */
@Composable
fun BenchScreen(
    uiState: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val case = uiState.case
    if (case == null) {
        PlaceholderPane(
            modifier = modifier,
            title = stringResource(Res.string.title_screen_bench),
            heading = when {
                uiState.loading -> stringResource(Res.string.bench_loading)
                uiState.error != null -> uiState.error
                else -> stringResource(Res.string.bench_empty_title)
            },
            description = if (uiState.loading || uiState.error != null) "" else stringResource(Res.string.bench_empty_description),
        )
        return
    }

    val state by rememberUpdatedState(uiState)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    ScreenWithToolbar(
        modifier = modifier
            .focusRequester(focus)
            .focusable()
            .benchKeyMap { action -> handleKey(action, state, onUiEvent) },
        title = case.title,
        includeBottomInsets = true,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
            when (windowClass) {
                AppWindowClass.Compact -> BenchCompact(uiState, onUiEvent)
                AppWindowClass.Medium -> BenchMedium(uiState, onUiEvent)
                AppWindowClass.Expanded -> BenchExpanded(uiState, onUiEvent)
            }
        }
    }
}

/** Maps a keyboard action to a Bench event; trace keys act on the recorded trace when there is one. */
private fun handleKey(action: BenchKeyAction, state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit): Boolean {
    val event = when (action) {
        BenchKeyAction.Run -> BenchUiEvent.RunPressed
        BenchKeyAction.Reduce -> BenchUiEvent.ReducePressed
        BenchKeyAction.Seal -> BenchUiEvent.SealPressed
        BenchKeyAction.Undo -> BenchUiEvent.Undo
        BenchKeyAction.Redo -> BenchUiEvent.Redo
        BenchKeyAction.Fuzz -> BenchUiEvent.ToggleFuzz
        BenchKeyAction.Brushes -> BenchUiEvent.PanelSelected(BenchPanel.Probe)
        is BenchKeyAction.ToggleLane -> if (action.lane < state.lanes.size) BenchUiEvent.LaneVisibilityToggled(action.lane) else null
        else -> state.trace?.let { traceActionFor(action, it) }?.toBenchEvent()
    } ?: return false
    onUiEvent(event)
    return true
}

@Preview
@Composable
private fun BenchScreenEmptyPreview() {
    AppTheme(isDarkMode = true) {
        BenchScreen(uiState = BenchPreviewData.empty, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun BenchScreenGaugePreview() {
    AppTheme(isDarkMode = true) {
        BenchScreen(uiState = BenchPreviewData.gauge, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1280, heightDp = 800)
@Composable
private fun BenchScreenExpandedPreview() {
    AppTheme(isDarkMode = true) {
        BenchScreen(uiState = BenchPreviewData.split, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "01-bench-split")
@Composable
private fun BenchSplitStoreScreenshot_Phone_en() {
    AppTheme(isDarkMode = true) {
        BenchScreen(uiState = BenchPreviewData.split, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "01-bench-split")
@Composable
private fun BenchSplitStoreScreenshot_Tablet_en() {
    AppTheme(isDarkMode = true) {
        BenchScreen(uiState = BenchPreviewData.split, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "03-reduction")
@Composable
private fun BenchReductionStoreScreenshot_Phone_en() {
    AppTheme(isDarkMode = true) {
        BenchScreen(uiState = BenchPreviewData.reduction, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
