package dev.counterproof.app.presentation.components.rulings

import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.presentation.screens.bench.ParamUi

/**
 * Ruling fixtures on `merge-intervals` (A01) for component previews, the `05-rulings` store screenshots and headless UI
 * tests: touching intervals split five lanes against two, and the minority breaks a guard.
 */
object RulingsPreviewCards {
    val lanes = listOf(
        RulingLaneUi(0, "Sort + merge"),
        RulingLaneUi(1, "In-place stack"),
        RulingLaneUi(2, "No sort"),
        RulingLaneUi(3, "Strict overlap"),
        RulingLaneUi(4, "Take next end"),
        RulingLaneUi(5, "Sort by end"),
        RulingLaneUi(6, "Drop points"),
    )

    private val intervalsType = ParamType.IntervalsP(minCount = 0, maxCount = 8, min = 0, max = 4)

    /** `[[0, 1], [1, 2]]`: five lanes merge the touching pair, two keep it apart and are not idempotent. */
    val touching = RulingCardUi(
        classId = 3,
        representativeText = "[[0, 1], [1, 2]]",
        params = listOf(ParamUi("intervals", intervalsType, ProbeValue.IntervalsV(listOf(IntervalV(0, 1), IntervalV(1, 2))))),
        blocks = listOf(
            AnswerBlockUi(0, listOf(0, 1, 2, 4, 5), "[[0, 2]]", majority = true),
            AnswerBlockUi(1, listOf(3, 6), "[[0, 1], [1, 2]]", majority = false, violations = listOf("Idempotent")),
        ),
        preselected = 0,
        hits = 41,
    )

    /** A two-block card whose majority breaks a guard: the clean minority is preselected. */
    val majorityWrong = RulingCardUi(
        classId = 5,
        representativeText = "[[2, 3], [0, 1]]",
        params = listOf(ParamUi("intervals", intervalsType, ProbeValue.IntervalsV(listOf(IntervalV(2, 3), IntervalV(0, 1))))),
        blocks = listOf(
            AnswerBlockUi(0, listOf(0, 1, 3, 4, 5), "[[0, 1], [2, 3]]", majority = true, violations = listOf("Order-insensitive")),
            AnswerBlockUi(1, listOf(2, 6), "[[2, 3], [0, 1]]", majority = false),
        ),
        preselected = 1,
        hits = 9,
    )

    /** Three behaviours on one probe: no swipe, every block is a button. */
    val threeBlocks = RulingCardUi(
        classId = 7,
        representativeText = "[[0, 0], [0, 3], [1, 2]]",
        params = listOf(ParamUi("intervals", intervalsType, ProbeValue.IntervalsV(listOf(IntervalV(0, 0), IntervalV(0, 3), IntervalV(1, 2))))),
        blocks = listOf(
            AnswerBlockUi(0, listOf(0, 1, 2, 5), "[[0, 3]]", majority = true),
            AnswerBlockUi(1, listOf(4), "[[0, 2]]", majority = false),
            AnswerBlockUi(2, listOf(3, 6), "[[0, 3], [1, 2]]", majority = false),
        ),
        hits = 3,
    )

    val classes = listOf(
        ClassRowUi("c3", 3, ClassStatus.Open, 41, "[[0, 1], [1, 2]]", "0,1,2,4,5 | 3,6", guardTexts = listOf("Block 2 violates Idempotent")),
        ClassRowUi("c5", 5, ClassStatus.Open, 9, "[[2, 3], [0, 1]]", "0,1,3,4,5 | 2,6", guardTexts = listOf("Block 1 violates Order-insensitive")),
        ClassRowUi("c7", 7, ClassStatus.Open, 3, "[[0, 0], [0, 3], [1, 2]]", "0,1,2,5 | 4 | 3,6"),
        ClassRowUi("c1", 1, ClassStatus.Ruled, 12, "[[0, 0]]", "0,1,2,3,4,5 | 6", decisionText = "Kept block 1"),
    )
}
