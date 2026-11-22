package dev.counterproof.app.presentation.screens.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bench_empty_description
import dev.counterproof.app.generated.resources.bench_empty_title
import dev.counterproof.app.generated.resources.bench_loading
import dev.counterproof.app.generated.resources.title_screen_bench
import dev.counterproof.app.presentation.components.common.BenchKeyAction
import dev.counterproof.app.presentation.components.common.LocalTextEntryGate
import dev.counterproof.app.presentation.components.common.PlaceholderPane
import dev.counterproof.app.presentation.components.common.TextEntryGate
import dev.counterproof.app.presentation.components.common.benchKeyMap
import dev.counterproof.app.presentation.components.replay.traceActionFor
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.CapsuleScreenRoute
import dev.counterproof.app.presentation.navigation.DocketScreenRoute
import dev.counterproof.app.presentation.navigation.LineageScreenRoute
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.navigation.LocalNavigator
import dev.counterproof.app.presentation.navigation.ReplayScreenRoute
import dev.counterproof.app.presentation.navigation.RulingsScreenRoute
import dev.counterproof.app.presentation.navigation.TelemetryScreenRoute
import dev.counterproof.app.presentation.navigation.TunnelScreenRoute
import dev.counterproof.app.presentation.navigation.rememberInspectorRouter
import dev.counterproof.app.presentation.screens.capsule.CapsulePanel
import dev.counterproof.app.presentation.screens.capsule.CapsuleViewModel
import dev.counterproof.app.presentation.screens.debrief.DebriefPanel
import dev.counterproof.app.presentation.screens.debrief.DebriefViewModel
import dev.counterproof.app.presentation.screens.rulings.RulingsPanel
import dev.counterproof.app.presentation.screens.rulings.RulingsViewModel
import dev.counterproof.app.presentation.screens.telemetry.LocalModalSheetGate
import dev.counterproof.app.presentation.screens.tunnel.TunnelPanel
import dev.counterproof.app.presentation.screens.tunnel.TunnelViewModel
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BenchScreen(
    viewModel: BenchViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val navigator = LocalNavigator.current
    val router = rememberInspectorRouter()
    val windowClass = LocalAppWindowClass.current
    val currentWindowClass by rememberUpdatedState(windowClass)
    // The Debrief sheet (Compact and Medium); Expanded shows the Debrief in the Inspector instead.
    var debriefSheet by rememberSaveable { mutableStateOf<String?>(null) }
    // The telemetry consent sheet waits while the Debrief sheet is open.
    val sheetGate = LocalModalSheetGate.current
    val debriefOpen = debriefSheet != null
    DisposableEffect(sheetGate, debriefOpen) {
        sheetGate.blocked = debriefOpen
        onDispose { sheetGate.blocked = false }
    }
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

                is BenchEffect.OpenReplay -> navigator.navigate(ReplayScreenRoute(effect.witnessId, effect.initialStep))

                is BenchEffect.OpenRulings -> navigator.navigate(RulingsScreenRoute(effect.caseId))

                is BenchEffect.OpenTunnel -> navigator.navigate(TunnelScreenRoute(effect.caseId))

                is BenchEffect.OpenLineage -> navigator.navigate(LineageScreenRoute(effect.caseId))

                is BenchEffect.OpenDebrief -> if (currentWindowClass != AppWindowClass.Expanded) debriefSheet = effect.sessionId

                // An empty id is Import mode, which is always pushed.
                is BenchEffect.OpenCapsule -> router.open(CapsuleScreenRoute(effect.capsuleId))

                BenchEffect.OpenTelemetry -> navigator.navigate(TelemetryScreenRoute)

                is BenchEffect.Message -> AppGlobalUiState.showUiMessage(UiMessage.Message(effect.text))
            }
        }
    }

    val slots = remember(viewModel) {
        BenchInspectorSlots(
            debrief = { sessionId ->
                val debrief = koinViewModel<DebriefViewModel>(key = "debrief:$sessionId", parameters = { parametersOf(sessionId) })
                DebriefPanel(
                    viewModel = debrief,
                    onClose = { viewModel.onUiEvent(BenchUiEvent.InspectorSelected(InspectorTab.Moves)) },
                    windowClass = AppWindowClass.Compact, // the Inspector pane is narrow: one column
                    modifier = Modifier.fillMaxSize(),
                )
            },
            capsule = { capsuleId ->
                val capsule = koinViewModel<CapsuleViewModel>(key = "capsule:$capsuleId", parameters = { parametersOf(capsuleId) })
                CapsulePanel(viewModel = capsule, onShowBench = {})
            },
            rulings = { caseId ->
                val rulings = koinViewModel<RulingsViewModel>(key = "rulings:$caseId", parameters = { parametersOf(caseId) })
                RulingsPanel(viewModel = rulings)
            },
            tunnel = { caseId ->
                val tunnel = koinViewModel<TunnelViewModel>(key = "tunnel:$caseId", parameters = { parametersOf(caseId) })
                // A sealed recipe shows in the Inspector's Capsule tab (Expanded is the only host of this panel).
                TunnelPanel(viewModel = tunnel, onOpenCapsule = { router.open(CapsuleScreenRoute(it)) })
            },
        )
    }

    BenchScreen(
        modifier = modifier.fillMaxSize(),
        uiState = uiState,
        onUiEvent = viewModel::onUiEvent,
        windowClass = windowClass,
        inspectorSlots = slots,
        onOpenPuzzles = { navigator.switchToTab(DocketScreenRoute) },
    )

    debriefSheet?.let { sessionId ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { debriefSheet = null },
            sheetState = sheetState,
            containerColor = BenchTokens.Surface,
        ) {
            val debrief = koinViewModel<DebriefViewModel>(key = "debrief:$sessionId", parameters = { parametersOf(sessionId) })
            DebriefPanel(
                viewModel = debrief,
                onClose = { debriefSheet = null },
                windowClass = AppWindowClass.Compact,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            )
        }
    }
}

