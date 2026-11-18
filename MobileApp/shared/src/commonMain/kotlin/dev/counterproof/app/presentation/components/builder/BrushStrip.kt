package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_brushes
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.bench.BrushUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/** One-tap brushes for the selected parameter, the case's featured brushes first. A tap applies and commits. */
@Composable
fun BrushStrip(
    brushes: List<BrushUi>,
    onBrush: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (brushes.isEmpty()) return
    val title = stringResource(Res.string.builder_brushes)
    Column(modifier.fillMaxWidth().semantics { contentDescription = title }) {
        MonoText(title, style = MonoType.caption, modifier = Modifier.padding(bottom = 2.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(brushes, key = { it.id }) { brush ->
                AssistChip(
                    onClick = { onBrush(brush.id) },
                    enabled = enabled,
                    label = { Text(brush.label, style = MonoType.caption, color = BenchTokens.TextPrimary) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = BenchTokens.SurfaceRaised),
                )
            }
        }
    }
}

@Preview
@Composable
private fun BrushStripPreview() {
    AppTheme(isDarkMode = true) {
        BrushStrip(
            brushes = listOf(BrushUi("all-equal", "All equal"), BrushUi("sorted-up", "Sorted up"), BrushUi("random", "Random")),
            onBrush = {},
            modifier = Modifier.background(BenchTokens.Surface).padding(12.dp),
        )
    }
}
