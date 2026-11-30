package dev.counterproof.app.presentation.components.distill

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.distill_consensus_body
import dev.counterproof.app.generated.resources.distill_consensus_open_body
import dev.counterproof.app.generated.resources.distill_consensus_open_title
import dev.counterproof.app.generated.resources.distill_consensus_stats
import dev.counterproof.app.generated.resources.distill_consensus_title
import dev.counterproof.app.generated.resources.distill_matrix_legend
import dev.counterproof.app.generated.resources.distill_matrix_overflow
import dev.counterproof.app.generated.resources.distill_matrix_title
import dev.counterproof.app.generated.resources.distill_replay
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.presentation.theme.ModeAccents
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

/** Precomputed cells of the capped matrix: nothing is allocated while drawing. */
private class MatrixCells(m: KillMatrixUi) {
    val rows = min(m.rows, KillMatrixUi.MAX_ROWS)
    val columns = min(m.columns, KillMatrixUi.MAX_COLUMNS)
    val on = BooleanArray(rows * columns)

    /** The step at which each row was picked, else -1. */
    val rowStep = IntArray(rows) { -1 }

    /** The step at which each column was first covered, else -1. */
    val columnStep = IntArray(columns) { -1 }
    val selected = BooleanArray(rows)
    val uncoverable = BooleanArray(columns)
    val steps = m.steps.size

    init {
        for (r in 0 until rows) for (c in m.cover[r]) if (c < columns) on[r * columns + c] = true
        m.steps.forEachIndexed { s, step ->
            if (step.row < rows && rowStep[step.row] < 0) rowStep[step.row] = s
            for (c in step.newlyCovered) if (c < columns && columnStep[c] < 0) columnStep[c] = s
        }
        for (r in m.selected) if (r < rows) selected[r] = true
        for (c in m.uncoverable) if (c < columns) uncoverable[c] = true
    }
}

/**
 * The kill matrix (blueprint Sections 4.5 and 7.2): candidate tests as rows against obligations as columns, at most
 * [KillMatrixUi.MAX_ROWS] by [KillMatrixUi.MAX_COLUMNS] cells with the rest counted below. The greedy picks replay in
 * order: the picked row lights up and the columns it newly covers fill in; once the replay ends, rows that did not make
 * the suite dim. Reduced motion shows the end state at once; Replay plays it again.
 *
 * Drawn with `drawWithCache` from a precomputed cell table; the replay position is read only in the draw phase.
 */
@Composable
fun KillMatrixView(
    matrix: KillMatrixUi,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
    cellHeight: Int = 10,
) {
    val cells = remember(matrix) { MatrixCells(matrix) }
    val progress = remember(matrix) { Animatable(if (reduceMotion) cells.steps.toFloat() else 0f) }
    var replay by remember { mutableIntStateOf(0) }
    LaunchedEffect(matrix, replay, reduceMotion) {
        if (reduceMotion || cells.steps == 0) {
            progress.snapTo(cells.steps.toFloat())
        } else {
            progress.snapTo(0f)
            for (s in 1..cells.steps) progress.animateTo(s.toFloat(), tween(STEP_MS))
        }
    }
    val cellColor = CounterproofColors.textMuted
    val pickedColor = CounterproofColors.solved
    val bandColor = CounterproofColors.bgHover
    val columnColor = CounterproofColors.solved
    val uncoverableColor = CounterproofColors.closenessHot

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CounterproofTokens.CardRadius))
            .background(CounterproofColors.bgSurface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Overline(stringResource(Res.string.distill_matrix_title))
        Spacer(
            Modifier
                .fillMaxWidth()
                .height((cells.rows.coerceAtLeast(1) * cellHeight).dp)
                .clip(RoundedCornerShape(6.dp))
                .background(CounterproofColors.bgRail)
                .semantics {
                    contentDescription = "Kill matrix"
                    stateDescription = matrix.stateText
                }
                .drawWithCache {
                    val cw = if (cells.columns > 0) size.width / cells.columns else 0f
                    val ch = if (cells.rows > 0) size.height / cells.rows else 0f
                    val inset = if (cw > 3f && ch > 3f) 1f else 0f
                    val cellSize = Size((cw - 2 * inset).coerceAtLeast(0f), (ch - 2 * inset).coerceAtLeast(0f))
                    val columnSize = Size(cw, size.height)
                    val rowSize = Size(size.width, ch)
                    val markSize = Size(cw, (ch / 3f).coerceAtLeast(1f))
                    onDrawBehind {
                        val p = progress.value
                        val done = p >= cells.steps
                        // Columns covered so far, fading in as their step plays.
                        for (c in 0 until cells.columns) {
                            val s = cells.columnStep[c]
                            if (s >= 0 && p > s) drawRect(columnColor, topLeft = Offset(c * cw, 0f), size = columnSize, alpha = 0.22f * min(1f, p - s))
                            if (cells.uncoverable[c]) drawRect(uncoverableColor, topLeft = Offset(c * cw, size.height - markSize.height), size = markSize, alpha = 0.6f)
                        }
                        for (r in 0 until cells.rows) {
                            val s = cells.rowStep[r]
                            val picked = s >= 0 && p > s
                            if (picked) drawRect(bandColor, topLeft = Offset(0f, r * ch), size = rowSize, alpha = min(1f, p - s))
                            val dim = done && !cells.selected[r]
                            val color = if (picked && !dim) pickedColor else cellColor
                            val alpha = if (dim) {
                                0.25f
                            } else if (picked) {
                                1f
                            } else {
                                0.7f
                            }
                            val base = r * cells.columns
                            for (c in 0 until cells.columns) {
                                if (cells.on[base + c]) drawRect(color, topLeft = Offset(c * cw + inset, r * ch + inset), size = cellSize, alpha = alpha)
                            }
                        }
                    }
                },
        )
        if (matrix.rows > cells.rows || matrix.columns > cells.columns) {
            Text(
                stringResource(Res.string.distill_matrix_overflow, cells.rows, matrix.rows, cells.columns, matrix.columns),
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textMuted,
                maxLines = 2,
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(matrix.stateText, modifier = Modifier.weight(1f), style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary, maxLines = 2)
            if (cells.steps > 0) {
                TonalPillButton(stringResource(Res.string.distill_replay), onClick = { replay++ }, height = 32.dp)
            }
        }
        Text(stringResource(Res.string.distill_matrix_legend), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 2)
    }
}