/**
 * Pure overload for `@Preview`, store screenshots and headless UI tests. [windowClass] picks the layout
 * ([BenchCompact], [BenchMedium] or [BenchExpanded]); the keyboard map is installed on the root.
 *
 * The Bot Match reuses it as its content: [title] replaces the puzzle title, [onBack] adds a back arrow, and [dockHeader]
 * (the opponent strip) is drawn under the header. [onOpenPuzzles] adds the `‹ Puzzles` shortcut to the header.
 */
@Composable
fun BenchScreen(
    uiState: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
    inspectorSlots: BenchInspectorSlots = BenchInspectorSlots(),
    title: String? = null,
    onBack: (() -> Unit)? = null,
    dockHeader: DockHeader? = null,
    onOpenPuzzles: (() -> Unit)? = null,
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
    // Text fields in the Inspector (the ruling card's expected output, the capsule token) take every key while focused.
    val textEntry = remember { TextEntryGate() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val chrome = ArenaChrome(title = title, onBack = onBack, onOpenPuzzles = onOpenPuzzles)
    CompositionLocalProvider(LocalTextEntryGate provides textEntry) {
        Box(
            modifier = modifier
                .background(BenchTokens.Surface)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Vertical))
                .focusRequester(focus)
                .focusable()
                .ghostTakeOver(active = uiState.ghost != null) { onUiEvent(BenchUiEvent.GhostSkipped) }
                .benchKeyMap(textEntry) { action -> handleKey(action, state, windowClass, onUiEvent) },
            contentAlignment = Alignment.TopStart,
        ) {
            when (windowClass) {
                AppWindowClass.Compact -> BenchCompact(uiState, onUiEvent, dockHeader = dockHeader, chrome = chrome)
                AppWindowClass.Medium -> BenchMedium(uiState, onUiEvent, dockHeader = dockHeader, chrome = chrome)
                AppWindowClass.Expanded -> BenchExpanded(uiState, onUiEvent, slots = inspectorSlots, dockHeader = dockHeader, chrome = chrome)
            }
        }
    }
}

/**
 * While a ghost replay is on the Bench, any press (touch, mouse button, pen) or key takes over: [onTakeOver] runs first,
 * in the Initial pass and without consuming anything, so the same gesture or key still reaches the builder and the key
 * map and starts the user's own edit.
 */
private fun Modifier.ghostTakeOver(active: Boolean, onTakeOver: () -> Unit): Modifier = if (!active) {
    this
} else {
    this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press) onTakeOver()
                }
            }
        }
        .onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) onTakeOver()
            false
        }
}

/**
 * Maps a keyboard action to a Bench event; trace keys act on the recorded trace when there is one. While the Expanded
 * Inspector shows the Rulings, S and D belong to the ruling deck (neither, right block) and pass through.
 */
private fun handleKey(action: BenchKeyAction, state: BenchUiState, windowClass: AppWindowClass, onUiEvent: (BenchUiEvent) -> Unit): Boolean {
    val deckKeys = windowClass == AppWindowClass.Expanded && state.inspector == InspectorTab.Rulings && state.isArbitrate
    if (deckKeys && (action == BenchKeyAction.Seal || action == BenchKeyAction.JumpToSplit)) return false
    val event = when (action) {
        BenchKeyAction.Run -> BenchUiEvent.RunPressed
        BenchKeyAction.Reduce -> BenchUiEvent.ReducePressed
        BenchKeyAction.Seal -> BenchUiEvent.SealPressed(windowClass)
        BenchKeyAction.ImportCapsule -> BenchUiEvent.ImportCapsule
        BenchKeyAction.ExportTelemetry -> BenchUiEvent.OpenTelemetry
        BenchKeyAction.Undo -> BenchUiEvent.Undo
        BenchKeyAction.Redo -> BenchUiEvent.Redo
        BenchKeyAction.Fuzz -> if (state.isArbitrate) BenchUiEvent.ToggleFuzz(windowClass) else null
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

@Preview(widthDp = 720, heightDp = 900)
@Composable
private fun BenchScreenMediumPreview() {
    AppTheme(isDarkMode = true) {
        BenchScreen(uiState = BenchPreviewData.split, onUiEvent = {}, windowClass = AppWindowClass.Medium)
    }
}

@Preview(widthDp = 1380, heightDp = 900)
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
