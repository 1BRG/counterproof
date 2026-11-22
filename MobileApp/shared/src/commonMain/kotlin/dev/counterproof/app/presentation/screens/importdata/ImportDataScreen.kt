package dev.counterproof.app.presentation.screens.importdata

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.data.corpus.CaseImportLine
import dev.counterproof.app.data.telemetry.ImportFileInput
import dev.counterproof.app.data.telemetry.TelemetryExporter
import dev.counterproof.app.data.telemetry.TelemetryImportFileResult
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.import_cases_empty
import dev.counterproof.app.generated.resources.import_cases_hint
import dev.counterproof.app.generated.resources.import_cases_pick
import dev.counterproof.app.generated.resources.import_cases_summary
import dev.counterproof.app.generated.resources.import_cases_title
import dev.counterproof.app.generated.resources.import_cases_working
import dev.counterproof.app.generated.resources.import_desktop_only_body
import dev.counterproof.app.generated.resources.import_desktop_only_title
import dev.counterproof.app.generated.resources.import_failed
import dev.counterproof.app.generated.resources.import_summary_counts
import dev.counterproof.app.generated.resources.import_summary_hint
import dev.counterproof.app.generated.resources.import_summary_rows
import dev.counterproof.app.generated.resources.import_summary_title
import dev.counterproof.app.generated.resources.import_summary_working
import dev.counterproof.app.generated.resources.import_summary_write
import dev.counterproof.app.generated.resources.import_summary_written
import dev.counterproof.app.generated.resources.import_telemetry_counts
import dev.counterproof.app.generated.resources.import_telemetry_hint
import dev.counterproof.app.generated.resources.import_telemetry_pick
import dev.counterproof.app.generated.resources.import_telemetry_title
import dev.counterproof.app.generated.resources.import_telemetry_totals
import dev.counterproof.app.generated.resources.import_telemetry_working
import dev.counterproof.app.generated.resources.title_screen_import_data
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.UiMessage
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitMode
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberDirectoryPickerLauncher
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import io.github.vinceglb.filekit.div
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.readString
import io.github.vinceglb.filekit.size
import io.github.vinceglb.filekit.writeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Import & Thesis Export screen. */
object ImportDataTags {
    const val PICK_CASES = "import_pick_cases"
    const val PICK_TELEMETRY = "import_pick_telemetry"
    const val WRITE_SUMMARY = "import_write_summary"
    const val CASE_STATUS = "import_case_status"
    const val TELEMETRY_STATUS = "import_telemetry_status"
    const val SUMMARY_STATUS = "import_summary_status"
    const val DESKTOP_ONLY = "import_desktop_only"

    fun caseLine(lineNumber: Int): String = "import_case_line_$lineNumber"

    fun telemetryFile(index: Int): String = "import_telemetry_file_$index"

    fun summaryFile(name: String): String = "import_summary_file_$name"
}

/**
 * The pushed Import & Thesis Export route: the ViewModel plus FileKit 0.15's pickers (a `.jsonl` file, several `.jsonl`
 * files, a folder). Picked files are read in memory and handed to the ViewModel (a file over
 * [ImportDataViewModel.MAX_IMPORT_CHARS] bytes is refused unread); the folder becomes a [SummaryWriter].
 */
