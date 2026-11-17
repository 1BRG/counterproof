package dev.counterproof.app.presentation.screens.bench

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Placeholder Bench ViewModel for Epic 0; Epic 5 wires it to `BenchEngine` and the repositories. */
class BenchViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(BenchUiState())
    val uiState: StateFlow<BenchUiState> = _uiState.asStateFlow()

    fun onUiEvent(event: BenchUiEvent) {
        when (event) {
            is BenchUiEvent.OnOpenCase -> _uiState.update { it.copy(openCaseId = event.caseId) }
            BenchUiEvent.OnCloseCase -> _uiState.update { it.copy(openCaseId = null) }
        }
    }
}
