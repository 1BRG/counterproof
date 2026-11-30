package dev.counterproof.app.root

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.audio.AiStage
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.audio.NoOpStudioSound
import dev.counterproof.app.presentation.audio.StudioSoundEngine
import dev.counterproof.app.presentation.audio.createPlatformStudioSound
import dev.counterproof.app.presentation.components.brand.LaunchOverlayHost
import dev.counterproof.app.presentation.components.guide.GuideActions
import dev.counterproof.app.presentation.components.guide.GuideController
import dev.counterproof.app.presentation.components.guide.GuideSheet
import dev.counterproof.app.presentation.components.guide.LocalGuideActions
import dev.counterproof.app.presentation.components.guide.LocalTourActive
import dev.counterproof.app.presentation.components.guide.LocalTourRegistry
import dev.counterproof.app.presentation.components.guide.TourAnchorRegistry
import dev.counterproof.app.presentation.components.guide.TourController
import dev.counterproof.app.presentation.components.guide.TourHost
import dev.counterproof.app.presentation.components.guide.TourKind
import dev.counterproof.app.presentation.navigation.AdaptiveRoot
import dev.counterproof.app.presentation.navigation.AppNavigation
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.telemetry.LocalModalSheetGate
import dev.counterproof.app.presentation.screens.telemetry.ModalSheetGate
import dev.counterproof.app.util.AppUtil
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.UiMessage
import dev.counterproof.app.util.extensions.ObserveFlowAsEvent
import dev.counterproof.app.util.getPlatform
import dev.counterproof.app.util.logging.AppLogger
import dev.counterproof.app.util.logging.logAppOpened
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Root composable — the single entry point both platforms (Android and Desktop) render. The app is dark-only.
 *
 * [showLaunchAnimation] plays the brand launch overlay above the app, once per process. [enableSound] opens the
 * platform's studio sound engine (following the persisted "Sound effects" setting). Only the real entry points
 * (`AppActivity`, desktop `main`) pass `true`; previews, UI tests and store screenshots mount straight into a silent app
 * that never touches an audio device.
 *
 * [autoStartTour] lets the guided tour start by itself on the first launch (once the launch overlay is gone and the
 * stored settings say it was never seen). Tests that mount the whole app and expect to land straight on Solve pass
 * `false`; Replay Guided Tour works either way.
 */
@Composable
fun App(showLaunchAnimation: Boolean = false, enableSound: Boolean = false, autoStartTour: Boolean = true) {
    val sound = if (enableSound) rememberPlatformStudioSound() else NoOpStudioSound
    var launchSettled by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalStudioSound provides sound) {
        AppTheme(isDarkMode = true) {
            LaunchOverlayHost(showLaunchAnimation = showLaunchAnimation, onSettled = { launchSettled = true }) {
                AppScaffold(autoStartTour = autoStartTour && launchSettled)
            }
        }
    }
}

/** The platform engine, muted until the stored settings say otherwise, and released when the app leaves composition. */
@Composable
private fun rememberPlatformStudioSound(): StudioSoundEngine {
    val engine = remember { createPlatformStudioSound() }
    val settings = koinInject<SettingsRepository>()
    LaunchedEffect(engine, settings) {
        settings.settings.filterNotNull().map { it.soundEffects }.distinctUntilChanged().collect { engine.setEnabled(it) }
    }
    DisposableEffect(engine) { onDispose { engine.release() } }
    return engine
}