@Composable
fun ImportDataScreen(
    viewModel: ImportDataViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val back by rememberUpdatedState(onBack)
    val scope = rememberCoroutineScope()
    val jsonl = FileKitType.File(TelemetryExporter.EXTENSION)

    fun readFailed(e: Exception) = viewModel.onUiEvent(ImportDataUiEvent.ReadFailed(e.message ?: e::class.simpleName.orEmpty()))

    // Both importers hold a whole file in memory: a file over the cap is refused before it is read.
    suspend fun tooLarge(file: PlatformFile): Boolean = (file.size() > ImportDataViewModel.MAX_IMPORT_CHARS).also { over ->
        if (over) viewModel.onUiEvent(ImportDataUiEvent.ReadFailed(ImportDataViewModel.tooLarge(file.name)))
    }

    val casePicker = rememberFilePickerLauncher(type = jsonl) { file: PlatformFile? ->
        if (file != null) {
            scope.launch {
                try {
                    if (tooLarge(file)) return@launch
                    val text = file.readString()
                    viewModel.onUiEvent(ImportDataUiEvent.ImportCases(file.name, text))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    readFailed(e)
                }
            }
        }
    }
    val telemetryPicker = rememberFilePickerLauncher(type = jsonl, mode = FileKitMode.Multiple()) { files: List<PlatformFile>? ->
        if (!files.isNullOrEmpty()) {
            scope.launch {
                try {
                    if (files.any { tooLarge(it) }) return@launch
                    val inputs = files.map { ImportFileInput(it.name, it.readString()) }
                    viewModel.onUiEvent(ImportDataUiEvent.ImportTelemetry(inputs))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    readFailed(e)
                }
            }
        }
    }
    val folderPicker = rememberDirectoryPickerLauncher { folder: PlatformFile? ->
        if (folder != null) {
            viewModel.onUiEvent(ImportDataUiEvent.WriteSummary(folder.name, SummaryWriter { name, text -> (folder / name).writeString(text) }))
        }
    }
    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            AppGlobalUiState.showUiMessage(UiMessage.Message(it))
            viewModel.onUiEvent(ImportDataUiEvent.MessageShown)
        }
    }
    ImportDataScreen(
        uiState = uiState,
        onUiEvent = { event ->
            when (event) {
                ImportDataUiEvent.Back -> back()
                ImportDataUiEvent.PickCases -> if (uiState.canAct) casePicker.launch()
                ImportDataUiEvent.PickTelemetry -> if (uiState.canAct) telemetryPicker.launch()
                ImportDataUiEvent.PickSummaryFolder -> if (uiState.canAct) folderPicker.launch()
                else -> viewModel.onUiEvent(event)
            }
        },
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
    )
}

