package dev.counterproof.app.presentation.screens.telemetry

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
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
import dev.counterproof.app.generated.resources.telemetry_export_hint
import dev.counterproof.app.generated.resources.telemetry_export_pending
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
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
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

/** Pure overload for `@Preview` and headless UI tests. */
@Composable
fun TelemetryScreen(
    uiState: TelemetryUiState,
    onUiEvent: (TelemetryUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = stringResource(Res.string.title_screen_telemetry),
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(TelemetryUiEvent.Back) },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val width = if (windowClass == AppWindowClass.Compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 840.dp)
            Column(
                width.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.loading) {
                    MonoText(stringResource(Res.string.telemetry_loading), style = MonoType.caption)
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
            title = { Text(stringResource(Res.string.telemetry_delete_title), style = MonoType.value) },
            text = { Text(stringResource(Res.string.telemetry_delete_body), style = MonoType.caption) },
            confirmButton = {
                TextButton(onClick = { onUiEvent(TelemetryUiEvent.ConfirmDeleteAll) }) {
                    Text(stringResource(Res.string.telemetry_delete_confirm), style = MonoType.value, color = BenchTokens.Signal)
                }
            },
            dismissButton = {
                TextButton(onClick = { onUiEvent(TelemetryUiEvent.DismissDeleteAll) }) {
                    Text(stringResource(Res.string.telemetry_delete_cancel), style = MonoType.value, color = BenchTokens.TextPrimary)
                }
            },
            containerColor = BenchTokens.SurfaceRaised,
            titleContentColor = BenchTokens.TextPrimary,
            textContentColor = BenchTokens.TextMuted,
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .semantics { contentDescription = title },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        content()
    }
}

@Composable
private fun RecordingSection(state: TelemetryUiState, onUiEvent: (TelemetryUiEvent) -> Unit) {
    Section(stringResource(Res.string.telemetry_section_recording)) {
        val title = stringResource(Res.string.telemetry_opt_in)
        val status = state.participantShort?.let { stringResource(Res.string.telemetry_recording_as, it) }
            ?: stringResource(Res.string.telemetry_not_recording)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = BenchTokens.MinTouch)
                .testTag(TelemetryTags.OPT_IN)
                .toggleable(value = state.optIn, role = Role.Switch, onValueChange = { onUiEvent(TelemetryUiEvent.ToggleOptIn(it)) })
                .semantics { stateDescription = status },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
                MonoText(status, style = MonoType.caption)
            }
            Switch(checked = state.optIn, onCheckedChange = null)
        }
        MonoText(stringResource(Res.string.telemetry_consent_copy), style = MonoType.caption)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SummarySection(state: TelemetryUiState, onUiEvent: (TelemetryUiEvent) -> Unit) {
    Section(stringResource(Res.string.telemetry_section_summary)) {
        MonoText(stringResource(Res.string.telemetry_counts, state.count, state.pending), style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        if (state.typeCounts.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (t in state.typeCounts) {
                    MonoText(
                        "${t.type} ${t.count}",
                        style = MonoType.caption,
                        modifier = Modifier
                            .background(BenchTokens.Surface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
        OutlinedButton(
            onClick = { onUiEvent(TelemetryUiEvent.DeleteAll) },
            enabled = state.canDelete,
            modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(TelemetryTags.DELETE_ALL),
        ) { Text(stringResource(Res.string.telemetry_delete_all), style = MonoType.value, color = BenchTokens.Signal) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportSection(state: TelemetryUiState, onUiEvent: (TelemetryUiEvent) -> Unit) {
    Section(stringResource(Res.string.telemetry_section_export)) {
        MonoText(stringResource(Res.string.telemetry_export_hint), style = MonoType.caption)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onUiEvent(TelemetryUiEvent.Export(onlyPending = true)) },
                enabled = state.canExportPending,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(TelemetryTags.EXPORT_PENDING),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.Contract, contentColor = BenchTokens.Surface),
            ) { Text(stringResource(Res.string.telemetry_export_pending), style = MonoType.value) }
            OutlinedButton(
                onClick = { onUiEvent(TelemetryUiEvent.Export(onlyPending = false)) },
                enabled = state.canExport,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(TelemetryTags.EXPORT_ALL),
            ) { Text(stringResource(Res.string.telemetry_export_all), style = MonoType.value, color = BenchTokens.TextPrimary) }
            if (!state.isDesktop) {
                OutlinedButton(
                    onClick = { onUiEvent(TelemetryUiEvent.Share) },
                    enabled = state.canExport,
                    modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(TelemetryTags.SHARE),
                ) { Text(stringResource(Res.string.telemetry_share), style = MonoType.value, color = BenchTokens.TextPrimary) }
            }
        }
        exportStatus(state.exportState)?.let { status ->
            MonoText(
                status,
                style = MonoType.caption,
                modifier = Modifier.testTag(TelemetryTags.EXPORT_STATUS).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun exportStatus(state: TelemetryExportState): String? = when (state) {
    TelemetryExportState.Idle -> null
    TelemetryExportState.Working -> stringResource(Res.string.telemetry_exporting)
    is TelemetryExportState.Saved -> "Saved ${state.count} events to ${state.fileName}"
    is TelemetryExportState.Shared -> "Shared ${state.count} events"
    TelemetryExportState.NothingToExport -> "Nothing to export"
    is TelemetryExportState.Failed -> "Export failed: ${state.reason}"
}

@Composable
private fun EventsSection(state: TelemetryUiState) {
    Section(stringResource(Res.string.telemetry_section_events)) {
        if (state.rows.isEmpty()) {
            MonoText(stringResource(if (state.optIn) Res.string.telemetry_empty_on else Res.string.telemetry_empty_off), style = MonoType.caption)
            return@Section
        }
        MonoText(stringResource(Res.string.telemetry_events_latest, state.rows.size, state.count), style = MonoType.caption)
        for (row in state.rows) EventRow(row)
    }
}

@Composable
private fun EventRow(row: TelemetryRowUi) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.Surface, RoundedCornerShape(8.dp))
            .padding(8.dp)
            .testTag(TelemetryTags.row(row.seq))
            .semantics(mergeDescendants = true) { contentDescription = "#${row.seq} ${row.type}" },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MonoText("#${row.seq}", style = MonoType.caption)
            MonoText(row.type, style = MonoType.value.copy(color = if (row.exported) BenchTokens.TextMuted else BenchTokens.TextPrimary))
            row.caseId?.let { MonoText(it, style = MonoType.caption, maxLines = 1) }
        }
        MonoText(row.time + (row.importedFrom?.let { "  ·  $it" } ?: ""), style = MonoType.caption)
        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Text(row.payload, style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Preview
@Composable
private fun TelemetryScreenRecordingPreview() {
    AppTheme(isDarkMode = true) {
        TelemetryScreen(uiState = TelemetryPreviewData.recording, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun TelemetryScreenOffPreview() {
    AppTheme(isDarkMode = true) {
        TelemetryScreen(uiState = TelemetryPreviewData.off, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
