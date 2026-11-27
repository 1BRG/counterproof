package dev.counterproof.app.presentation.screens.ledger

import dev.counterproof.app.domain.model.FamilyStat
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.engine.capsule.SealGlyphBits
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.components.capsule.CapsuleCardUi
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.components.ledger.RatingPointUi
import dev.counterproof.app.presentation.components.ledger.RigorUi

/** Ledger fixtures for previews, the `12-ledger` store screenshot and headless UI tests. */
object LedgerPreviewData {
    private const val HASH_RUN = 0x1A2B3C4D5E6F7788L
    private const val HASH_MEAN = -0x1234567890ABCDEFL

    val history: List<RatingPointUi> = listOf(
        RatingPointUi(1562f, 290f),
        RatingPointUi(1611f, 251f),
        RatingPointUi(1588f, 228f),
        RatingPointUi(1650f, 205f),
        RatingPointUi(1702f, 187f),
    )

    val ledger = LedgerUiState(
        loading = false,
        rigor = RigorUi(1702, 187, provisional = true, band = "Auditor"),
        solvedCount = 3,
        caseCount = 8,
        history = history,
        families = LedgerViewModel.familyTiles(
            listOf(
                FamilyStat("duplicates", played = 2, won = 2, meanEfficiency = 81.5),
                FamilyStat("empty-input", played = 1, won = 1, meanEfficiency = 74.0),
                FamilyStat("identity-seed", played = 1, won = 1, meanEfficiency = 91.0),
                FamilyStat("overflow", played = 1, won = 0, meanEfficiency = null),
            ),
        ),
        recentSessions = listOf(
            LedgerSessionUi("s5", "longest-run", "Longest increasing run", ClaimKind.REFUTE, SessionOutcome.WITNESS, efficiency = 83, ratingBefore = 1650, ratingAfter = 1702),
            LedgerSessionUi("s4", "midpoint-overflow", "Midpoint of a range", ClaimKind.REFUTE, SessionOutcome.ABANDONED, ratingBefore = 1588, ratingAfter = 1650),
            LedgerSessionUi("s3", "mean-empty", "Integer mean", ClaimKind.REFUTE, SessionOutcome.WITNESS, efficiency = 74, ratingBefore = 1611, ratingAfter = 1588),
        ),
        capsules = listOf(
            LedgerCapsuleUi("cap1", "Longest increasing run", SealGlyphBits.of(HASH_RUN), CapsuleCardUi.formatHash(HASH_RUN), "Saved on Android", CapsuleVerifyStatus.Verified),
            LedgerCapsuleUi("cap2", "Integer mean", SealGlyphBits.of(HASH_MEAN), CapsuleCardUi.formatHash(HASH_MEAN), "Imported · saved on Desktop JVM", CapsuleVerifyStatus.Idle),
        ),
        suites = listOf(LedgerSuiteUi("suite1", "merge-intervals", "Merge intervals", obligationCount = 3, candidateCount = 4, uncoverableCount = 0)),
    )

    /** A first launch: no history, every family unplayed, nothing stored. */
    val newPlayer = LedgerUiState(
        loading = false,
        rigor = RigorUi.Default,
        caseCount = 8,
        families = LedgerViewModel.familyTiles(emptyList()),
    )

    /** One rated session: a single point. */
    val onePoint = newPlayer.copy(rigor = RigorUi(1562, 290, provisional = true, band = "Auditor"), history = listOf(RatingPointUi(1562f, 290f)))
}
