package dev.counterproof.app.presentation.screens.importdata

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.corpus.CaseJsonImporter
import dev.counterproof.app.data.repository.TelemetryRepository
import dev.counterproof.app.data.telemetry.TelemetryImporter
import dev.counterproof.app.data.telemetry.ThesisSummary
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * The desktop Import & Thesis Export screen (blueprint Sections 5.3, 5.4 and 7.1). Imports a case dataset with
 * [CaseJsonImporter], one or more telemetry exports with [TelemetryImporter], and writes the six CSVs of [ThesisSummary]
 * through the [SummaryWriter] of the picked folder. One job at a time: an event that arrives while another runs is
 * answered with [BUSY]. Off the desktop every action answers [DESKTOP_ONLY]. Failures land in the card's state. A file
 * longer than [maxImportChars] ([MAX_IMPORT_CHARS], 16 MB) is refused before parsing (the screen also checks the size
 * before reading it), since both importers hold a whole file in memory.
 */
class ImportDataViewModel(
    private val caseImporter: CaseJsonImporter,
    private val telemetryImporter: TelemetryImporter,
    private val summary: ThesisSummary,
    telemetry: TelemetryRepository,
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
    private val maxImportChars: Int = MAX_IMPORT_CHARS,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ImportDataUiState(isDesktop = isDesktop))
    val uiState: StateFlow<ImportDataUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(telemetry.observeCount(), telemetry.observeImportedCount()) { all, imported -> all to imported }
                .collect { (all, imported) -> _uiState.update { it.copy(ownEvents = (all - imported).coerceAtLeast(0), importedEvents = imported) } }
        }
    }

    fun onUiEvent(event: ImportDataUiEvent) {
        when (event) {
            is ImportDataUiEvent.ImportCases -> start({ it.copy(caseResult = CaseImportState.Working) }) {
                val next = if (event.content.length > maxImportChars) {
                    CaseImportState.Failed(tooLarge(event.fileName, maxImportChars))
                } else {
                    attempt(
                        run = { CaseImportState.Done(event.fileName, caseImporter.import(event.content)) },
                        failed = { CaseImportState.Failed(it) },
                    )
                }
                _uiState.update { it.copy(caseResult = next) }
            }

            is ImportDataUiEvent.ImportTelemetry -> if (event.files.isNotEmpty()) {
                start({ it.copy(telemetryResult = TelemetryImportState.Working) }) {
                    val oversized = event.files.firstOrNull { it.content.length > maxImportChars }
                    val next = if (oversized != null) {
                        TelemetryImportState.Failed(tooLarge(oversized.fileName, maxImportChars))
                    } else {
                        attempt(
                            run = { TelemetryImportState.Done(telemetryImporter.import(event.files)) },
                            failed = { TelemetryImportState.Failed(it) },
                        )
                    }
                    _uiState.update { it.copy(telemetryResult = next) }
                }
            }

            is ImportDataUiEvent.WriteSummary -> start({ it.copy(summaryState = SummaryState.Working) }) {
                val next = attempt(
                    run = {
                        val bundle = summary.build()
                        for ((name, text) in bundle.files) event.writer.write(name, text)
                        SummaryState.Written(event.folder, bundle.rowCounts)
                    },
                    failed = { SummaryState.Failed(it) },
                )
                _uiState.update { it.copy(summaryState = next) }
            }

            is ImportDataUiEvent.ReadFailed -> _uiState.update { it.copy(message = "$READ_FAILED: ${event.reason}") }

            ImportDataUiEvent.MessageShown -> _uiState.update { it.copy(message = null) }

            ImportDataUiEvent.PickCases, ImportDataUiEvent.PickTelemetry, ImportDataUiEvent.PickSummaryFolder, ImportDataUiEvent.Back -> Unit
        }
    }

    /**
     * Runs [block] unless off the desktop or another job is running. The card turns [working] before this returns, so a
     * second event in the same frame already sees the screen busy.
     */
    private fun start(working: (ImportDataUiState) -> ImportDataUiState, block: suspend () -> Unit) {
        val state = _uiState.value
        when {
            !isDesktop -> _uiState.update { it.copy(message = DESKTOP_ONLY) }

            state.busy -> _uiState.update { it.copy(message = BUSY) }

            else -> {
                _uiState.update(working)
                viewModelScope.launch { block() }
            }
        }
    }

    private suspend fun <T> attempt(run: suspend () -> T, failed: (String) -> T): T = try {
        run()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failed(e.message ?: e::class.simpleName ?: UNKNOWN_ERROR)
    }

    companion object {
        const val DESKTOP_ONLY = "Import and thesis export run on the desktop app"
        const val BUSY = "Wait for the current import or export to finish"
        const val READ_FAILED = "Could not read the file"
        private const val UNKNOWN_ERROR = "unknown error"
        private const val MB = 1024 * 1024

        /** The largest file either importer reads (16 MB): generous for a thesis dataset or a season of telemetry. */
        const val MAX_IMPORT_CHARS: Int = 16 * MB

        /** `16 MB` for whole megabytes, else `64 characters`. */
        fun sizeLabel(chars: Int): String = if (chars >= MB && chars % MB == 0) "${chars / MB} MB" else "$chars characters"

        /** Why [fileName] was refused: larger than [limitChars]. */
        fun tooLarge(fileName: String, limitChars: Int = MAX_IMPORT_CHARS): String = "$fileName is larger than the import limit of ${sizeLabel(limitChars)}"
    }
}
