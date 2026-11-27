package dev.counterproof.app.root

import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.brand.LaunchOverlayHost
import dev.counterproof.app.presentation.navigation.AdaptiveRoot
import dev.counterproof.app.presentation.navigation.AppNavigation
import dev.counterproof.app.util.UiMessage
import dev.counterproof.app.util.extensions.ObserveFlowAsEvent
import dev.counterproof.app.util.logging.AppLogger
import dev.counterproof.app.util.logging.logAppOpened
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Root composable — the single entry point both platforms (Android and Desktop) render. The app is dark-only.
 *
 * [showLaunchAnimation] plays the brand launch overlay above the app, once per process. Only the real entry points
 * (`AppActivity`, desktop `main`) pass `true`; previews, UI tests and store screenshots mount straight into the app.
 */
@Composable
fun App(showLaunchAnimation: Boolean = false) {
    AppTheme(isDarkMode = true) {
        LaunchOverlayHost(showLaunchAnimation = showLaunchAnimation) {
            AppScaffold()
        }
    }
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
