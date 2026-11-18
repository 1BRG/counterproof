package dev.counterproof.app.presentation.screens.docket

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.docket_case_count
import dev.counterproof.app.generated.resources.docket_placeholder_description
import dev.counterproof.app.generated.resources.docket_placeholder_title
import dev.counterproof.app.generated.resources.title_screen_docket
import dev.counterproof.app.presentation.components.common.PlaceholderPane
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import org.jetbrains.compose.resources.stringResource

@Composable
fun DocketScreen(
    viewModel: DocketViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    DocketScreen(
        modifier = modifier.fillMaxSize(),
        uiState = uiState,
        onUiEvent = viewModel::onUiEvent,
        windowClass = LocalAppWindowClass.current,
    )
}

/** Pure overload for `@Preview` and headless UI tests. */
@Suppress("UNUSED_PARAMETER") // onUiEvent and windowClass are used once the case list lands.
@Composable
fun DocketScreen(
    uiState: DocketUiState,
    onUiEvent: (DocketUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    PlaceholderPane(
        modifier = modifier,
        title = stringResource(Res.string.title_screen_docket),
        heading = stringResource(Res.string.docket_placeholder_title),
        description = stringResource(Res.string.docket_placeholder_description),
        status = uiState.caseCount?.let { stringResource(Res.string.docket_case_count, it) },
    )
}

@Preview
@Composable
private fun DocketScreenPreview() {
    AppTheme(isDarkMode = true) {
        DocketScreen(uiState = DocketUiState(caseCount = 8), onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
