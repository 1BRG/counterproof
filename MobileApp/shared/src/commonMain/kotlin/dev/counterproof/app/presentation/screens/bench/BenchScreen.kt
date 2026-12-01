package dev.counterproof.app.presentation.screens.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.nav_back_to_puzzles
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.generated.resources.solve_meta
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.components.common.BenchKeyAction
import dev.counterproof.app.presentation.components.common.LocalTextEntryGate
import dev.counterproof.app.presentation.components.common.TextEntryGate
import dev.counterproof.app.presentation.components.common.benchKeyMap
import dev.counterproof.app.presentation.components.guide.LocalTourActive
import dev.counterproof.app.presentation.components.replay.traceActionFor
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.CapsuleScreenRoute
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
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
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
    onNavigateToPuzzles: () -> Unit = {},
    onStartRace: ((caseId: String, proberId: String) -> Unit)? = null,
    onAskBugHunter: ((caseId: String) -> Unit)? = null,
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
    // The guided tour takes over from the intro ghost: skipping it stops the replay and resets the opening puzzle. It
    // runs again if a still-loading ghost appears mid-tour (a skip with no ghost playing changes nothing).
    val tourActive = LocalTourActive.current
    val ghostPlaying = uiState.ghost != null
    LaunchedEffect(tourActive, ghostPlaying) { if (tourActive) viewModel.onUiEvent(BenchUiEvent.GhostSkipped) }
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

    // Sound cues follow the state (every value the flow delivers, not only the composed ones); see BenchSoundTracker.
    val sound = LocalStudioSound.current
    LaunchedEffect(viewModel, sound) {
        val tracker = BenchSoundTracker()
        viewModel.uiState.collect { state -> tracker.next(state).forEach(sound::play) }
    }

    val slots = remember(viewModel) {
        BenchInspectorSlots(
            debrief = { sessionId ->
                val debrief = koinViewModel<DebriefViewModel>(key = "debrief:$sessionId", parameters = { parametersOf(sessionId) })
                DebriefPanel(
                    viewModel = debrief,
                    onClose = { viewModel.onUiEvent(BenchUiEvent.InspectorSelected(InspectorTab.Trace)) },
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
        onNavigateToPuzzles = onNavigateToPuzzles,
        onStartRace = onStartRace,
        onAskBugHunter = onAskBugHunter,
    )

    debriefSheet?.let { sessionId ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { debriefSheet = null },
            sheetState = sheetState,
            containerColor = CounterproofColors.bgSurface,
            // No sheet-level insets: Material's default pads the content by the status-bar inset left over after the
            // sheet's offset, so a tall sheet dragged into the status-bar band changes its own height, which moves its
            // Expanded anchor, which changes the offset again: a continuous bounce. The content clears the navigation
            // bar itself, at the end of its scroll.
            contentWindowInsets = { WindowInsets(0) },
        ) {
            val debrief = koinViewModel<DebriefViewModel>(key = "debrief:$sessionId", parameters = { parametersOf(sessionId) })
            DebriefPanel(
                viewModel = debrief,
                onClose = { debriefSheet = null },
                windowClass = AppWindowClass.Compact,
                // A fixed 90 % height: one stable Expanded anchor well below the status bar (loading, results and
                // drags never resize the sheet), and the column scrolls inside it.
                modifier = Modifier.fillMaxWidth().fillMaxHeight(DEBRIEF_SHEET_HEIGHT).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            )
        }
    }
}

/**
 * Pure overload for `@Preview`, store screenshots and headless UI tests. [windowClass] picks the layout ([BenchCompact],
 * [BenchMedium] or [BenchExpanded]); the keyboard map is installed on the root (`⌘J` toggles the Desktop Trace drawer,
 * `⌘K` opens the quick actions, Esc closes whatever floats).
 *
 * The phone top bar's `←` calls [onBack] when given (the Bout) and [onNavigateToPuzzles] otherwise; with no puzzle open
 * the screen offers `Browse Puzzles`. The `⋯` menu offers `Match vs Bot` ([onStartRace]) and `Ask Bug Hunter AI`
 * ([onAskBugHunter]) when the shell wires them.
 *
 * The match vs a bot reuses it as its content: [title] replaces the puzzle title, [onBack] leaves the match, and
 * [dockHeader] (the opponent strip) is mounted above the input stage. [demotePrimaryCta] draws the dock's CTA tonal
 * when the caller shows the screen's one warm-white action elsewhere (the settled match's `Done`); the dock demotes
 * itself the same way while the Desktop drawer shows Results or Proof.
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
    onNavigateToPuzzles: () -> Unit = {},
    onStartRace: ((caseId: String, proberId: String) -> Unit)? = null,
    onAskBugHunter: ((caseId: String) -> Unit)? = null,
    demotePrimaryCta: Boolean = false,
) {
    val case = uiState.case
    if (case == null) {
        CompositionLocalProvider(LocalAppWindowClass provides windowClass) {
            BenchEmptyState(uiState, onBrowse = onNavigateToPuzzles, modifier = modifier)
        }
        return
    }

    val state by rememberUpdatedState(uiState)
    val focus = remember { FocusRequester() }
    // Text fields in the side panel (the vote card's expected output, the proof token) take every key while focused.
    val textEntry = remember { TextEntryGate() }
    var overlay by rememberSaveable { mutableStateOf(BenchOverlay.None) }
    // Every puzzle (from the Docket, the Daily or a match vs a bot) opens with the Trace drawer collapsed to its
    // `▲ Trace · ⌘J` strip; it opens itself only when an outcome lands in it (Results once a session concludes, Proof
    // once one is saved), or when it already holds one. A fresh outcome on the tab already showing (another session,
    // another proof) reopens a drawer the user collapsed too.
    val tabNow = drawerTab(uiState)
    val outcome = Triple(tabNow, uiState.lastSessionId, uiState.lastCapsuleId)
    var drawerOpen by rememberSaveable(case.id, case.claim) { mutableStateOf(tabNow != InspectorTab.Trace) }
    var lastOutcome by remember(case.id, case.claim) { mutableStateOf(outcome) }
    LaunchedEffect(outcome) {
        if (outcome != lastOutcome) {
            lastOutcome = outcome
            if (tabNow != InspectorTab.Trace) drawerOpen = true
        }
    }
    // The Hint's Step 2 stays folded until asked for, then stays open for the rest of this puzzle.
    var hintStep2Shown by rememberSaveable(case.id) { mutableStateOf(false) }
    // The guided tour closes any popover and holds the keyboard until it ends.
    val tourActive = LocalTourActive.current
    LaunchedEffect(tourActive) { if (tourActive) overlay = BenchOverlay.None }
    // Back on the workspace (an overlay closed, the tour ended): take the keyboard again.
    LaunchedEffect(overlay, tourActive) { if (overlay == BenchOverlay.None && !tourActive) runCatching { focus.requestFocus() } }

    val chrome = SolveChrome(
        title = title ?: case.title,
        onBack = onBack ?: onNavigateToPuzzles,
        backLabel = stringResource(if (onBack != null) Res.string.solve_back else Res.string.nav_back_to_puzzles),
        desktopBack = onBack != null,
        open = { overlay = it },
        drawerOpen = drawerOpen,
        toggleDrawer = { drawerOpen = !drawerOpen },
        openDrawer = { drawerOpen = true },
        showTrace = {
            drawerOpen = true
            onUiEvent(BenchUiEvent.InspectorSelected(InspectorTab.Trace))
        },
        // The tab may already be Results (a concluded session the user collapsed), so the tab-change effect above
        // would not reopen it: expand explicitly. Medium and phone keep the Debrief sheet.
        showResults = {
            if (windowClass == AppWindowClass.Expanded) drawerOpen = true
            onUiEvent(BenchUiEvent.OpenDebrief(windowClass))
        },
        // One warm-white CTA per viewport: the caller's (a settled match's Done), or the open drawer's Results / Proof
        // (`Next Puzzle`, `Save .cproof File`) outrank the dock's.
        demotePrimaryCta = demotePrimaryCta || (windowClass != AppWindowClass.Compact && drawerOpen && drawerTab(uiState) != InspectorTab.Trace),
        inBout = dockHeader != null,
        hintStep2Shown = hintStep2Shown,
        showHintStep2 = { hintStep2Shown = true },
    )
    val meta = stringResource(Res.string.solve_meta, stringResource(modeName(case.claim)), case.resilience)

    CompositionLocalProvider(LocalTextEntryGate provides textEntry, LocalAppWindowClass provides windowClass) {
        Box(
            modifier
                .fillMaxSize()
                .background(CounterproofColors.bgCanvas)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .focusRequester(focus)
                .focusable()
                .ghostTakeOver(active = uiState.ghost != null) { onUiEvent(BenchUiEvent.GhostSkipped) }
                .onPreviewKeyEvent { event ->
                    val dismiss = event.type == KeyEventType.KeyDown && event.key == Key.Escape && (overlay != BenchOverlay.None || state.panel == BenchPanel.Trace)
                    if (dismiss) {
                        if (overlay != BenchOverlay.None) overlay = BenchOverlay.None else onUiEvent(BenchUiEvent.PanelSelected(BenchPanel.Probe))
                    }
                    dismiss
                }
                .benchKeyMap(textEntry) { action ->
                    when (action) {
                        BenchKeyAction.ToggleDrawer -> {
                            if (windowClass == AppWindowClass.Compact) return@benchKeyMap false
                            drawerOpen = !drawerOpen
                            true
                        }

                        BenchKeyAction.QuickActions -> {
                            overlay = if (overlay == BenchOverlay.QuickActions) BenchOverlay.None else BenchOverlay.QuickActions
                            true
                        }

                        else -> handleKey(action, state, windowClass, onUiEvent)
                    }
                },
        ) {
            when (windowClass) {
                AppWindowClass.Compact -> BenchCompact(uiState, onUiEvent, chrome, dockHeader = dockHeader)
                AppWindowClass.Medium -> BenchMedium(uiState, onUiEvent, chrome, slots = inspectorSlots, dockHeader = dockHeader)
                AppWindowClass.Expanded -> BenchExpanded(uiState, onUiEvent, chrome, meta, slots = inspectorSlots, dockHeader = dockHeader)
            }
            BenchOverlays(
                state = uiState,
                onUiEvent = onUiEvent,
                windowClass = windowClass,
                overlay = overlay,
                onDismiss = { overlay = BenchOverlay.None },
                chrome = chrome,
                inBout = dockHeader != null,
                onStartRace = onStartRace,
                onAskBugHunter = onAskBugHunter,
            )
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
 * Maps a keyboard action to a Bench event; trace keys act on the recorded trace when there is one. On Desktop a Compare
 * & Vote puzzle always shows its Votes in the side panel, so S and D belong to the vote deck (neither, right block) and
 * pass through.
 */
private fun handleKey(action: BenchKeyAction, state: BenchUiState, windowClass: AppWindowClass, onUiEvent: (BenchUiEvent) -> Unit): Boolean {
    val deckKeys = windowClass == AppWindowClass.Expanded && state.isArbitrate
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
    CounterproofPreviewTheme {
        BenchScreen(uiState = BenchPreviewData.empty, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun BenchScreenGaugePreview() {
    CounterproofPreviewTheme {
        BenchScreen(uiState = BenchPreviewData.gauge, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun BenchScreenGraphPhonePreview() {
    CounterproofPreviewTheme {
        BenchScreen(uiState = BenchPreviewData.graph, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1376, heightDp = 900)
@Composable
private fun BenchScreenGraphDesktopPreview() {
    CounterproofPreviewTheme {
        BenchScreen(uiState = BenchPreviewData.graph, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview(widthDp = 720, heightDp = 900)
@Composable
private fun BenchScreenMediumPreview() {
    CounterproofPreviewTheme {
        BenchScreen(uiState = BenchPreviewData.split, onUiEvent = {}, windowClass = AppWindowClass.Medium)
    }
}

@Preview(widthDp = 1440, heightDp = 900)
@Composable
private fun BenchScreenExpandedPreview() {
    CounterproofPreviewTheme {
        BenchScreen(uiState = BenchPreviewData.split, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "01-bench-split")
@Composable
private fun BenchSplitStoreScreenshot_Phone_en() {
    CounterproofPreviewTheme {
        BenchScreen(uiState = BenchPreviewData.split, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "01-bench-split")
@Composable
private fun BenchSplitStoreScreenshot_Tablet_en() {
    CounterproofPreviewTheme {
        BenchScreen(uiState = BenchPreviewData.split, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "03-reduction")
@Composable
private fun BenchReductionStoreScreenshot_Phone_en() {
    CounterproofPreviewTheme {
        BenchScreen(uiState = BenchPreviewData.reduction, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

/** The phone Results sheet's share of the window height (its single Expanded anchor sits at the remaining 10 %). */
private const val DEBRIEF_SHEET_HEIGHT = 0.9f
