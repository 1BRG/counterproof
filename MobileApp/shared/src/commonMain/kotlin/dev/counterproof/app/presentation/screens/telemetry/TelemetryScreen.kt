package dev.counterproof.app.presentation.screens.telemetry

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.data.telemetry.TelemetryExporter
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.generated.resources.telemetry_consent_copy
import dev.counterproof.app.generated.resources.telemetry_counts
import dev.counterproof.app.generated.resources.telemetry_delete_all
import dev.counterproof.app.generated.resources.telemetry_delete_body
import dev.counterproof.app.generated.resources.telemetry_delete_cancel
import dev.counterproof.app.generated.resources.telemetry_delete_confirm
import dev.counterproof.app.generated.resources.telemetry_delete_title
import dev.counterproof.app.generated.resources.telemetry_empty_off
import dev.counterproof.app.generated.resources.telemetry_empty_on
import dev.counterproof.app.generated.resources.telemetry_events_latest
import dev.counterproof.app.generated.resources.telemetry_export_all
import dev.counterproof.app.generated.resources.telemetry_export_failed
import dev.counterproof.app.generated.resources.telemetry_export_hint
import dev.counterproof.app.generated.resources.telemetry_export_nothing
import dev.counterproof.app.generated.resources.telemetry_export_pending
import dev.counterproof.app.generated.resources.telemetry_export_saved
import dev.counterproof.app.generated.resources.telemetry_export_shared
import dev.counterproof.app.generated.resources.telemetry_exporting
import dev.counterproof.app.generated.resources.telemetry_loading
import dev.counterproof.app.generated.resources.telemetry_not_recording
import dev.counterproof.app.generated.resources.telemetry_opt_in
import dev.counterproof.app.generated.resources.telemetry_recording_as
import dev.counterproof.app.generated.resources.telemetry_section_events
import dev.counterproof.app.generated.resources.telemetry_section_export
import dev.counterproof.app.generated.resources.telemetry_section_recording
import dev.counterproof.app.generated.resources.telemetry_section_summary
import dev.counterproof.app.generated.resources.telemetry_share
import dev.counterproof.app.generated.resources.title_screen_telemetry
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.UiMessage
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.writeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Telemetry screen and the consent sheet. */
object TelemetryTags {
    const val OPT_IN = "telemetry_opt_in"
    const val EXPORT_PENDING = "telemetry_export_pending"
    const val EXPORT_ALL = "telemetry_export_all"
    const val SHARE = "telemetry_share"
    const val DELETE_ALL = "telemetry_delete_all"
    const val EXPORT_STATUS = "telemetry_export_status"
    const val CONSENT_ACCEPT = "telemetry_consent_accept"
    const val CONSENT_DECLINE = "telemetry_consent_decline"

    fun row(seq: Long): String = "telemetry_row_$seq"
}

