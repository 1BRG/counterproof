package dev.counterproof.app.presentation.screens.docket

/**
 * Placeholder Docket state until the case list arrives (Epic 7). [caseCount] is the number of installed cases, null
 * while loading.
 */
data class DocketUiState(
    val caseCount: Int? = null,
)

/** The Docket raises no events yet; `FilterChanged` and `CaseOpened` arrive with the case list. */
sealed interface DocketUiEvent
