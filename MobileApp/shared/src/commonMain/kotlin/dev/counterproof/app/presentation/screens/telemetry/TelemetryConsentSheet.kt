package dev.counterproof.app.presentation.screens.telemetry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.telemetry_consent_accept
import dev.counterproof.app.generated.resources.telemetry_consent_copy
import dev.counterproof.app.generated.resources.telemetry_consent_decline
import dev.counterproof.app.generated.resources.telemetry_consent_later
import dev.counterproof.app.generated.resources.telemetry_consent_title
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * Whether a screen inside the nav host shows its own modal sheet (the Bench's Debrief sheet): the consent sheet waits
 * until it is closed rather than stacking on it.
 */
@Stable
class ModalSheetGate {
    var blocked: Boolean by mutableStateOf(false)
}

/** The nav host's [ModalSheetGate]; a fresh, never-blocked gate outside it (previews and tests). */
val LocalModalSheetGate = staticCompositionLocalOf { ModalSheetGate() }

/**
 * Shows the one-time consent sheet when [viewModel] says so and [allowed] (the host is on a top-level screen and no
 * other sheet is open). Dismissing it counts as "Not now".
 */
@Composable
fun TelemetryConsentHost(viewModel: TelemetryConsentViewModel, allowed: Boolean) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.visible && allowed) TelemetryConsentSheet(onUiEvent = viewModel::onUiEvent)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelemetryConsentSheet(onUiEvent: (TelemetryConsentUiEvent) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { onUiEvent(TelemetryConsentUiEvent.Dismiss) },
        sheetState = sheetState,
        containerColor = BenchTokens.Surface,
    ) {
        TelemetryConsentContent(onUiEvent, Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp))
    }
}

/** The sheet's content (the verbatim consent text of blueprint Section 5.4 and its two buttons), for tests too. */
@Composable
fun TelemetryConsentContent(onUiEvent: (TelemetryConsentUiEvent) -> Unit, modifier: Modifier = Modifier) {
    val title = stringResource(Res.string.telemetry_consent_title)
    Column(modifier.fillMaxWidth().semantics { contentDescription = title }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        MonoText(stringResource(Res.string.telemetry_consent_copy), style = MonoType.code.copy(color = BenchTokens.TextPrimary))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onUiEvent(TelemetryConsentUiEvent.Accept) },
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(TelemetryTags.CONSENT_ACCEPT),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.Contract, contentColor = BenchTokens.Surface),
            ) { Text(stringResource(Res.string.telemetry_consent_accept), style = MonoType.value) }
            OutlinedButton(
                onClick = { onUiEvent(TelemetryConsentUiEvent.Decline) },
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(TelemetryTags.CONSENT_DECLINE),
            ) { Text(stringResource(Res.string.telemetry_consent_decline), style = MonoType.value, color = BenchTokens.TextPrimary) }
        }
        MonoText(stringResource(Res.string.telemetry_consent_later), style = MonoType.caption)
    }
}

@Preview
@Composable
private fun TelemetryConsentContentPreview() {
    AppTheme(isDarkMode = true) {
        TelemetryConsentContent(onUiEvent = {})
    }
}
