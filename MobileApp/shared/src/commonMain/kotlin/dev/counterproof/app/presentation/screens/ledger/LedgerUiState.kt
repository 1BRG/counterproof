package dev.counterproof.app.presentation.screens.ledger

/** Placeholder Ledger state until the rating chart and family grid arrive (Epic 7). [rigor] is null while loading. */
data class LedgerUiState(
    val rigor: Int? = null,
)

/** The Ledger raises no events yet; `OpenDebrief`, `OpenCapsule` and `OpenSuite` arrive with its content. */
sealed interface LedgerUiEvent