/** The pushed Telemetry route: the ViewModel, FileKit's saver for `.jsonl` exports, and messages as snackbars. */
@Composable
fun TelemetryScreen(
    viewModel: TelemetryViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val back by rememberUpdatedState(onBack)
    val save = rememberJsonlSaver { name, error -> viewModel.onUiEvent(TelemetryUiEvent.FileSaved(name, error)) }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is TelemetryEffect.SaveFile -> save(effect.fileName, effect.text)
            }
        }
    }
    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            AppGlobalUiState.showUiMessage(UiMessage.Message(it))
            viewModel.onUiEvent(TelemetryUiEvent.MessageShown)
        }
    }
    TelemetryScreen(
        uiState = uiState,
        onUiEvent = { event -> if (event == TelemetryUiEvent.Back) back() else viewModel.onUiEvent(event) },
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * FileKit 0.15's saver for a `.jsonl` export (the Distill and Capsule pattern): returns a launcher taking the file name
 * and the text; [onResult] gets the saved file's name, or null with an error (null and null when cancelled).
 */
@Composable
fun rememberJsonlSaver(onResult: (name: String?, error: String?) -> Unit): (fileName: String, text: String) -> Unit {
    val scope = rememberCoroutineScope()
    val result by rememberUpdatedState(onResult)
    // The text to write once the dialog returns; survives recomposition while the dialog is open.
    val pending = remember { arrayOfNulls<String>(1) }
    val saver = rememberFileSaverLauncher(
        dialogSettings = FileKitDialogSettings.createDefault(),
        onResult = { file ->
            val text = pending[0]
            pending[0] = null
            if (file == null || text == null) {
                result(null, null)
            } else {
                scope.launch {
                    try {
                        file.writeString(text)
                        result(file.name, null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        result(null, e.message ?: e::class.simpleName)
                    }
                }
            }
        },
    )
    return { fileName, text ->
        pending[0] = text
        saver.launch(suggestedName = fileName.removeSuffix(".${TelemetryExporter.EXTENSION}"), defaultExtension = TelemetryExporter.EXTENSION)
    }
}

/**
 * Pure overload for `@Preview` and headless UI tests: Diagnostics & Telemetry on the North Star pushed scaffold,
 * centred (max 760 dp) borderless cards for recording, stored events (count pills, Delete), export and the raw
 * JetBrains Mono event rows.
 */
@Composable
fun TelemetryScreen(
    uiState: TelemetryUiState,
    onUiEvent: (TelemetryUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val compact = windowClass == AppWindowClass.Compact
    StudioPushedScaffold(
        title = stringResource(Res.string.title_screen_telemetry),
        onBack = { onUiEvent(TelemetryUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
        guidePage = GuidePage.Diagnostics,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val width = if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 760.dp)
            Column(
                width.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (compact) 16.dp else 28.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (uiState.loading) {
                    Text(stringResource(Res.string.telemetry_loading), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
                } else {
                    RecordingSection(uiState, onUiEvent)
                    SummarySection(uiState, onUiEvent)
                    ExportSection(uiState, onUiEvent)
                    EventsSection(uiState)
                }
            }
        }
    }
    if (uiState.confirmDelete) {
        AlertDialog(
            onDismissRequest = { onUiEvent(TelemetryUiEvent.DismissDeleteAll) },
            title = { Text(stringResource(Res.string.telemetry_delete_title), style = CounterproofTypography.titleCard) },
            text = { Text(stringResource(Res.string.telemetry_delete_body), style = CounterproofTypography.uiBody) },
            confirmButton = {
                TextButton(onClick = { onUiEvent(TelemetryUiEvent.ConfirmDeleteAll) }) {
                    Text(stringResource(Res.string.telemetry_delete_confirm), style = CounterproofTypography.uiLabel, color = CounterproofColors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { onUiEvent(TelemetryUiEvent.DismissDeleteAll) }) {
                    Text(stringResource(Res.string.telemetry_delete_cancel), style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
                }
            },
            shape = RoundedCornerShape(16.dp),
            containerColor = CounterproofColors.bgElevated,
            titleContentColor = CounterproofColors.textPrimary,
            textContentColor = CounterproofColors.textSecondary,
            tonalElevation = 0.dp,
        )
    }
}

@Composable
private fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .semantics { contentDescription = title }
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary)
        content()
    }
}

@Composable
private fun RecordingSection(state: TelemetryUiState, onUiEvent: (TelemetryUiEvent) -> Unit) {
    Section(stringResource(Res.string.telemetry_section_recording), Modifier.tourAnchor(TourAnchorId.TelemetryOptIn)) {
        val title = stringResource(Res.string.telemetry_opt_in)
        val status = state.participantShort?.let { stringResource(Res.string.telemetry_recording_as, it) }
            ?: stringResource(Res.string.telemetry_not_recording)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(TelemetryTags.OPT_IN)
                .toggleable(value = state.optIn, role = Role.Switch, onValueChange = { onUiEvent(TelemetryUiEvent.ToggleOptIn(it)) })
                .semantics { stateDescription = status },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
                Text(status, style = CounterproofTypography.uiCaption, color = if (state.optIn) CounterproofColors.solved else CounterproofColors.textMuted)
            }
            Switch(
                checked = state.optIn,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = CounterproofColors.ctaPrimaryInk,
                    checkedTrackColor = CounterproofColors.solved,
                    checkedBorderColor = Color.Transparent,
                    uncheckedThumbColor = CounterproofColors.textSecondary,
                    uncheckedTrackColor = CounterproofColors.bgHover,
                    uncheckedBorderColor = Color.Transparent,
                ),
            )
        }
        Text(stringResource(Res.string.telemetry_consent_copy), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
    }
}

/** A borderless tonal pill with coral ink for Delete. */
@Composable
private fun DangerPill(text: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(CounterproofColors.bgElevated)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = CounterproofTypography.uiLabel, color = if (enabled) CounterproofColors.error else CounterproofColors.textSecondary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SummarySection(state: TelemetryUiState, onUiEvent: (TelemetryUiEvent) -> Unit) {
    Section(stringResource(Res.string.telemetry_section_summary)) {
        Text(stringResource(Res.string.telemetry_counts, state.count, state.pending), style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary)
        if (state.typeCounts.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in state.typeCounts) MetaPill("${t.type} ${t.count}")
            }
        }
        DangerPill(stringResource(Res.string.telemetry_delete_all), enabled = state.canDelete, modifier = Modifier.testTag(TelemetryTags.DELETE_ALL)) {
            onUiEvent(TelemetryUiEvent.DeleteAll)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportSection(state: TelemetryUiState, onUiEvent: (TelemetryUiEvent) -> Unit) {
    Section(stringResource(Res.string.telemetry_section_export), Modifier.tourAnchor(TourAnchorId.TelemetryExport)) {
        Text(stringResource(Res.string.telemetry_export_hint), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TonalPillButton(
                stringResource(Res.string.telemetry_export_pending),
                { onUiEvent(TelemetryUiEvent.Export(onlyPending = true)) },
                Modifier.testTag(TelemetryTags.EXPORT_PENDING),
                enabled = state.canExportPending,
                height = 40.dp,
            )
            TonalPillButton(
                stringResource(Res.string.telemetry_export_all),
                { onUiEvent(TelemetryUiEvent.Export(onlyPending = false)) },
                Modifier.testTag(TelemetryTags.EXPORT_ALL),
                enabled = state.canExport,
                height = 40.dp,
            )
            if (!state.isDesktop) {
                TonalPillButton(
                    stringResource(Res.string.telemetry_share),
                    { onUiEvent(TelemetryUiEvent.Share) },
                    Modifier.testTag(TelemetryTags.SHARE),
                    enabled = state.canExport,
                    height = 40.dp,
                )
            }
        }
        exportStatus(state.exportState)?.let { status ->
            Text(
                status,
                style = CounterproofTypography.uiCaption,
                color = if (state.exportState is TelemetryExportState.Failed) CounterproofColors.error else CounterproofColors.textSecondary,
                modifier = Modifier.testTag(TelemetryTags.EXPORT_STATUS).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun exportStatus(state: TelemetryExportState): String? = when (state) {
    TelemetryExportState.Idle -> null
    TelemetryExportState.Working -> stringResource(Res.string.telemetry_exporting)
    is TelemetryExportState.Saved -> stringResource(Res.string.telemetry_export_saved, state.count, state.fileName)
    is TelemetryExportState.Shared -> stringResource(Res.string.telemetry_export_shared, state.count)
    TelemetryExportState.NothingToExport -> stringResource(Res.string.telemetry_export_nothing)
    is TelemetryExportState.Failed -> stringResource(Res.string.telemetry_export_failed, state.reason)
}

@Composable
private fun EventsSection(state: TelemetryUiState) {
    Section(stringResource(Res.string.telemetry_section_events)) {
        if (state.rows.isEmpty()) {
            Text(
                stringResource(if (state.optIn) Res.string.telemetry_empty_on else Res.string.telemetry_empty_off),
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textMuted,
            )
            return@Section
        }
        Text(stringResource(Res.string.telemetry_events_latest, state.rows.size, state.count), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        for (row in state.rows) EventRow(row)
    }
}

@Composable
private fun EventRow(row: TelemetryRowUi) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CounterproofColors.bgRail)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(TelemetryTags.row(row.seq))
            .semantics(mergeDescendants = true) { contentDescription = "#${row.seq} ${row.type}" },
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("#${row.seq}", style = CounterproofTypography.codeInline, color = CounterproofColors.textMuted)
            Text(row.type, style = CounterproofTypography.codeInline, color = if (row.exported) CounterproofColors.textSecondary else CounterproofColors.textPrimary)
            row.caseId?.let { Text(it, style = CounterproofTypography.codeInline, color = CounterproofColors.textMuted, maxLines = 1) }
        }
        Text(row.time + (row.importedFrom?.let { "  ·  $it" } ?: ""), style = CounterproofTypography.codeInline, color = CounterproofColors.textMuted)
        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Text(row.payload, style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Preview
@Composable
private fun TelemetryScreenRecordingPreview() {
    CounterproofPreviewTheme {
        TelemetryScreen(uiState = TelemetryPreviewData.recording, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun TelemetryScreenOffPreview() {
    CounterproofPreviewTheme {
        TelemetryScreen(uiState = TelemetryPreviewData.off, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
