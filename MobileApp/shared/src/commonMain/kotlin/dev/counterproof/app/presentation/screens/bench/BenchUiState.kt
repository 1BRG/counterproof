package dev.counterproof.app.presentation.screens.bench

/**
 * Placeholder Bench state for Epic 0. Epic 5 replaces it with the full split-pane bench
 * (source, lanes, probe builder, proximity gauge). [openCaseId] mirrors the future
 * `BenchSessionHolder`: `null` means no case is open and the Bench shows its empty state.
 */
data class BenchUiState(
    val openCaseId: String? = null,
) {
    val isEmpty: Boolean get() = openCaseId == null
}

sealed interface BenchUiEvent {
    data class OnOpenCase(val caseId: String) : BenchUiEvent

    data object OnCloseCase : BenchUiEvent
}
