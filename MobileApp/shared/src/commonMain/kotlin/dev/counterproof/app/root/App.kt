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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.audio.NoOpStudioSound
import dev.counterproof.app.presentation.audio.StudioSoundEngine
import dev.counterproof.app.presentation.audio.createPlatformStudioSound
import dev.counterproof.app.presentation.components.brand.LaunchOverlayHost
import dev.counterproof.app.presentation.components.guide.GuideActions
import dev.counterproof.app.presentation.components.guide.GuideController
import dev.counterproof.app.presentation.components.guide.GuideSheet
import dev.counterproof.app.presentation.components.guide.LocalGuideActions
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
import org.koin.compose.koinInject

/**
 * Root composable — the single entry point both platforms (Android and Desktop) render. The app is dark-only.
 *
 * [showLaunchAnimation] plays the brand launch overlay above the app, once per process. [enableSound] opens the
 * platform's studio sound engine (following the persisted "Sound effects" setting). Only the real entry points
 * (`AppActivity`, desktop `main`) pass `true`; previews, UI tests and store screenshots mount straight into a silent app
 * that never touches an audio device.
 */
@Composable
fun App(showLaunchAnimation: Boolean = false, enableSound: Boolean = false) {
    val sound = if (enableSound) rememberPlatformStudioSound() else NoOpStudioSound
    CompositionLocalProvider(LocalStudioSound provides sound) {
        AppTheme(isDarkMode = true) {
            LaunchOverlayHost(showLaunchAnimation = showLaunchAnimation) {
                AppScaffold()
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
private fun AppScaffold() {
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
    // The guide sits above every screen (below the launch overlay) and shares the nav host's sheet gate, so the
    // telemetry consent sheet never stacks on it.
    val guide = remember { GuideController() }
    val sheetGate = remember { ModalSheetGate() }
    // Replay Guided Tour: closes the guide for now; the guided tour itself lands in a later pass.
    val guideActions = remember(guide) { GuideActions(openGuide = guide::open, replayTour = guide::close) }
    Scaffold(snackbarHost = { SnackbarHost(hostState = snackbarHostState) }) {
        CompositionLocalProvider(LocalGuideActions provides guideActions, LocalModalSheetGate provides sheetGate) {
            AdaptiveRoot { windowClass ->
                Box(Modifier.fillMaxSize()) {
                    AppNavigation(windowClass = windowClass, sheetGate = sheetGate)
                    if (guide.isOpen) GuideHost(guide, guideActions, sheetGate, windowClass)
                }
            }
        }
    }
}

/** The open guide: blocks the telemetry consent sheet while shown and hands the gate back as it was on close. */
@Composable
private fun GuideHost(guide: GuideController, actions: GuideActions, sheetGate: ModalSheetGate, windowClass: AppWindowClass) {
    val appUtil = koinInject<AppUtil>()
    val version = remember(appUtil) { appUtil.getAppVersionInfo() }
    DisposableEffect(sheetGate) {
        val before = sheetGate.blocked
        sheetGate.blocked = true
        onDispose { sheetGate.blocked = before }
    }
    GuideSheet(
        onDismiss = guide::close,
        onReplayTour = actions.replayTour,
        windowClass = windowClass,
        isDesktop = getPlatform() == Platform.Desktop,
        versionInfo = version,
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
