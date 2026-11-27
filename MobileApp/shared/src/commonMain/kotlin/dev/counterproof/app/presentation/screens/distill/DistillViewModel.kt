package dev.counterproof.app.presentation.screens.distill

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.SuiteRepository
import dev.counterproof.app.domain.usecase.DistillSuiteUseCase
import dev.counterproof.app.presentation.components.distill.KillMatrixUi
import dev.counterproof.app.util.AppUtil
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Distill route (blueprint Section 4.5). Two entries:
 *
 * - [suiteId] null (Debrief, Rulings): distills [caseId] now through [DistillSuiteUseCase] from what Room holds
 *   (rulings, witnesses, the manifest's reference witness) and stores the suite.
 * - [suiteId] set (Ledger): shows the stored suite's source and counts (the test count from its `testsJson`). Its
 *   matrix comes from the use case's in-memory cache when this process distilled it, else it is rebuilt from Room
 *   without storing anything (the note says so) while the stored source and counts stay. Re-distill stores a new suite.
 *
 * Copy goes to [AppUtil.shareText] (the desktop copies to the clipboard and says so); Save is the host's FileKit saver.
 */
class DistillViewModel(
    private val caseId: String,
    private val suiteId: String?,
    private val distillSuite: DistillSuiteUseCase,
    private val suites: SuiteRepository,
    private val cases: CaseRepository,
    private val appUtil: AppUtil,
    private val settings: SettingsRepository? = null,
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DistillUiState(caseId = caseId, suiteId = suiteId))
    val uiState: StateFlow<DistillUiState> = _uiState.asStateFlow()

    init {
        settings?.let { s -> viewModelScope.launch { s.settings.filterNotNull().collect { a -> _uiState.update { it.copy(reduceMotion = a.reduceMotion) } } } }
        viewModelScope.launch { if (suiteId == null) distillNow(stored = false) else loadStored(suiteId) }
    }

    fun onUiEvent(event: DistillUiEvent) {
        when (event) {
            DistillUiEvent.Copy -> copy()

            is DistillUiEvent.FileSaved -> _uiState.update {
                it.copy(message = event.name?.let { n -> "Saved $n" } ?: event.error?.let { e -> "Could not save: $e" })
            }

            DistillUiEvent.Redistill -> if (!_uiState.value.busy) viewModelScope.launch { distillNow(stored = true) }

            DistillUiEvent.MessageShown -> _uiState.update { it.copy(message = null) }

            DistillUiEvent.SaveFile, DistillUiEvent.Back -> Unit
        }
    }

    private suspend fun title(): String = cases.getCase(caseId).getOrNull()?.title ?: caseId

    private suspend fun distillNow(stored: Boolean) {
        _uiState.update { it.copy(busy = true, message = null) }
        val title = title()
        distillSuite(caseId).fold(
            onSuccess = { r -> _uiState.update { DistillUiState.of(r, title, stored = stored).copy(reduceMotion = it.reduceMotion) } },
            onFailure = { e -> _uiState.update { it.copy(loading = false, busy = false, error = "Could not export tests for $caseId: ${e.message ?: e::class.simpleName}") } },
        )
    }

    private suspend fun loadStored(id: String) {
        val suite = suites.get(id).getOrNull()
        if (suite == null) {
            _uiState.update { it.copy(loading = false, error = "Suite $id was not found.") }
            return
        }
        val title = title()
        _uiState.update {
            it.copy(
                loading = false,
                caseId = suite.caseId,
                caseTitle = title,
                suiteId = suite.id,
                source = suite.kotlinSource,
                fileName = DistillUiState.fileNameFor(title),
                candidateCount = suite.candidateCount,
                obligationCount = suite.obligationCount,
                uncoverableCount = suite.uncoverableCount,
                testCount = DistillSuiteUseCase.storedTestCount(suite.testsJson),
                stored = true,
                busy = true,
            )
        }
        val cached = distillSuite.cached(id)
        if (cached != null) {
            _uiState.update { it.copy(busy = false, matrix = KillMatrixUi.of(cached.matrix, cached.distilled.set)) }
            return
        }
        // Rebuilt from Room (rulings, witnesses, reference witness) without storing; live fuzzer candidates are gone, so
        // only the matrix is taken from the rebuild: the stored source and counts describe the suite the user saved.
        distillSuite(suite.caseId, save = false).fold(
            onSuccess = { r ->
                _uiState.update { it.copy(busy = false, matrix = KillMatrixUi.of(r.matrix, r.distilled.set), matrixNote = MATRIX_REBUILT) }
            },
            onFailure = { e -> _uiState.update { it.copy(busy = false, matrixNote = "The matrix could not be rebuilt: ${e.message ?: e::class.simpleName}") } },
        )
    }

    private fun copy() {
        val state = _uiState.value
        if (!state.hasSource) return
        appUtil.shareText(state.fileName, state.source)
        if (isDesktop) _uiState.update { it.copy(message = "Copied") }
    }

    companion object {
        const val MATRIX_REBUILT = "Rebuilt from the saved counterexamples and votes."
    }
}
