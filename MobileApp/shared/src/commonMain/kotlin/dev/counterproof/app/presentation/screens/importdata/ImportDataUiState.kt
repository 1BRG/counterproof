package dev.counterproof.app.presentation.screens.importdata

import dev.counterproof.app.data.corpus.CaseImportReport
import dev.counterproof.app.data.telemetry.ImportFileInput
import dev.counterproof.app.data.telemetry.TelemetryImportReport

/** Where the case dataset import stands. */
sealed interface CaseImportState {
    data object Idle : CaseImportState

    data object Working : CaseImportState

    /** [report] of the dataset read from [fileName]. */
    data class Done(val fileName: String, val report: CaseImportReport) : CaseImportState

    data class Failed(val reason: String) : CaseImportState
}

/** Where the telemetry import stands. */
sealed interface TelemetryImportState {
    data object Idle : TelemetryImportState

    data object Working : TelemetryImportState

    data class Done(val report: TelemetryImportReport) : TelemetryImportState

    data class Failed(val reason: String) : TelemetryImportState
}

/** Where writing the six thesis CSVs stands. */
sealed interface SummaryState {
    data object Idle : SummaryState

    data object Working : SummaryState

    /** Every file was written into [folder]; [rowCounts] are the data rows per file, in write order. */
    data class Written(val folder: String, val rowCounts: Map<String, Int>) : SummaryState

    data class Failed(val reason: String) : SummaryState
}

/** Writes one CSV ([fileName], [text]) into the folder the person picked (FileKit on the screen, a map in tests). */
fun interface SummaryWriter {
    suspend fun write(fileName: String, text: String)
}

/**
 * The desktop Import & Thesis Export screen (blueprint Section 7.1): the case dataset importer, the multi-device telemetry
 * importer and the thesis summary. [ownEvents] and [importedEvents] are the stored telemetry rows.
 */
data class ImportDataUiState(
    val isDesktop: Boolean = false,
    val ownEvents: Int = 0,
    val importedEvents: Int = 0,
    val caseResult: CaseImportState = CaseImportState.Idle,
    val telemetryResult: TelemetryImportState = TelemetryImportState.Idle,
    val summaryState: SummaryState = SummaryState.Idle,
    val message: String? = null,
) {
    /** One import or export at a time. */
    val busy: Boolean
        get() = caseResult == CaseImportState.Working || telemetryResult == TelemetryImportState.Working || summaryState == SummaryState.Working

    val canAct: Boolean get() = isDesktop && !busy
}

sealed interface ImportDataUiEvent {
    /** Handled by the screen: open the `.jsonl` picker for a case dataset. */
    data object PickCases : ImportDataUiEvent

    /** Handled by the screen: open the multi-file `.jsonl` picker for telemetry exports. */
    data object PickTelemetry : ImportDataUiEvent

    /** Handled by the screen: open the folder picker for the six CSVs. */
    data object PickSummaryFolder : ImportDataUiEvent

    /** The dataset [content] read from [fileName]. */
    data class ImportCases(val fileName: String, val content: String) : ImportDataUiEvent

    /** One or more telemetry exports, read in memory. */
    data class ImportTelemetry(val files: List<ImportFileInput>) : ImportDataUiEvent

    /** Build the six CSVs and write each through [writer] into [folder]. */
    data class WriteSummary(val folder: String, val writer: SummaryWriter) : ImportDataUiEvent

    /** A picked file could not be read. */
    data class ReadFailed(val reason: String) : ImportDataUiEvent

    data object MessageShown : ImportDataUiEvent

    /** Handled by the screen (navigation). */
    data object Back : ImportDataUiEvent
}
