package dev.counterproof.app.presentation.screens.importdata

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.import_badge_done
import dev.counterproof.app.generated.resources.import_badge_failed
import dev.counterproof.app.generated.resources.import_badge_working
import dev.counterproof.app.generated.resources.import_case_line_ok
import dev.counterproof.app.generated.resources.import_case_line_rejected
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
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.generated.resources.title_screen_import_data
import dev.counterproof.app.presentation.components.capsule.ProofText
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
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

/**
 * Pure overload for `@Preview` and headless UI tests: Import & Thesis Export on the North Star pushed scaffold, centred
 * (max 960 dp) borderless cards (`Puzzle Dataset`, `Multi-Device Telemetry`, `Thesis CSV Summary`), each with a
 * status badge; the CSV write is the one warm-white action.
 */
@Composable
fun ImportDataScreen(
    uiState: ImportDataUiState,
    onUiEvent: (ImportDataUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val compact = windowClass == AppWindowClass.Compact
    StudioPushedScaffold(
        title = stringResource(Res.string.title_screen_import_data),
        onBack = { onUiEvent(ImportDataUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
        guidePage = GuidePage.Diagnostics,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val width = if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 960.dp)
            Column(
                width.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (compact) 16.dp else 28.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when {
                    !uiState.isDesktop -> DesktopOnlyCard()

                    compact -> {
                        CasesCard(uiState, onUiEvent)
                        TelemetryCard(uiState, onUiEvent)
                        SummaryCard(uiState, onUiEvent)
                    }

                    else -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1f)) { CasesCard(uiState, onUiEvent) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            TelemetryCard(uiState, onUiEvent)
                            SummaryCard(uiState, onUiEvent)
                        }
                    }
                }
            }
        }
    }
}

private enum class Badge { None, Working, Done, Failed }

@Composable
private fun Card(title: String, modifier: Modifier = Modifier, badge: Badge = Badge.None, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .semantics { contentDescription = title }
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary, modifier = Modifier.weight(1f))
            when (badge) {
                Badge.None -> Unit
                Badge.Working -> MetaPill(stringResource(Res.string.import_badge_working), fill = CounterproofColors.buggyTint, ink = CounterproofColors.buggyAccent)
                Badge.Done -> MetaPill("✓ " + stringResource(Res.string.import_badge_done), fill = CounterproofColors.solvedTint, ink = CounterproofColors.solved)
                Badge.Failed -> MetaPill(stringResource(Res.string.import_badge_failed), fill = CounterproofColors.errorTint, ink = CounterproofColors.error)
            }
        }
        content()
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
}

