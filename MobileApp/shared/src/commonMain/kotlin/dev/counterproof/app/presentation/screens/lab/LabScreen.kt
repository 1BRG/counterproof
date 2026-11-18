package dev.counterproof.app.presentation.screens.lab

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lab_placeholder_description
import dev.counterproof.app.generated.resources.lab_placeholder_title
import dev.counterproof.app.generated.resources.lab_provider
import dev.counterproof.app.generated.resources.title_screen_lab
import dev.counterproof.app.presentation.components.common.PlaceholderPane
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import org.jetbrains.compose.resources.stringResource

@Composable
fun LabScreen(
    viewModel: LabViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LabScreen(
        modifier = modifier.fillMaxSize(),
        uiState = uiState,
        onUiEvent = viewModel::onUiEvent,
        windowClass = LocalAppWindowClass.current,
    )
}

/** Pure overload for `@Preview` and headless UI tests. */
@Suppress("UNUSED_PARAMETER") // onUiEvent and windowClass are used once the Lab content lands.
@Composable
fun LabScreen(
    uiState: LabUiState,
    onUiEvent: (LabUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    PlaceholderPane(
        modifier = modifier,
        title = stringResource(Res.string.title_screen_lab),
        heading = stringResource(Res.string.lab_placeholder_title),
        description = stringResource(Res.string.lab_placeholder_description),
        status = uiState.providerId?.let { stringResource(Res.string.lab_provider, it) },
    )
}

@Preview
@Composable
private fun LabScreenPreview() {
    AppTheme(isDarkMode = true) {
        LabScreen(uiState = LabUiState(providerId = "none"), onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
