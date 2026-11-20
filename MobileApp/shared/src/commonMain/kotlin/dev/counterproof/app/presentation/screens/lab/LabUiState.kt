package dev.counterproof.app.presentation.screens.lab

/**
 * Placeholder Lab state until agent runs and tools arrive (Epic 10). [providerId] is the configured AI provider's id
 * (`none`, `openai`, ...), null while loading.
 */
data class LabUiState(
    val providerId: String? = null,
)

/** Lab events; `OpenRun`, `StartAdversary` and the rest arrive with the agent runs (Epic 11B). */
sealed interface LabUiEvent {
    /** Opens Settings (handled by the screen shell, which pushes the route). */
    data object OpenSettings : LabUiEvent
}
