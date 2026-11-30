package dev.counterproof.app.presentation.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.usecase.CapsuleCheck
import dev.counterproof.app.domain.usecase.VerifyCapsuleUseCase
import dev.counterproof.app.domain.usecase.capsulePlatformName
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.presentation.components.guide.GuideController
import dev.counterproof.app.presentation.components.guide.LocalGuideActions
import dev.counterproof.app.presentation.components.guide.TourController
import dev.counterproof.app.presentation.components.guide.TourRouteHost
import dev.counterproof.app.presentation.screens.agentrun.AgentRunScreen
import dev.counterproof.app.presentation.screens.agentrun.AgentRunViewModel
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchViewModel
import dev.counterproof.app.presentation.screens.bout.BoutScreen
import dev.counterproof.app.presentation.screens.bout.BoutViewModel
import dev.counterproof.app.presentation.screens.capsule.CapsuleScreen
import dev.counterproof.app.presentation.screens.capsule.CapsuleViewModel
import dev.counterproof.app.presentation.screens.debrief.DebriefScreen
import dev.counterproof.app.presentation.screens.debrief.DebriefViewModel
import dev.counterproof.app.presentation.screens.distill.DistillScreen
import dev.counterproof.app.presentation.screens.distill.DistillViewModel
import dev.counterproof.app.presentation.screens.docket.DocketScreen
import dev.counterproof.app.presentation.screens.docket.DocketViewModel
import dev.counterproof.app.presentation.screens.foundry.FoundryScreen
import dev.counterproof.app.presentation.screens.foundry.FoundryViewModel
import dev.counterproof.app.presentation.screens.importdata.ImportDataScreen
import dev.counterproof.app.presentation.screens.importdata.ImportDataViewModel
import dev.counterproof.app.presentation.screens.lab.LabScreen
import dev.counterproof.app.presentation.screens.lab.LabViewModel
import dev.counterproof.app.presentation.screens.ledger.LedgerScreen
import dev.counterproof.app.presentation.screens.ledger.LedgerViewModel
import dev.counterproof.app.presentation.screens.lineage.LineageScreen
import dev.counterproof.app.presentation.screens.lineage.LineageViewModel
import dev.counterproof.app.presentation.screens.replay.ReplayScreen
import dev.counterproof.app.presentation.screens.replay.ReplayViewModel
import dev.counterproof.app.presentation.screens.rulings.RulingsScreen
import dev.counterproof.app.presentation.screens.rulings.RulingsViewModel
import dev.counterproof.app.presentation.screens.settings.SettingsScreen
import dev.counterproof.app.presentation.screens.settings.SettingsViewModel
import dev.counterproof.app.presentation.screens.telemetry.LocalModalSheetGate
import dev.counterproof.app.presentation.screens.telemetry.ModalSheetGate
import dev.counterproof.app.presentation.screens.telemetry.TelemetryConsentHost
import dev.counterproof.app.presentation.screens.telemetry.TelemetryConsentViewModel
import dev.counterproof.app.presentation.screens.telemetry.TelemetryScreen
import dev.counterproof.app.presentation.screens.telemetry.TelemetryViewModel
import dev.counterproof.app.presentation.screens.tunnel.TunnelScreen
import dev.counterproof.app.presentation.screens.tunnel.TunnelViewModel
import dev.counterproof.app.presentation.theme.CounterproofTheme
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.IncomingCapsuleBus
import dev.counterproof.app.util.UiMessage
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** The Koin stand-in for "no initial Replay step" (Koin parameters cannot be null). */
const val NO_STEP: Long = -1L

/** Access the [Navigator] from any screen without threading it through every composable. */
val LocalNavigator = compositionLocalOf<Navigator> { error("No Navigator provided") }

// Top-level switches should be instant — no enter/exit animation (unlike pushes, which animate).
private val noAnimationTransition = EnterTransition.None togetherWith ExitTransition.None
private val noAnimationMetadata =
    NavDisplay.transitionSpec { noAnimationTransition } +
        NavDisplay.popTransitionSpec { noAnimationTransition } +
        NavDisplay.predictivePopTransitionSpec { noAnimationTransition }

/**
 * Phone Solve reclaims the 64 dp bottom bar: `BenchScreen` has its own `←` back chevron to Puzzles (and `Browse
 * Puzzles` when nothing is open), so a phone user is never stranded. The Desktop / tablet rail stays.
 */
