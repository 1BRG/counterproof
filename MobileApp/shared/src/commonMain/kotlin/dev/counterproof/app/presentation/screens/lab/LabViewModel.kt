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

    @Suppress("UNUSED_PARAMETER")
    fun onUiEvent(event: LabUiEvent) = Unit

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
