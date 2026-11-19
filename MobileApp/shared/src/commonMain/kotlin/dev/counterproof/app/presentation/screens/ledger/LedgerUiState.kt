package dev.counterproof.app.presentation.screens.ledger

import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.engine.capsule.SealGlyphBits
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.components.ledger.FamilyTileUi
import dev.counterproof.app.presentation.components.ledger.RatingPointUi
import dev.counterproof.app.presentation.components.ledger.RigorUi

/** A finished session of yours, with its case's title and claim. */
data class LedgerSessionUi(
    val id: String,
    val caseId: String,
    val caseTitle: String,
    val claim: ClaimKind? = null,
    val outcome: SessionOutcome? = null,
    val efficiency: Int? = null,
    val ratingBefore: Int? = null,
    val ratingAfter: Int? = null,
    val endedAt: Long? = null,
) {
    /** The Rigor change this session made; null when it was not rated. */
    val ratingDelta: Int? get() = if (ratingBefore != null && ratingAfter != null) ratingAfter - ratingBefore else null
}

/** A stored capsule: its seal glyph, hash, where it came from and whether it verified on this device. */
data class LedgerCapsuleUi(
    val id: String,
    val title: String,
    val glyph: SealGlyphBits,
    val hashText: String,
    val originText: String,
    val status: CapsuleVerifyStatus,
)

/** A distilled test suite. */
data class LedgerSuiteUi(
    val id: String,
    val caseId: String,
    val caseTitle: String,
    val obligationCount: Int,
    val candidateCount: Int,
    val uncoverableCount: Int,
)

/**
 * The Ledger (blueprint Section 7.1, F5): your Rigor now and over time, results by fault family (all fourteen canonical
 * families, plus any other family you have played), recent finished sessions, stored capsules and distilled suites.
 */
data class LedgerUiState(
    val loading: Boolean = true,
    val rigor: RigorUi = RigorUi.Default,
    val solvedCount: Int = 0,
    val caseCount: Int = 0,
    /** Rating history in recording order (oldest first). */
    val history: List<RatingPointUi> = emptyList(),
    val families: List<FamilyTileUi> = emptyList(),
    val recentSessions: List<LedgerSessionUi> = emptyList(),
    val capsules: List<LedgerCapsuleUi> = emptyList(),
    val suites: List<LedgerSuiteUi> = emptyList(),
    /** A one-off note, such as a seam not built yet. */
    val message: String? = null,
)

sealed interface LedgerUiEvent {
    data class OpenDebrief(val sessionId: String) : LedgerUiEvent

    data class OpenCapsule(val capsuleId: String) : LedgerUiEvent

    data object ImportCapsule : LedgerUiEvent

    /** Opens a distilled suite in the Distill view ([LedgerEffect.OpenSuite]). */
    data class OpenSuite(val suiteId: String) : LedgerUiEvent

    data object MessageShown : LedgerUiEvent
}

sealed interface LedgerEffect {
    data class OpenDebrief(val sessionId: String) : LedgerEffect

    data class OpenCapsule(val capsuleId: String) : LedgerEffect

    /** Open the capsule import (Capsule route with an empty id). */
    data object ImportCapsule : LedgerEffect

    /** Push the Distill route on the stored suite [suiteId] of [caseId]. */
    data class OpenSuite(val caseId: String, val suiteId: String) : LedgerEffect
}