@Composable
private fun AppScaffold(autoStartTour: Boolean) {
    val snackbarHostState = remember { SnackbarHostState() }
    var uiMessage by remember { mutableStateOf<UiMessage?>(null) }

    ObserveFlowAsEvent(AppGlobalUiState.uiMessageFlow) { uiMessage = it }
    LaunchedEffect(Unit) {
        AppLogger.logAppOpened()
    }

    uiMessage?.value?.let { message ->
        LaunchedEffect(message) {
            snackbarHostState.showSnackbar(message = message)
            uiMessage = null
        }
    }
    // The guide and the guided tour sit above every screen (below the launch overlay) and hold the nav host's sheet
    // gate while shown, so no screen's own sheet stacks on them. The guide reads the anchor registry to open on the
    // Solve panel that is on screen.
    val settingsRepository = koinInject<SettingsRepository>()
    val settings by settingsRepository.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val tourRegistry = remember { TourAnchorRegistry() }
    val guide = remember(tourRegistry) { GuideController(tourRegistry) }
    val sheetGate = remember { ModalSheetGate() }
    val tour = remember(settingsRepository) {
        TourController(onCompleted = { scope.launch { settingsRepository.update { it.copy(tourSeen = true) } } })
    }
    // Replay Guided Tour (the guide, Settings, the Solve ⋯ menu) and the guide's per-tab tour buttons: close the guide and
    // start from step 1, with the AI Lab's quiet Plan note (the first-launch tour below starts silently).
    val sound = LocalStudioSound.current
    val guideActions = remember(guide, tour, sound) {
        val startTour: (TourKind) -> Unit = { kind ->
            guide.close()
            sound.aiTelemetry(AiStage.Plan)
            tour.start(isReplay = true, kind = kind)
        }
        GuideActions(
            openGuide = { guide.open() },
            replayTour = { startTour(TourKind.QuickOverview) },
            startTour = startTour,
            openGuideTab = { guide.open(it.pages.first()) },
            openGuidePage = { guide.open(it) },
        )
    }
    val tourActive = tour.state.active
    SideEffect { sheetGate.heldByRoot = tourActive || guide.isOpen }

    // The first-launch tour: only once the launch overlay has gone, the settings have loaded and say it was never seen.
    var autoTourChecked by remember { mutableStateOf(false) }
    val loaded = settings
    LaunchedEffect(autoStartTour, loaded != null) {
        if (!autoStartTour || loaded == null || autoTourChecked) return@LaunchedEffect
        autoTourChecked = true
        if (!loaded.tourSeen && !tour.state.active) tour.start(isReplay = false)
    }

    Scaffold(snackbarHost = { SnackbarHost(hostState = snackbarHostState) }) {
        CompositionLocalProvider(
            LocalGuideActions provides guideActions,
            LocalModalSheetGate provides sheetGate,
            LocalTourRegistry provides tourRegistry,
            LocalTourActive provides tourActive,
        ) {
            AdaptiveRoot { windowClass ->
                Box(Modifier.fillMaxSize()) {
                    AppNavigation(windowClass = windowClass, sheetGate = sheetGate, tour = tour, guide = guide)
                    if (guide.isOpen) GuideHost(guide, guideActions, windowClass, tourRegistry)
                    TourHost(tour, tourRegistry, windowClass, reduceMotion = settings?.reduceMotion == true, isDesktop = getPlatform() == Platform.Desktop)
                }
            }
        }
    }
}

/**
 * The open How It Works guide, on the page the [guide] opened it on. A sub-page's tour button shows only while
 * [tourRegistry] or the route says its screen is up.
 */
@Composable
private fun GuideHost(guide: GuideController, actions: GuideActions, windowClass: AppWindowClass, tourRegistry: TourAnchorRegistry) {
    val page = guide.activePage
    val route = guide.currentRoute
    val appUtil = koinInject<AppUtil>()
    val version = remember(appUtil) { appUtil.getAppVersionInfo() }
    GuideSheet(
        onDismiss = guide::close,
        onReplayTour = actions.replayTour,
        onStartTour = actions.startTour,
        windowClass = windowClass,
        isDesktop = getPlatform() == Platform.Desktop,
        versionInfo = version,
        activePage = page,
        onSelectTab = guide::selectTab,
        onSelectPage = guide::selectPage,
        canTourActivePage = page.canTourNow(route, tourRegistry),
        activePageTourKind = page.tourKindFor(route),
    )
}

/**
 * App-wide bus for one-off UI messages (snackbars). Lets any layer surface a transient message
 * without holding a screen reference — [AppScaffold] collects [uiMessageFlow] and shows it.
 */
object AppGlobalUiState {
    private val uiMessageChannel = Channel<UiMessage>(Channel.BUFFERED)
    val uiMessageFlow = uiMessageChannel.receiveAsFlow()

    fun showUiMessage(uiMessage: UiMessage) {
        uiMessageChannel.trySend(uiMessage)
    }
}