internal const val HIDE_BOTTOM_BAR_WHILE_SOLVING: Boolean = true

// Top-level destinations, in nav-chrome order.
private val TOP_LEVEL_ROUTES: Set<TopLevelScreenRoute> = TopLevelNavItems.mapTo(linkedSetOf()) { it.route }

/**
 * The single nav host: owns the [Navigator], renders the current back stack via [NavDisplay], and frames it in the
 * [AdaptiveNavChrome] for [windowClass] under [CounterproofTheme]. Starts on Solve; there is no onboarding route.
 * A [tour] gets this host's [Navigator] to move between tabs while it runs; a [guide] is told which screen is on top,
 * so How It Works opens on the tab that explains it.
 */
@Composable
fun AppNavigation(
    windowClass: AppWindowClass,
    sheetGate: ModalSheetGate = remember { ModalSheetGate() },
    tour: TourController? = null,
    guide: GuideController? = null,
) {
    val navigationState = rememberNavigationState(
        startRoute = BenchScreenRoute,
        topLevelRoutes = TOP_LEVEL_ROUTES,
        primaryTopLevelRoute = BenchScreenRoute,
    )
    val navigator = remember(navigationState) { Navigator(navigationState) }

    val entryProvider = remember(navigator) { entryProvider { screens(navigator) } }

    if (tour != null) {
        DisposableEffect(tour, navigator) {
            tour.bindRouteHost(NavigatorTourRouteHost(navigator))
            onDispose { tour.bindRouteHost(null) }
        }
    }

    // Capsules from outside the app (Android share intent or opened file, desktop File menu): verify, store, show.
    val verifyCapsule = koinInject<VerifyCapsuleUseCase>()
    LaunchedEffect(navigator, verifyCapsule) {
        IncomingCapsuleBus.tokens.collect { raw ->
            val check = verifyCapsule.importAndVerify(raw, capsulePlatformName())
            val capsuleId = (check.getOrNull() as? CapsuleCheck.Checked)?.capsule?.id
            if (capsuleId != null) {
                navigator.navigate(CapsuleScreenRoute(capsuleId))
            } else {
                val reason = when (val c = check.getOrNull()) {
                    is CapsuleCheck.Rejected -> CapsuleCodec.describe(c.error)
                    else -> check.exceptionOrNull()?.message ?: "The capsule could not be imported."
                }
                AppGlobalUiState.showUiMessage(UiMessage.Message(reason))
                navigator.navigate(CapsuleScreenRoute(""))
            }
        }
    }

    // The one-time telemetry consent sheet: only over a top-level screen, never on top of the Bench's Debrief sheet or
    // the How It Works guide ([sheetGate] is the app root's when it draws the guide).
    val consent = koinViewModel<TelemetryConsentViewModel>()

    val guideActions = LocalGuideActions.current

    CompositionLocalProvider(LocalNavigator provides navigator, LocalModalSheetGate provides sheetGate) {
        val top = navigationState.currentBackstack.lastOrNull()
        SideEffect { guide?.updateRoute(top) }
        CounterproofTheme {
            AdaptiveNavChrome(
                windowClass = windowClass,
                items = TopLevelNavItems,
                selectedIndex = TopLevelNavItems.indexOfFirst { it.route == navigationState.topLevelRoute },
                onSelect = { index -> navigator.switchToTab(TopLevelNavItems[index].route) },
                onOpenSettings = { if (navigationState.currentBackstack.lastOrNull() !is SettingsScreenRoute) navigator.navigate(SettingsScreenRoute) },
                onOpenGuide = guideActions.openGuide,
                // Pushed full-screen routes hide the Compact bottom bar; the rail stays.
                hideBottomBar = top !is TopLevelScreenRoute || (HIDE_BOTTOM_BAR_WHILE_SOLVING && top is BenchScreenRoute),
                settingsSelected = top is SettingsScreenRoute,
                showPhoneSettingsAction = top is LedgerScreenRoute || top is LabScreenRoute,
            ) {
                NavDisplay(
                    entries = navigationState.toDecoratedEntries(entryProvider),
                    onBack = { navigator.goBack() },
                )
            }
            TelemetryConsentHost(
                viewModel = consent,
                allowed = navigationState.currentBackstack.lastOrNull() is TopLevelScreenRoute && !sheetGate.isBlocked,
            )
        }
    }
}

