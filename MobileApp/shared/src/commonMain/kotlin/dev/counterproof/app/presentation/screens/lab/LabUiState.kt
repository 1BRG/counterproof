package dev.counterproof.app.presentation.screens.lab

/**
 * Placeholder Lab state until agent runs and tools arrive (Epic 10). [providerId] is the configured AI provider's id
 * (`none`, `openai`, ...), null while loading.
 */
data class LabUiState(
    val providerId: String? = null,
)

/** The Lab raises no events yet; `OpenRun`, `StartAdversary`, `OpenSettings` and the rest arrive with its content. */
sealed interface LabUiEvent
