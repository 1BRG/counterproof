package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.history_chip
import dev.counterproof.app.generated.resources.history_description
import dev.counterproof.app.generated.resources.history_empty
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.bench.AttemptChipUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/** The session's committed probes, oldest first: grade glyph, ordinal and a proximity tick. Tapping one restores it. */
@Composable
fun ProbeHistoryStrip(
    history: List<AttemptChipUi>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(Res.string.history_description)
    if (history.isEmpty()) {
        Box(modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = description }, contentAlignment = Alignment.CenterStart) {
            MonoText(stringResource(Res.string.history_empty), style = MonoType.caption, maxLines = 2)
        }
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(history.size) { listState.animateScrollToItem(history.lastIndex) }
    LazyRow(
        modifier.fillMaxWidth().semantics { contentDescription = description },
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(history, key = { it.ordinal }) { chip -> HistoryChip(chip, onSelect) }
    }
}

@Composable
private fun HistoryChip(chip: AttemptChipUi, onSelect: (Int) -> Unit) {
    val label = stringResource(Res.string.history_chip, chip.ordinal, gradeLabel(chip.grade))
    val color = gradeColor(chip.grade)
    Column(
        Modifier
            .width(44.dp)
            .heightIn(min = 48.dp)
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(6.dp))
            .then(if (chip.isCurrent) Modifier.border(1.dp, BenchTokens.TextMuted, RoundedCornerShape(6.dp)) else Modifier)
            .clickable { onSelect(chip.ordinal) }
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                selected = chip.isCurrent
                onClick {
                    onSelect(chip.ordinal)
                    true
                }
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        GradeGlyph(chip.grade)
        MonoText("${chip.ordinal}", style = MonoType.caption, maxLines = 1)
        val proximity = chip.proximity.coerceIn(0f, 1f)
        Spacer(
            Modifier.width(28.dp).height(3.dp).drawWithCache {
                onDrawBehind {
                    drawRect(BenchTokens.GaugeTrack)
                    drawRect(color, Offset.Zero, Size(size.width * proximity, size.height))
                }
            },
        )
    }
}

@Preview
@Composable
private fun ProbeHistoryStripPreview() {
    AppTheme(isDarkMode = true) {
        ProbeHistoryStrip(
            history = listOf(
                AttemptChipUi(1, AttemptGrade.Hold, 0.2f, false),
                AttemptChipUi(2, AttemptGrade.Advance, 0.88f, false),
                AttemptChipUi(3, AttemptGrade.OutOfContract, 0f, false),
                AttemptChipUi(4, AttemptGrade.NearMiss, 0.95f, false),
                AttemptChipUi(5, AttemptGrade.Witness, 1f, true),
            ),
            onSelect = {},
            modifier = Modifier.background(BenchTokens.Surface).padding(12.dp),
        )
    }
}