/**
 * The tour's view of the [Navigator]: tab switches keep every tab's back stack, and a Settings screen the tour was
 * started from is set aside (so the tab's own screen shows under the spotlight) and pushed back at the end.
 */
private class NavigatorTourRouteHost(private val navigator: Navigator) : TourRouteHost {
    override val currentTab: TopLevelScreenRoute? get() = navigator.state.topLevelRoute

    override val hasCovering: Boolean
        get() = navigator.state.currentBackstack.let { it.size > 1 && it.last() is SettingsScreenRoute }

    override fun showTab(route: TopLevelScreenRoute) = navigator.switchToTab(route)

    override fun takeCovering(): List<ScreenRoute> {
        val stack = navigator.state.currentBackstack
        val taken = mutableListOf<ScreenRoute>()
        while (stack.size > 1 && stack.last() is SettingsScreenRoute) taken.add(0, stack.removeAt(stack.lastIndex))
        return taken
    }

    override fun restore(tab: TopLevelScreenRoute, covering: List<ScreenRoute>) {
        navigator.switchToTab(tab)
        covering.forEach(navigator::add)
    }
}

// Maps each route to its screen. Every `entry<X>` wires the screen's navigation callbacks to the
// Navigator; ViewModels are obtained per-entry via koinViewModel<…>().
private fun EntryProviderScope<ScreenRoute>.screens(navigator: Navigator) {
    // ── Top-level (no animation when switching) ─────────────────────────────────

    entry<BenchScreenRoute>(metadata = noAnimationMetadata) {
        BenchScreen(
            viewModel = koinViewModel<BenchViewModel>(),
            onNavigateToPuzzles = { navigator.switchToTab(DocketScreenRoute) },
            onStartRace = { caseId, proberId -> navigator.navigate(BoutScreenRoute(caseId, proberId)) },
            onAskBugHunter = { caseId -> navigator.navigate(AgentRunScreenRoute(runId = "", caseId = caseId)) },
        )
    }

    entry<DocketScreenRoute>(metadata = noAnimationMetadata) {
        val router = rememberInspectorRouter()
        DocketScreen(
            viewModel = koinViewModel<DocketViewModel>(),
            onShowBench = { router.showBench() },
            onStartBotRace = { caseId, proberId -> navigator.navigate(BoutScreenRoute(caseId, proberId)) },
        )
    }

    entry<LedgerScreenRoute>(metadata = noAnimationMetadata) {
        // Debrief and Capsule land in the Bench Inspector on Expanded and are pushed otherwise; Import is always pushed.
        val router = rememberInspectorRouter()
        LedgerScreen(
            viewModel = koinViewModel<LedgerViewModel>(),
            onOpenDebrief = { router.open(DebriefScreenRoute(it)) },
            onOpenCapsule = { router.open(CapsuleScreenRoute(it)) },
            onImportCapsule = { navigator.navigate(CapsuleScreenRoute("")) },
            onOpenSuite = { caseId, suiteId -> navigator.navigate(DistillScreenRoute(caseId, suiteId)) },
        )
    }

    entry<LabScreenRoute>(metadata = noAnimationMetadata) {
        LabScreen(
            viewModel = koinViewModel<LabViewModel>(),
            onOpenRun = { navigator.navigate(AgentRunScreenRoute(runId = it)) },
            onStartAdversary = { navigator.navigate(AgentRunScreenRoute(runId = "", caseId = it)) },
            onOpenSettings = { navigator.navigate(SettingsScreenRoute) },
            onOpenFoundry = { navigator.navigate(FoundryScreenRoute) },
            onOpenTelemetry = { navigator.navigate(TelemetryScreenRoute) },
            onOpenImport = { navigator.navigate(ImportDataScreenRoute) },
        )
    }

    // ── Pushed destinations ─────────────────────────────────────────────────────

    entry<ReplayScreenRoute> { key ->
        // Koin parameters are non-null: a negative step means "no initial step".
        val viewModel = koinViewModel<ReplayViewModel>(parameters = { parametersOf(key.witnessId, key.initialStep ?: NO_STEP) })
        ReplayScreen(
            viewModel = viewModel,
            onBack = { navigator.goBack() },
            onAskDetective = { caseId, witnessId ->
                navigator.navigate(AgentRunScreenRoute(runId = "", caseId = caseId, witnessId = witnessId, agentKind = AgentKind.DETECTIVE.id))
            },
        )
    }

    entry<DebriefScreenRoute> { key ->
        val viewModel = koinViewModel<DebriefViewModel>(parameters = { parametersOf(key.sessionId) })
        DebriefScreen(viewModel = viewModel, onBack = { navigator.goBack() })
    }

    entry<CapsuleScreenRoute> { key ->
        val viewModel = koinViewModel<CapsuleViewModel>(parameters = { parametersOf(key.capsuleId) })
        val router = rememberInspectorRouter()
        CapsuleScreen(viewModel = viewModel, onBack = { navigator.goBack() }, onShowBench = { router.showBench() })
    }

    entry<RulingsScreenRoute> { key ->
        val viewModel = koinViewModel<RulingsViewModel>(parameters = { parametersOf(key.caseId) })
        RulingsScreen(viewModel = viewModel, onBack = { navigator.goBack() })
    }

    entry<DistillScreenRoute> { key ->
        // Koin parameters are non-null: an empty suite id means "distill now".
        val viewModel = koinViewModel<DistillViewModel>(parameters = { parametersOf(key.caseId, key.suiteId.orEmpty()) })
        DistillScreen(viewModel = viewModel, onBack = { navigator.goBack() })
    }

    entry<TunnelScreenRoute> { key ->
        val viewModel = koinViewModel<TunnelViewModel>(parameters = { parametersOf(key.caseId) })
        val router = rememberInspectorRouter()
        TunnelScreen(viewModel = viewModel, onBack = { navigator.goBack() }, onOpenCapsule = { router.open(CapsuleScreenRoute(it)) })
    }

    entry<BoutScreenRoute> { key ->
        val viewModel = koinViewModel<BoutViewModel>(parameters = { parametersOf(key.caseId, key.proberId) })
        // The Debrief of a Bout session is pushed on top of it (the Bout's Bench is not the Bench tab's).
        BoutScreen(viewModel = viewModel, onBack = { navigator.goBack() }, onOpenDebrief = { navigator.navigate(DebriefScreenRoute(it)) })
    }

    entry<LineageScreenRoute> { key ->
        val viewModel = koinViewModel<LineageViewModel>(parameters = { parametersOf(key.caseId) })
        val router = rememberInspectorRouter()
        LineageScreen(viewModel = viewModel, onBack = { navigator.goBack() }, onShowBench = { router.showBench() })
    }

    entry<SettingsScreenRoute> {
        val guide = LocalGuideActions.current
        SettingsScreen(
            viewModel = koinViewModel<SettingsViewModel>(),
            onBack = { navigator.goBack() },
            onOpenGuide = guide.openGuide,
            onReplayTour = guide.replayTour,
        )
    }

    entry<AgentRunScreenRoute> { key ->
        // Koin parameters are non-null: an empty case id means "open the stored run".
        val viewModel = koinViewModel<AgentRunViewModel>(
            parameters = { parametersOf(key.runId, key.caseId.orEmpty(), key.witnessId.orEmpty(), key.agentKind.orEmpty()) },
        )
        val router = rememberInspectorRouter()
        AgentRunScreen(
            viewModel = viewModel,
            onBack = { navigator.goBack() },
            onOpenReplay = { witnessId, step -> router.open(ReplayScreenRoute(witnessId, step)) },
            onShowBench = { router.showBench() },
        )
    }

    entry<FoundryScreenRoute> {
        val router = rememberInspectorRouter()
        FoundryScreen(
            viewModel = koinViewModel<FoundryViewModel>(),
            onBack = { navigator.goBack() },
            onOpenRulings = { router.open(RulingsScreenRoute(it)) },
            onOpenAgentRun = { navigator.navigate(AgentRunScreenRoute(runId = it)) },
        )
    }

    entry<TelemetryScreenRoute> {
        TelemetryScreen(viewModel = koinViewModel<TelemetryViewModel>(), onBack = { navigator.goBack() })
    }

    entry<ImportDataScreenRoute> {
        ImportDataScreen(viewModel = koinViewModel<ImportDataViewModel>(), onBack = { navigator.goBack() })
    }

    // Add new screen entries below — generate_screen.sh inserts here.
}