@Composable
private fun Status(text: String, tag: String, color: Color = CounterproofColors.textPrimary, modifier: Modifier = Modifier) {
    Text(
        text,
        style = CounterproofTypography.uiBody,
        color = color,
        modifier = modifier.testTag(tag).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun DesktopOnlyCard() {
    Card(stringResource(Res.string.import_desktop_only_title), Modifier.testTag(ImportDataTags.DESKTOP_ONLY)) {
        Hint(stringResource(Res.string.import_desktop_only_body))
    }
}

@Composable
private fun CasesCard(state: ImportDataUiState, onUiEvent: (ImportDataUiEvent) -> Unit) {
    val badge = when (state.caseResult) {
        CaseImportState.Idle -> Badge.None
        CaseImportState.Working -> Badge.Working
        is CaseImportState.Done -> Badge.Done
        is CaseImportState.Failed -> Badge.Failed
    }
    Card(stringResource(Res.string.import_cases_title), Modifier.tourAnchor(TourAnchorId.ImportCases), badge = badge) {
        Hint(stringResource(Res.string.import_cases_hint))
        TonalPillButton(
            stringResource(Res.string.import_cases_pick),
            { onUiEvent(ImportDataUiEvent.PickCases) },
            Modifier.testTag(ImportDataTags.PICK_CASES),
            enabled = state.canAct,
            height = 40.dp,
        )
        // The dataset's accepted / rejected line is the tour's import summary (absent until a file is picked).
        val summary = Modifier.tourAnchor(TourAnchorId.ImportSummary)
        when (val r = state.caseResult) {
            CaseImportState.Idle -> Unit

            CaseImportState.Working -> Status(stringResource(Res.string.import_cases_working), ImportDataTags.CASE_STATUS, modifier = summary)

            is CaseImportState.Failed -> Status(stringResource(Res.string.import_failed, ProofText.clean(r.reason)), ImportDataTags.CASE_STATUS, CounterproofColors.error, summary)

            is CaseImportState.Done -> {
                Status(stringResource(Res.string.import_cases_summary, r.fileName, r.report.accepted, r.report.rejected), ImportDataTags.CASE_STATUS, modifier = summary)
                if (r.report.isEmpty) {
                    Hint(stringResource(Res.string.import_cases_empty))
                } else {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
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
        stringResource(Res.string.import_case_line_ok, line.lineNumber, line.caseId.orEmpty(), line.title.orEmpty())
    } else {
        stringResource(Res.string.import_case_line_rejected, line.lineNumber, line.caseId?.let { " ($it)" }.orEmpty(), ProofText.clean(line.reason.orEmpty()))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CounterproofColors.bgRail)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(ImportDataTags.caseLine(line.lineNumber))
            .semantics(mergeDescendants = true) { stateDescription = if (line.accepted) "Accepted" else "Rejected" },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(if (line.accepted) "✓" else "✗", style = CounterproofTypography.uiLabel, color = if (line.accepted) CounterproofColors.solved else CounterproofColors.error)
        Text(text, style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary)
    }
}

@Composable
private fun TelemetryCard(state: ImportDataUiState, onUiEvent: (ImportDataUiEvent) -> Unit) {
    val badge = when (state.telemetryResult) {
        TelemetryImportState.Idle -> Badge.None
        TelemetryImportState.Working -> Badge.Working
        is TelemetryImportState.Done -> Badge.Done
        is TelemetryImportState.Failed -> Badge.Failed
    }
    Card(stringResource(Res.string.import_telemetry_title), badge = badge) {
        Hint(stringResource(Res.string.import_telemetry_hint))
        TonalPillButton(
            stringResource(Res.string.import_telemetry_pick),
            { onUiEvent(ImportDataUiEvent.PickTelemetry) },
            Modifier.testTag(ImportDataTags.PICK_TELEMETRY),
            enabled = state.canAct,
            height = 40.dp,
        )
        when (val r = state.telemetryResult) {
            TelemetryImportState.Idle -> Unit

            TelemetryImportState.Working -> Status(stringResource(Res.string.import_telemetry_working), ImportDataTags.TELEMETRY_STATUS)

            is TelemetryImportState.Failed -> Status(stringResource(Res.string.import_failed, r.reason), ImportDataTags.TELEMETRY_STATUS, CounterproofColors.error)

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
            .clip(RoundedCornerShape(10.dp))
            .background(CounterproofColors.bgRail)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(ImportDataTags.telemetryFile(index))
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(file.fileName, style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary, maxLines = 1)
        Text(stringResource(Res.string.import_telemetry_counts, file.accepted, file.duplicates, file.rejected), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        for (reason in file.firstReasons) Text(reason, style = CounterproofTypography.codeInline, color = CounterproofColors.error)
    }
}

@Composable
private fun SummaryCard(state: ImportDataUiState, onUiEvent: (ImportDataUiEvent) -> Unit) {
    val badge = when (state.summaryState) {
        SummaryState.Idle -> Badge.None
        SummaryState.Working -> Badge.Working
        is SummaryState.Written -> Badge.Done
        is SummaryState.Failed -> Badge.Failed
    }
    Card(stringResource(Res.string.import_summary_title), badge = badge) {
        Hint(stringResource(Res.string.import_summary_hint))
        Text(stringResource(Res.string.import_summary_counts, state.ownEvents, state.importedEvents), style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary)
        PrimaryPillButton(
            stringResource(Res.string.import_summary_write),
            { onUiEvent(ImportDataUiEvent.PickSummaryFolder) },
            Modifier.testTag(ImportDataTags.WRITE_SUMMARY),
            enabled = state.canAct,
        )
        when (val s = state.summaryState) {
            SummaryState.Idle -> Unit

            SummaryState.Working -> Status(stringResource(Res.string.import_summary_working), ImportDataTags.SUMMARY_STATUS)

            is SummaryState.Failed -> Status(stringResource(Res.string.import_failed, s.reason), ImportDataTags.SUMMARY_STATUS, CounterproofColors.error)

            is SummaryState.Written -> {
                Status(stringResource(Res.string.import_summary_written, s.folder), ImportDataTags.SUMMARY_STATUS)
                for ((name, rows) in s.rowCounts) {
                    Row(
                        Modifier.fillMaxWidth().testTag(ImportDataTags.summaryFile(name)).semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary)
                        Spacer(Modifier.width(8.dp).weight(1f))
                        Text(stringResource(Res.string.import_summary_rows, rows), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
                    }
                }
            }
        }
    }
}

@Preview(widthDp = 1024, heightDp = 900)
@Composable
private fun ImportDataScreenDonePreview() {
    CounterproofPreviewTheme {
        ImportDataScreen(uiState = ImportDataPreviewData.done, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@Composable
private fun ImportDataScreenAndroidPreview() {
    CounterproofPreviewTheme {
        ImportDataScreen(uiState = ImportDataPreviewData.android, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}
