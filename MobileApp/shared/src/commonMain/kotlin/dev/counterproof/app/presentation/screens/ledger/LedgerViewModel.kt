package dev.counterproof.app.presentation.screens.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlin.math.roundToInt

class LedgerViewModel(settingsRepository: SettingsRepository) : ViewModel() {
    val uiState: StateFlow<LedgerUiState> = settingsRepository.rigor
        .map { LedgerUiState(rigor = it.rating.roundToInt()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LedgerUiState())

    @Suppress("UNUSED_PARAMETER")
    fun onUiEvent(event: LedgerUiEvent) = Unit

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
