package dev.counterproof.app.presentation.components.rulings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.rulings_classes_empty
import dev.counterproof.app.generated.resources.rulings_matched_truth
import dev.counterproof.app.generated.resources.rulings_missed_truth
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/**
 * Every discovered disagreement (keyed by its stable id) and every stored vote whose group is gone: status, hits, the
 * representative input, the partition, Auto-Check flags, the decision, and (only once the puzzle is closed; the rows
 * carry it already masked) whether the vote matched the answer key. Tapping an open row brings its card to the front
 * of the deck through [onOpenClass]. [front] marks the row on the deck. Borderless `bgSurface` rows; the front row
 * lifts to `bgSelected`.
 */
@Composable
fun ClassList(
    rows: List<ClassRowUi>,
    onOpenClass: (Int) -> Unit,
    modifier: Modifier = Modifier,
    front: Int? = null,
) {
    if (rows.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Text(stringResource(Res.string.rulings_classes_empty), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted)
        }
        return
    }
    LazyColumn(
        modifier.semantics { contentDescription = "Class list" },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(rows, key = { it.rowKey }) { row -> ClassRow(row, front = row.classId != null && row.classId == front, onOpenClass) }
    }
}

@Composable
private fun ClassRow(row: ClassRowUi, front: Boolean, onOpenClass: (Int) -> Unit) {
    val truth = row.matchedTruth?.let { stringResource(if (it) Res.string.rulings_matched_truth else Res.string.rulings_missed_truth) }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (front) CounterproofColors.bgSelected else CounterproofColors.bgSurface)
            .then(if (row.canOpen) Modifier.clickable(onClickLabel = "Vote on this disagreement") { row.classId?.let(onOpenClass) } else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = if (row.classId != null) "Class ${row.classId}" else "Vote ${row.rowKey}"
                stateDescription = listOfNotNull(row.statusText, row.decisionText, truth).joinToString(" · ")
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusTag(row.status, row.statusText)
            Text(
                row.representativeText,
                modifier = Modifier.weight(1f),
                style = CounterproofTypography.codeInline,
                color = CounterproofColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("×${row.hits}", style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary, maxLines = 1)
        }
        Text(partitionLetters(row.partitionText), style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary, maxLines = 1)
        row.guardTexts.forEach { Text(it, style = CounterproofTypography.uiCaption, color = CounterproofColors.warning, maxLines = 1) }
        val line = listOfNotNull(row.decisionText, truth).joinToString(" · ")
        if (line.isNotEmpty()) Text(line, style = CounterproofTypography.uiCaption, color = CounterproofColors.textPrimary, maxLines = 1)
    }
}

/**
 * The partition `0,1,2,4,5 | 3,6` relabelled at render time with the option letters used everywhere else
 * (`A, B, C, E, F | D, G`). Anything that is not a candidate index is kept as it is.
 */
internal fun partitionLetters(partition: String): String = partition.split(" | ").joinToString(" | ") { block ->
    block.split(",").joinToString(", ") { token ->
        token.trim().toIntOrNull()?.let(::optionLetter) ?: token.trim()
    }
}

@Composable
private fun StatusTag(status: ClassStatus, text: String) {
    when (status) {
        ClassStatus.Open -> MetaPill(text, fill = CounterproofColors.buggyTint, ink = CounterproofColors.textPrimary, height = 22.dp)
        ClassStatus.OpenClause -> MetaPill(text, fill = CounterproofColors.warningTint, ink = CounterproofColors.warning, height = 22.dp)
        ClassStatus.Ruled, ClassStatus.Closed -> MetaPill(text, fill = CounterproofColors.bgElevated, ink = CounterproofColors.textSecondary, height = 22.dp)
    }
}

@Preview
@Composable
private fun ClassListPreview() {
    CounterproofPreviewTheme {
        Box(Modifier.fillMaxSize().background(CounterproofColors.bgRail).padding(16.dp)) {
            ClassList(RulingsPreviewCards.classes, onOpenClass = {}, front = 3)
        }
    }
}
