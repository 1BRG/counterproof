package dev.counterproof.app.presentation.screens.ledger

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.ledger_placeholder_description
import dev.counterproof.app.generated.resources.ledger_placeholder_title
import dev.counterproof.app.generated.resources.ledger_rigor
import dev.counterproof.app.generated.resources.title_screen_ledger
import dev.counterproof.app.presentation.components.common.PlaceholderPane
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import org.jetbrains.compose.resources.stringResource

@Composable
fun LedgerScreen(
    viewModel: LedgerViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LedgerScreen(
        modifier = modifier.fillMaxSize(),
        uiState = uiState,
        onUiEvent = viewModel::onUiEvent,
        windowClass = LocalAppWindowClass.current,
    )
}

/** Pure overload for `@Preview` and headless UI tests. */
@Suppress("UNUSED_PARAMETER") // onUiEvent and windowClass are used once the Ledger content lands.
@Composable
fun LedgerScreen(
    uiState: LedgerUiState,
    onUiEvent: (LedgerUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    PlaceholderPane(
        modifier = modifier,
        title = stringResource(Res.string.title_screen_ledger),
        heading = stringResource(Res.string.ledger_placeholder_title),
        description = stringResource(Res.string.ledger_placeholder_description),
        status = uiState.rigor?.let { stringResource(Res.string.ledger_rigor, it) },
    )
}

@Preview
@Composable
private fun LedgerScreenPreview() {
    AppTheme(isDarkMode = true) {
        LedgerScreen(uiState = LedgerUiState(rigor = 1500), onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
