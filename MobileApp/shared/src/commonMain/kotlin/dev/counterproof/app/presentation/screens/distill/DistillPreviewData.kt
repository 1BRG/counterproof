package dev.counterproof.app.presentation.screens.distill

import dev.counterproof.app.presentation.components.distill.DistillPreviewMatrix

/** Distill fixtures for previews, the `06-distill` store screenshot and headless UI tests (`merge-intervals`). */
object DistillPreviewData {
    val source = """
        // Distilled by Counterproof from 4,112 discriminating probes. Case: merge-intervals. Seed: 7.
        import kotlin.test.Test
        import kotlin.test.assertEquals

        class MergeIntervalsDistilledTest {
            @Test
            fun nestedIntervalsMerge() {
                assertEquals(listOf(Interval(0, 3)), solve(listOf(Interval(0, 3), Interval(1, 2))))
            }

            @Test
            fun touchingIntervalsMerge() {
                assertEquals(listOf(Interval(0, 2)), solve(listOf(Interval(0, 1), Interval(1, 2))))
            }

            @Test
            fun witness03() {
                assertEquals(listOf(Interval(0, 0)), solve(listOf(Interval(0, 0))))
            }

            @Test
            fun witness04() {
                assertEquals(listOf(Interval(0, 1), Interval(2, 3)), solve(listOf(Interval(2, 3), Interval(0, 1))))
            }

            // OPEN CLAUSE: the specification is silent here.
            // solve([[0, 1], [1, 1]]) -> [[0, 1]]  or  [[0, 1], [1, 1]]
        }
    """.trimIndent()

    val merge = DistillUiState(
        loading = false,
        caseId = "merge-intervals",
        caseTitle = "Merge intervals",
        suiteId = "suite1",
        matrix = DistillPreviewMatrix.merge,
        source = source,
        fileName = "MergeIntervalsDistilledTest.kt",
        testCount = 4,
        candidateCount = 6,
        obligationCount = 9,
        uncoverableCount = 0,
    )

    val stored = merge.copy(stored = true, matrixNote = DistillViewModel.MATRIX_REBUILT)

    val loading = DistillUiState()
}
