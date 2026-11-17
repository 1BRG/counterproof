package dev.counterproof.app.presentation.screens.bench

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bench_btn_close_case
import dev.counterproof.app.generated.resources.bench_empty_description
import dev.counterproof.app.generated.resources.bench_empty_title
import dev.counterproof.app.generated.resources.bench_open_case
import dev.counterproof.app.generated.resources.title_screen_bench
import org.jetbrains.compose.resources.stringResource

@Composable
fun BenchScreen(
    viewModel: BenchViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    BenchScreen(
        modifier = modifier.fillMaxSize(),
        uiState = uiState,
        onUiEvent = viewModel::onUiEvent,
    )
}

/** Pure overload for `@Preview` and headless UI tests. Epic 5 adds the `windowClass` parameter. */
@Composable
fun BenchScreen(
    uiState: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = stringResource(Res.string.title_screen_bench),
        includeBottomInsets = true,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(
                AppTheme.spacing.groupedVerticalElementSpacing,
                Alignment.CenterVertically,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val caseId = uiState.openCaseId
            if (caseId == null) {
                Text(
                    text = stringResource(Res.string.bench_empty_title),
                    style = AppTheme.typography.h5,
                    color = AppTheme.colors.text.primary,
                )
                Text(
                    text = stringResource(Res.string.bench_empty_description),
                    style = AppTheme.typography.bodyMedium,
                    color = AppTheme.colors.text.secondary,
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    text = stringResource(Res.string.bench_open_case, caseId),
                    style = AppTheme.typography.h5,
                    color = AppTheme.colors.text.primary,
                )
                TextButton(onClick = { onUiEvent(BenchUiEvent.OnCloseCase) }) {
                    Text(stringResource(Res.string.bench_btn_close_case))
                }
            }
        }
    }
}

@Preview
@Composable
private fun BenchScreenEmptyPreview() {
    AppTheme {
        BenchScreen(uiState = BenchUiState(), onUiEvent = {})
    }
}