/** Pure overload for `@Preview` and headless UI tests. */
@Composable
fun ImportDataScreen(
    uiState: ImportDataUiState,
    onUiEvent: (ImportDataUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = stringResource(Res.string.title_screen_import_data),
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(ImportDataUiEvent.Back) },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val width = if (windowClass == AppWindowClass.Compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 1200.dp)
            Column(
                width.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    !uiState.isDesktop -> DesktopOnlyCard()

                    windowClass == AppWindowClass.Compact -> {
                        CasesCard(uiState, onUiEvent)
                        TelemetryCard(uiState, onUiEvent)
                        SummaryCard(uiState, onUiEvent)
                    }

                    else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) { CasesCard(uiState, onUiEvent) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            TelemetryCard(uiState, onUiEvent)
                            SummaryCard(uiState, onUiEvent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Card(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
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
private fun ActionButton(text: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(tag),
        colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.Contract, contentColor = BenchTokens.Surface),
    ) { Text(text, style = MonoType.value) }
}

@Composable
private fun Status(text: String, tag: String, color: Color = BenchTokens.TextPrimary) {
    MonoText(
        text,
        style = MonoType.value.copy(color = color),
        modifier = Modifier.testTag(tag).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun DesktopOnlyCard() {
    Card(stringResource(Res.string.import_desktop_only_title), Modifier.testTag(ImportDataTags.DESKTOP_ONLY)) {
        MonoText(stringResource(Res.string.import_desktop_only_body), style = MonoType.caption)
    }
}

@Composable
private fun CasesCard(state: ImportDataUiState, onUiEvent: (ImportDataUiEvent) -> Unit) {
    Card(stringResource(Res.string.import_cases_title)) {
        MonoText(stringResource(Res.string.import_cases_hint), style = MonoType.caption)
        ActionButton(stringResource(Res.string.import_cases_pick), ImportDataTags.PICK_CASES, state.canAct) { onUiEvent(ImportDataUiEvent.PickCases) }
        when (val r = state.caseResult) {
            CaseImportState.Idle -> Unit

            CaseImportState.Working -> Status(stringResource(Res.string.import_cases_working), ImportDataTags.CASE_STATUS)

            is CaseImportState.Failed -> Status(stringResource(Res.string.import_failed, r.reason), ImportDataTags.CASE_STATUS, BenchTokens.Signal)

            is CaseImportState.Done -> {
                Status(stringResource(Res.string.import_cases_summary, r.fileName, r.report.accepted, r.report.rejected), ImportDataTags.CASE_STATUS)
                if (r.report.isEmpty) {
                    MonoText(stringResource(Res.string.import_cases_empty), style = MonoType.caption)
                } else {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (line in r.report.lines) CaseLineRow(line)
                    }
                }
            }
        }
    }
}

@Composable
private fun CaseLineRow(line: CaseImportLine) {
    val text = if (line.accepted) {
        "Line ${line.lineNumber} · ${line.caseId} · ${line.title.orEmpty()}"
    } else {
        "Line ${line.lineNumber} · rejected${line.caseId?.let { " ($it)" }.orEmpty()}: ${line.reason.orEmpty()}"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.Surface, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(ImportDataTags.caseLine(line.lineNumber))
            .semantics(mergeDescendants = true) { stateDescription = if (line.accepted) "Accepted" else "Rejected" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(if (line.accepted) "✓" else "✗", style = MonoType.value.copy(color = if (line.accepted) BenchTokens.Contract else BenchTokens.Signal))
        MonoText(text, style = MonoType.caption.copy(color = BenchTokens.TextPrimary))
    }
}

@Composable
private fun TelemetryCard(state: ImportDataUiState, onUiEvent: (ImportDataUiEvent) -> Unit) {
    Card(stringResource(Res.string.import_telemetry_title)) {
        MonoText(stringResource(Res.string.import_telemetry_hint), style = MonoType.caption)
        ActionButton(stringResource(Res.string.import_telemetry_pick), ImportDataTags.PICK_TELEMETRY, state.canAct) { onUiEvent(ImportDataUiEvent.PickTelemetry) }
        when (val r = state.telemetryResult) {
            TelemetryImportState.Idle -> Unit

            TelemetryImportState.Working -> Status(stringResource(Res.string.import_telemetry_working), ImportDataTags.TELEMETRY_STATUS)

            is TelemetryImportState.Failed -> Status(stringResource(Res.string.import_failed, r.reason), ImportDataTags.TELEMETRY_STATUS, BenchTokens.Signal)

            is TelemetryImportState.Done -> {
                Status(
                    stringResource(Res.string.import_telemetry_totals, r.report.accepted, r.report.duplicates, r.report.rejected),
                    ImportDataTags.TELEMETRY_STATUS,
                )
                for ((index, file) in r.report.files.withIndex()) TelemetryFileRow(index, file)
            }
        }
    }
}

@Composable
private fun TelemetryFileRow(index: Int, file: TelemetryImportFileResult) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.Surface, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(ImportDataTags.telemetryFile(index))
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MonoText(file.fileName, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1)
        MonoText(stringResource(Res.string.import_telemetry_counts, file.accepted, file.duplicates, file.rejected), style = MonoType.caption)
        for (reason in file.firstReasons) MonoText(reason, style = MonoType.caption.copy(color = BenchTokens.Signal))
    }
}

@Composable
private fun SummaryCard(state: ImportDataUiState, onUiEvent: (ImportDataUiEvent) -> Unit) {
    Card(stringResource(Res.string.import_summary_title)) {
        MonoText(stringResource(Res.string.import_summary_hint), style = MonoType.caption)
        MonoText(stringResource(Res.string.import_summary_counts, state.ownEvents, state.importedEvents), style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        ActionButton(stringResource(Res.string.import_summary_write), ImportDataTags.WRITE_SUMMARY, state.canAct) { onUiEvent(ImportDataUiEvent.PickSummaryFolder) }
        when (val s = state.summaryState) {
            SummaryState.Idle -> Unit

            SummaryState.Working -> Status(stringResource(Res.string.import_summary_working), ImportDataTags.SUMMARY_STATUS)

            is SummaryState.Failed -> Status(stringResource(Res.string.import_failed, s.reason), ImportDataTags.SUMMARY_STATUS, BenchTokens.Signal)

            is SummaryState.Written -> {
                Status(stringResource(Res.string.import_summary_written, s.folder), ImportDataTags.SUMMARY_STATUS)
                for ((name, rows) in s.rowCounts) {
                    Row(
                        Modifier.fillMaxWidth().testTag(ImportDataTags.summaryFile(name)).semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MonoText(name, style = MonoType.caption.copy(color = BenchTokens.TextPrimary))
                        MonoText(stringResource(Res.string.import_summary_rows, rows), style = MonoType.caption)
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun ImportDataScreenDonePreview() {
    AppTheme(isDarkMode = true) {
        ImportDataScreen(uiState = ImportDataPreviewData.done, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun ImportDataScreenAndroidPreview() {
    AppTheme(isDarkMode = true) {
        ImportDataScreen(uiState = ImportDataPreviewData.android, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
