package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.arena_counterexample_title
import dev.counterproof.app.generated.resources.arena_minimal_input
import dev.counterproof.app.generated.resources.arena_minimal_shrunk_from
import dev.counterproof.app.generated.resources.arena_minimal_title
import dev.counterproof.app.generated.resources.arena_move_bug
import dev.counterproof.app.generated.resources.arena_moves_empty
import dev.counterproof.app.generated.resources.arena_moves_title
import dev.counterproof.app.generated.resources.grade_out_of_contract
import dev.counterproof.app.generated.resources.history_chip
import dev.counterproof.app.generated.resources.history_description
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.bench.AttemptChipUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * The counterexample a puzzle ended on, as the compact summary under the move log: the input, each version's output
 * (`Buggy 2`, `Expected 1`) and where it was shrunk from. [minimal] titles it "Minimal counterexample".
 */
data class CounterexampleSummaryUi(
    val minimal: Boolean,
    val input: String,
    val outputs: List<Pair<String, String>>,
    val shrunkFrom: String?,
)

/**
 * The Moves tab (`DESIGN.md`, Play arena): a numbered log of [history] — `#1 · [5, 1, 8] · Warmer · 41% · ↗` — where
 * each row restores its move through [onSelect], then the [summary] card once a counterexample is stored, then
 * [actions] (Shrink, Share Proof) pinned at the bottom. Rows read "Move 4 · Minimal Bug" to screen readers and tests.
 *
 * During play a move has no grade yet (grades are set when the puzzle ends), so its row shows the Eval reading and,
 * when it made the versions disagree, "Bug Found" in [BenchTokens.Signal].
 */
@Composable
fun MoveLogPanel(
    history: List<AttemptChipUi>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    summary: CounterexampleSummaryUi? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val description = stringResource(Res.string.history_description)
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Eyebrow(stringResource(Res.string.arena_moves_title), Modifier.weight(1f))
            if (history.isNotEmpty()) MonoText("${history.size}", style = MonoType.caption, maxLines = 1)
        }
        if (history.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = description }) {
                Text(
                    stringResource(Res.string.arena_moves_empty),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    fontSize = 13.sp,
                    color = BenchTokens.TextMuted,
                )
            }
        } else {
            val listState = rememberLazyListState()
            LaunchedEffect(history.size) { listState.animateScrollToItem(history.lastIndex) }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = description },
                state = listState,
            ) {
                items(history, key = { it.ordinal }) { MoveRow(it, onSelect) }
            }
        }
        if (summary != null) {
            HorizontalDivider(thickness = 1.dp, color = BenchTokens.Grid)
            CounterexampleSummary(summary)
        }
        if (actions != null) {
            HorizontalDivider(thickness = 1.dp, color = BenchTokens.Grid)
            Box(Modifier.fillMaxWidth().padding(16.dp)) { actions() }
        }
    }
}

@Composable
private fun MoveRow(move: AttemptChipUi, onSelect: (Int) -> Unit) {
    val grade = move.grade
    val label = stringResource(Res.string.history_chip, move.ordinal, gradeLabel(grade))
    val bug = stringResource(Res.string.arena_move_bug)
    val invalid = stringResource(Res.string.grade_out_of_contract)
    val (status, statusColor) = when {
        grade != null -> gradeLabel(grade) to gradeColor(grade)
        move.split -> bug to BenchTokens.Signal
        !move.valid -> invalid to BenchTokens.Contract
        else -> "" to BenchTokens.TextMuted
    }
    val hot = move.split || grade == AttemptGrade.Witness || grade == AttemptGrade.MinimalWitness
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(if (move.isCurrent) BenchTokens.SurfaceElevated else Color.Transparent)
            .clickable { onSelect(move.ordinal) }
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                selected = move.isCurrent
                onClick {
                    onSelect(move.ordinal)
                    true
                }
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MonoText("#${move.ordinal}", modifier = Modifier.width(28.dp), style = MonoType.caption, maxLines = 1)
        Text(
            move.inputText.ifEmpty { "—" },
            modifier = Modifier.weight(1f),
            style = MonoType.value,
            color = BenchTokens.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (status.isNotEmpty()) Text(status, fontSize = 11.sp, color = statusColor, maxLines = 1)
        MonoText(
            "${(move.proximity.coerceIn(0f, 1f) * 100).roundToInt()}%",
            modifier = Modifier.width(40.dp),
            style = MonoType.value,
            color = if (hot) BenchTokens.Signal else BenchTokens.TextSecondary,
            maxLines = 1,
        )
        if (grade != null) {
            GradeGlyph(grade, size = 20.dp)
        } else {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(6.dp).background(if (move.split) BenchTokens.Signal else BenchTokens.Grid, CircleShape))
            }
        }
    }
}

/** "MINIMAL COUNTEREXAMPLE" with Input, each output and Shrunk from, as label/value rows on the panel's surface. */
@Composable
fun CounterexampleSummary(summary: CounterexampleSummaryUi, modifier: Modifier = Modifier) {
    val title = stringResource(if (summary.minimal) Res.string.arena_minimal_title else Res.string.arena_counterexample_title)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) { contentDescription = title },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Eyebrow(title)
        SummaryRow(stringResource(Res.string.arena_minimal_input), summary.input, BenchTokens.TextPrimary)
        summary.outputs.forEachIndexed { i, (label, value) ->
            SummaryRow(label, value, if (i == 0) BenchTokens.Signal else BenchTokens.TextPrimary)
        }
        summary.shrunkFrom?.let { SummaryRow(stringResource(Res.string.arena_minimal_shrunk_from), it, BenchTokens.TextMuted) }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, valueColor: Color) {
    Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 13.sp, color = BenchTokens.TextSecondary, maxLines = 1)
        MonoText(value, style = MonoType.value, color = valueColor, maxLines = 1)
    }
}

@Preview
@Composable
private fun MoveLogPanelPreview() {
    AppTheme(isDarkMode = true) {
        Box(Modifier.background(BenchTokens.SurfaceRaised).width(380.dp).height(520.dp)) {
            MoveLogPanel(
                history = listOf(
                    AttemptChipUi(1, AttemptGrade.Advance, 0.41f, false, "[5, 1, 8]"),
                    AttemptChipUi(2, AttemptGrade.Advance, 0.58f, false, "[1, 2, 3, 4]"),
                    AttemptChipUi(3, AttemptGrade.Drift, 0.22f, false, "[9, 4, 2]"),
                    AttemptChipUi(4, AttemptGrade.NearMiss, 0.88f, false, "[2, 3, 5]"),
                    AttemptChipUi(5, AttemptGrade.Witness, 1f, false, "[7, 3, 3, 9, 4]", split = true),
                    AttemptChipUi(6, AttemptGrade.MinimalWitness, 1f, true, "[0, 0]", split = true),
                ),
                onSelect = {},
                summary = CounterexampleSummaryUi(true, "[0, 0]", listOf("Buggy" to "2", "Expected" to "1"), "[7, 3, 3, 9, 4]"),
            )
        }
    }
}
