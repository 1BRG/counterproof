package dev.counterproof.app.root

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
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.audio.NoOpStudioSound
import dev.counterproof.app.presentation.audio.StudioSoundEngine
import dev.counterproof.app.presentation.audio.createPlatformStudioSound
import dev.counterproof.app.presentation.components.brand.LaunchOverlayHost
import dev.counterproof.app.presentation.navigation.AdaptiveRoot
import dev.counterproof.app.presentation.navigation.AppNavigation
import dev.counterproof.app.util.UiMessage
import dev.counterproof.app.util.extensions.ObserveFlowAsEvent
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
    Scaffold(snackbarHost = { SnackbarHost(hostState = snackbarHostState) }) {
        AdaptiveRoot { windowClass ->
            AppNavigation(windowClass = windowClass)
        }
    }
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
