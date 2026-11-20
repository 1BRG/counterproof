package dev.counterproof.app.presentation.screens.lab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class LabViewModel(settingsRepository: SettingsRepository) : ViewModel() {
    val uiState: StateFlow<LabUiState> = settingsRepository.aiConfig
        .map { LabUiState(providerId = it.provider.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LabUiState())

    /** Navigation events are handled by the screen shell; the Lab has no state to change yet. */
    fun onUiEvent(event: LabUiEvent) {
        when (event) {
            LabUiEvent.OpenSettings -> Unit
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
