package dev.counterproof.app.presentation.screens.telemetry

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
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
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.telemetry_consent_accept
import dev.counterproof.app.generated.resources.telemetry_consent_copy
import dev.counterproof.app.generated.resources.telemetry_consent_decline
import dev.counterproof.app.generated.resources.telemetry_consent_later
import dev.counterproof.app.generated.resources.telemetry_consent_title
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/**
 * Whether a screen inside the nav host shows its own modal sheet (the Bench's Debrief sheet): the consent sheet waits
 * until it is closed rather than stacking on it. The app root holds the gate separately ([heldByRoot]) while the How It
 * Works guide or the guided tour is up, so a screen resetting [blocked] as it leaves (the tour switches tabs) never
 * releases it early.
 */
@Stable
class ModalSheetGate {
    var blocked: Boolean by mutableStateOf(false)
    var heldByRoot: Boolean by mutableStateOf(false)

    /** True while any sheet, the guide or the tour owns the screen. */
    val isBlocked: Boolean get() = blocked || heldByRoot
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
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = CounterproofColors.bgSurface,
        tonalElevation = 0.dp,
    ) {
        TelemetryConsentContent(onUiEvent, Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp))
    }
}

/**
 * The sheet's warm, matte content (the consent text of blueprint Section 5.4): a serif question, the plain copy, one
 * warm-white `Record my sessions` and a tonal `Not now`. Also used by tests.
 */
@Composable
fun TelemetryConsentContent(onUiEvent: (TelemetryConsentUiEvent) -> Unit, modifier: Modifier = Modifier) {
    val title = stringResource(Res.string.telemetry_consent_title)
    Column(modifier.fillMaxWidth().semantics { contentDescription = title }, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(title, style = CounterproofTypography.titleDesktop, color = CounterproofColors.textPrimary)
        Text(stringResource(Res.string.telemetry_consent_copy), style = CounterproofTypography.bodySpecDesktop, color = CounterproofColors.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryPillButton(
                stringResource(Res.string.telemetry_consent_accept),
                { onUiEvent(TelemetryConsentUiEvent.Accept) },
                Modifier.testTag(TelemetryTags.CONSENT_ACCEPT),
            )
            TonalPillButton(
                stringResource(Res.string.telemetry_consent_decline),
                { onUiEvent(TelemetryConsentUiEvent.Decline) },
                Modifier.testTag(TelemetryTags.CONSENT_DECLINE),
            )
        }
        Text(stringResource(Res.string.telemetry_consent_later), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
    }
}

@Preview
@Composable
private fun TelemetryConsentContentPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgSurface).padding(24.dp)) {
            TelemetryConsentContent(onUiEvent = {})
        }
    }
}
