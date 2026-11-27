package dev.counterproof.app.presentation.components.distill

import dev.counterproof.app.engine.distill.DistilledSet
import dev.counterproof.app.engine.distill.KillMatrix
import dev.counterproof.app.engine.distill.Obligation
import dev.counterproof.app.presentation.screens.bench.state.RunController

/** One greedy pick: the [row] chosen and the obligation columns it newly covered. */
data class DistillStepUi(val row: Int, val newlyCovered: List<Int>)

/**
 * A kill matrix as `KillMatrixView` draws it: rows are candidate tests, columns obligations (`Kill` then `Separate`),
 * [cover] the columns each row covers, the greedy [steps] in pick order, the [selected] rows that survived reverse
 * delete, and the [uncoverable] columns.
 */
data class KillMatrixUi(
    val rowLabels: List<String>,
    val columnLabels: List<String>,
    val cover: List<List<Int>>,
    val steps: List<DistillStepUi>,
    val selected: List<Int>,
    val uncoverable: List<Int>,
) {
    val rows: Int get() = rowLabels.size
    val columns: Int get() = columnLabels.size

    /** Obligations the selected tests cover. */
    val covered: Int get() = (0 until columns).count { c -> selected.any { r -> c in cover[r] } }

    /** "2 of 9 tests selected · 7 of 8 checks covered · 1 not coverable" (plain words; the engine says obligations). */
    val stateText: String
        get() = "${selected.size} of $rows tests selected · $covered of $columns checks covered · ${uncoverable.size} not coverable"

    companion object {
        /** The rows and columns [KillMatrixView] draws at most; the rest is counted in a caption. */
        const val MAX_ROWS = 40
        const val MAX_COLUMNS = 60

        fun obligationLabel(o: Obligation): String = when (o) {
            is Obligation.Kill -> "kill L${o.lane}"
            is Obligation.Separate -> "L${o.laneA}≠L${o.laneB}"
        }

        fun of(matrix: KillMatrix, set: DistilledSet): KillMatrixUi = KillMatrixUi(
            rowLabels = matrix.tests.map { RunController.probeText(it) },
            columnLabels = matrix.obligations.map(::obligationLabel),
            cover = matrix.tests.indices.map { matrix.coverOf(it) },
            steps = set.steps.map { DistillStepUi(it.picked, it.newlyCovered) },
            selected = set.tests,
            uncoverable = set.uncoverable,
        )
    }
}
