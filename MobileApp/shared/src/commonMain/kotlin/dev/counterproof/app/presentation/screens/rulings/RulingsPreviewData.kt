package dev.counterproof.app.presentation.screens.rulings

import dev.counterproof.app.presentation.components.rulings.ArbitrationSummaryUi
import dev.counterproof.app.presentation.components.rulings.RulingsPreviewCards
import dev.counterproof.app.presentation.screens.distill.DistillPreviewData

/** Rulings fixtures for previews, the `05-rulings` store screenshots and headless UI tests (`merge-intervals`). */
object RulingsPreviewData {
    /** Fuzzing, three open classes; the front card is touching intervals, five lanes to two, with a guard badge. */
    val touching = RulingsUiState(
        loading = false,
        caseId = "merge-intervals",
        caseTitle = "Merge intervals",
        statement = "Merge overlapping intervals; intervals that touch at a point overlap.",
        fuzz = FuzzStatusUi(running = true, executions = 12_480, perSecond = 4_160, coverage = 312, epochs = 6, queueSize = 88, openClasses = 3),
        lanes = RulingsPreviewCards.lanes,
        cards = listOf(RulingsPreviewCards.touching, RulingsPreviewCards.majorityWrong, RulingsPreviewCards.threeBlocks),
        classes = RulingsPreviewCards.classes,
    )

    /** The arbitration is over: lanes 0 and 1 survive, the truth is revealed. */
    val complete = touching.copy(
        fuzz = touching.fuzz.copy(running = false),
        lanes = RulingsPreviewCards.lanes.map { it.copy(struck = it.index >= 2, truthCorrect = it.index < 2) },
        cards = emptyList(),
        classes = RulingsPreviewCards.classes.map { it.copy(matchedTruth = if (it.decisionText != null) true else null) },
        closed = true,
        complete = true,
        summary = ArbitrationSummaryUi(survivors = listOf(0, 1), rulings = 3, openClauses = 1, truthLanes = listOf(0, 1), matched = 2, judged = 2),
    )

    /** The inline Distill after ruling. */
    val distilled = complete.copy(view = RulingsView.Distill, distill = DistillPreviewData.merge.copy(reduceMotion = true))

    val loading = RulingsUiState()
}
