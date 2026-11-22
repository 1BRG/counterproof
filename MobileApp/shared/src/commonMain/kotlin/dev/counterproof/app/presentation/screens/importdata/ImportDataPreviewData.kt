package dev.counterproof.app.presentation.screens.importdata

import dev.counterproof.app.data.corpus.CaseImportLine
import dev.counterproof.app.data.corpus.CaseImportReport
import dev.counterproof.app.data.telemetry.TelemetryImportFileResult
import dev.counterproof.app.data.telemetry.TelemetryImportReport
import dev.counterproof.app.data.telemetry.ThesisSummary

/** Sample states for previews and headless UI tests. */
object ImportDataPreviewData {
    val idle = ImportDataUiState(isDesktop = true, ownEvents = 412, importedEvents = 0)

    val android = ImportDataUiState(isDesktop = false, ownEvents = 37)

    val caseReport = CaseImportReport(
        accepted = 2,
        rejected = 2,
        lines = listOf(
            CaseImportLine(1, accepted = true, caseId = "imp-abs-diff", title = "Absolute difference"),
            CaseImportLine(2, accepted = false, caseId = "imp-wide", title = "Too many lanes", reason = "8 lanes; at most 7"),
            CaseImportLine(4, accepted = true, caseId = "imp-clamp-variants", title = "Clamp variants"),
            CaseImportLine(5, accepted = false, reason = "not a portable case: Unexpected JSON token at offset 0"),
        ),
    )

    val telemetryReport = TelemetryImportReport(
        files = listOf(
            TelemetryImportFileResult("counterproof-3f6c1e0a-20261128-1403.jsonl", accepted = 120, duplicates = 0, rejected = 0),
            TelemetryImportFileResult("counterproof-9b21d4c7-20261129-0910.jsonl", accepted = 84, duplicates = 12, rejected = 1, firstReasons = listOf("line 7: unsupported version 2")),
        ),
        accepted = 204,
        duplicates = 12,
        rejected = 1,
    )

    val done = ImportDataUiState(
        isDesktop = true,
        ownEvents = 412,
        importedEvents = 204,
        caseResult = CaseImportState.Done("thesis-cases.jsonl", caseReport),
        telemetryResult = TelemetryImportState.Done(telemetryReport),
        summaryState = SummaryState.Written(
            folder = "thesis-2026",
            rowCounts = linkedMapOf(
                ThesisSummary.SESSIONS to 38,
                ThesisSummary.FALSIFICATION to 21,
                ThesisSummary.RULINGS to 17,
                ThesisSummary.CONSENSUS to 4,
                ThesisSummary.AGENTS to 9,
                ThesisSummary.REDUCTION to 30,
            ),
        ),
    )
}
