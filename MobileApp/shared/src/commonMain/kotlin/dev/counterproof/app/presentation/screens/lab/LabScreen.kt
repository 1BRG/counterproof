package dev.counterproof.app.presentation.screens.lab

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lab_open_settings
import dev.counterproof.app.generated.resources.lab_placeholder_description
import dev.counterproof.app.generated.resources.lab_placeholder_title
import dev.counterproof.app.generated.resources.lab_provider
import dev.counterproof.app.generated.resources.title_screen_lab
import dev.counterproof.app.presentation.components.common.PlaceholderPane
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

@Composable
fun LabScreen(
    viewModel: LabViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val openSettings by rememberUpdatedState(onOpenSettings)

    LabScreen(
        modifier = modifier.fillMaxSize(),
        uiState = uiState,
        onUiEvent = { event ->
            if (event == LabUiEvent.OpenSettings) openSettings()
            viewModel.onUiEvent(event)
        },
        windowClass = LocalAppWindowClass.current,
    )
}

/** Pure overload for `@Preview` and headless UI tests. */
@Suppress("UNUSED_PARAMETER") // windowClass is used once the Lab content lands.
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
        actions = {
            OutlinedButton(
                onClick = { onUiEvent(LabUiEvent.OpenSettings) },
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
            ) {
                Text(stringResource(Res.string.lab_open_settings), style = MonoType.value, color = BenchTokens.TextPrimary)
            }
        },
    )
}

@Preview
@Composable
private fun LabScreenPreview() {
    AppTheme(isDarkMode = true) {
        LabScreen(uiState = LabUiState(providerId = "none"), onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
