package dev.counterproof.app.presentation.components.rulings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.rulings_classes_empty
import dev.counterproof.app.generated.resources.rulings_matched_truth
import dev.counterproof.app.generated.resources.rulings_missed_truth
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * Every discovered class (keyed by its stable id) and every stored ruling whose class is gone: status, hits, the
 * representative, the partition blocks, guard flags, the decision, and (only once the case is closed; the rows carry
 * it already masked) whether the ruling matched the stored truth. Tapping an open class brings its card to the front
 * of the deck through [onOpenClass]. [front] marks the class on the deck.
 */
@Composable
fun ClassList(
    rows: List<ClassRowUi>,
    onOpenClass: (Int) -> Unit,
    modifier: Modifier = Modifier,
    front: Int? = null,
) {
    if (rows.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(12.dp)) {
            MonoText(stringResource(Res.string.rulings_classes_empty), style = MonoType.caption)
        }
        return
    }
    LazyColumn(
        modifier.semantics { contentDescription = "Class list" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(rows, key = { it.rowKey }) { row -> ClassRow(row, front = row.classId != null && row.classId == front, onOpenClass) }
    }
}

@Composable
private fun ClassRow(row: ClassRowUi, front: Boolean, onOpenClass: (Int) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val truth = row.matchedTruth?.let { stringResource(if (it) Res.string.rulings_matched_truth else Res.string.rulings_missed_truth) }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = BenchTokens.MinTouch)
            .background(if (front) BenchTokens.Grid else BenchTokens.SurfaceRaised, shape)
            .then(if (row.canOpen) Modifier.clickable(onClickLabel = "Rule on this class") { row.classId?.let(onOpenClass) } else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = if (row.classId != null) "Class ${row.classId}" else "Ruling ${row.rowKey}"
                stateDescription = listOfNotNull(row.statusText, row.decisionText, truth).joinToString(" · ")
            },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusTag(row.status, row.statusText)
            MonoText(row.representativeText, modifier = Modifier.weight(1f), style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1)
            MonoText("×${row.hits}", style = MonoType.caption, maxLines = 1)
        }
        MonoText(row.partitionText, style = MonoType.caption, maxLines = 1)
        row.guardTexts.forEach { MonoText("⚠ $it", style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 1) }
        val line = listOfNotNull(row.decisionText, truth).joinToString(" · ")
        if (line.isNotEmpty()) MonoText(line, style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 1)
    }
}

@Composable
private fun StatusTag(status: ClassStatus, text: String) {
    val color = when (status) {
        ClassStatus.Open, ClassStatus.OpenClause -> BenchTokens.TextPrimary
        ClassStatus.Ruled, ClassStatus.Closed -> BenchTokens.TextMuted
    }
    MonoText(
        text,
        modifier = Modifier.border(1.dp, color, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
        style = MonoType.caption.copy(color = color),
        maxLines = 1,
    )
}

@Preview
@Composable
private fun ClassListPreview() {
    AppTheme(isDarkMode = true) {
        Box(Modifier.fillMaxSize().background(BenchTokens.Surface).padding(12.dp)) {
            ClassList(RulingsPreviewCards.classes, onOpenClass = {}, front = 3)
        }
    }
}