/** Test tag of the [DistillConsensusPanel]. */
const val DISTILL_CONSENSUS_TAG = "distill_consensus"

/**
 * What stands in for the coverage grid when a suite has no tests and no checks: nothing told the options apart, so
 * there is no grid to draw. [openClauses] `> 0` says the options differ only where both were ruled acceptable
 * (`OPEN CLAUSE`, amber); `0` is full agreement, where 0 distinguishing tests were needed (mint).
 */
@Composable
fun DistillConsensusPanel(openClauses: Int, candidateCount: Int, modifier: Modifier = Modifier) {
    val open = openClauses > 0
    val accent = if (open) ModeAccents.Amber else ModeAccents.Mint
    val title = stringResource(if (open) Res.string.distill_consensus_open_title else Res.string.distill_consensus_title)
    val shape = RoundedCornerShape(CounterproofTokens.CardRadius)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CounterproofColors.bgSurface)
            .border(1.dp, ModeAccents.tint(accent, ModeAccents.BORDER_ALPHA), shape)
            .semantics(mergeDescendants = true) {
                contentDescription = "Consensus summary"
                stateDescription = title
            }
            .testTag(DISTILL_CONSENSUS_TAG)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Overline(stringResource(Res.string.distill_matrix_title))
        Text(title, style = CounterproofTypography.titleCard, color = accent)
        Text(
            if (open) stringResource(Res.string.distill_consensus_open_body, openClauses) else stringResource(Res.string.distill_consensus_body),
            style = CounterproofTypography.uiBody,
            color = CounterproofColors.textPrimary,
        )
        Text(stringResource(Res.string.distill_consensus_stats, candidateCount), style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary)
    }
}

/** How long one greedy pick takes to play. */
private const val STEP_MS = 350

@Preview
@Composable
private fun KillMatrixViewPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgCanvas).padding(16.dp)) {
            KillMatrixView(DistillPreviewMatrix.merge, reduceMotion = true)
        }
    }
}

/** A small matrix for previews and tests: `merge-intervals` after two rulings. */
object DistillPreviewMatrix {
    val merge = KillMatrixUi(
        rowLabels = listOf("[[0, 1], [1, 2]]", "[[2, 3], [0, 1]]", "[[0, 3], [1, 2]]", "[[0, 0]]", "[[1, 1], [0, 2]]", "[[5, 6]]"),
        columnLabels = listOf("kill L2", "kill L3", "kill L4", "kill L5", "kill L6", "L2≠L3", "L3≠L4", "L4≠L6", "L5≠L6"),
        cover = listOf(listOf(1, 5, 6), listOf(0, 5), listOf(2, 3, 6, 7), listOf(4, 7, 8), listOf(0, 3), emptyList()),
        steps = listOf(DistillStepUi(2, listOf(2, 3, 6, 7)), DistillStepUi(0, listOf(1, 5)), DistillStepUi(3, listOf(4, 8)), DistillStepUi(1, listOf(0))),
        selected = listOf(2, 0, 3, 1),
        uncoverable = emptyList(),
    )

    /** A 55 by 80 matrix: more than the view draws. */
    val large: KillMatrixUi = KillMatrixUi(
        rowLabels = List(55) { "[$it]" },
        columnLabels = List(80) { "kill L$it" },
        cover = List(55) { r -> listOf(r % 80, (r * 7) % 80) },
        steps = List(10) { DistillStepUi(it, listOf(it % 80)) },
        selected = List(10) { it },
        uncoverable = listOf(79),
    )
}
