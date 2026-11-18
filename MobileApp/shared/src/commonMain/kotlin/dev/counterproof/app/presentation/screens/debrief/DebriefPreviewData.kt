package dev.counterproof.app.presentation.screens.debrief

import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.debrief.AttemptGrade

/** Debrief fixtures for previews, store screenshots (`04-debrief`) and headless UI tests. */
object DebriefPreviewData {
    /** The judge path on `longest-run`: four probes, the fourth splits and reduces from 9 to 2 elements. */
    val concluded = DebriefUiState(
        loading = false,
        sessionId = "s1",
        caseId = "longest-run",
        caseTitle = "Longest increasing run",
        family = "duplicates",
        claim = ClaimKind.REFUTE,
        outcome = SessionOutcome.WITNESS,
        finished = true,
        attempts = listOf(
            DebriefAttemptUi(1, AttemptGrade.Advance, 0.62f, 3, "[3, 9, 4]"),
            DebriefAttemptUi(2, AttemptGrade.Hold, 0.62f, 3, "[3, 9, 2]"),
            DebriefAttemptUi(3, AttemptGrade.NearMiss, 0.95f, 5, "[1, 2, 3, 3, 5]"),
            DebriefAttemptUi(4, AttemptGrade.Witness, 1f, 9, "[7, 3, 3, 9, 4, 4, 8, 1, 6]", reducibleBy = 0.78f),
        ),
        efficiency = 83,
        score = 1.0,
        validProbes = 4,
        totalProbes = 4,
        parProbes = 6,
        ratingBefore = DebriefRatingUi(1500, 350, "Auditor"),
        ratingAfter = DebriefRatingUi(1562, 290, "Auditor"),
        resilienceBefore = 950,
        resilienceAfter = 938,
        yourWitness = "[0, 0]",
        yourWitnessElements = 2,
        yourWitnessMinimal = true,
        witnessId = "s1#w4",
        referenceWitness = "[0, 0]",
        referenceElements = 2,
    )

    /** A session closed without probes: no rating change. */
    val abandoned = DebriefUiState(
        loading = false,
        sessionId = "s2",
        caseId = "mean-empty",
        caseTitle = "Mean of an empty list",
        family = "empty",
        claim = ClaimKind.REFUTE,
        outcome = SessionOutcome.ABANDONED,
        finished = true,
    )

    val loading = DebriefUiState(sessionId = "s1")
}
