package dev.counterproof.app.presentation.screens.docket

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.CaseRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class DocketViewModel(caseRepository: CaseRepository) : ViewModel() {
    val uiState: StateFlow<DocketUiState> = caseRepository.observeAll()
        .map { DocketUiState(caseCount = it.size) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DocketUiState())

    @Suppress("UNUSED_PARAMETER")
    fun onUiEvent(event: DocketUiEvent) = Unit

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
