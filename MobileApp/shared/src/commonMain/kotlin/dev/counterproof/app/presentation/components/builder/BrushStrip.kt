package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_brushes
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.audio.PresetShape
import dev.counterproof.app.presentation.components.studio.PresetPill
import dev.counterproof.app.presentation.screens.bench.BrushUi
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import org.jetbrains.compose.resources.stringResource

/**
 * One-tap input presets for the selected parameter (the case's featured presets first), as a borderless, horizontally
 * scrolling row of [PresetPill]s that never squeeze below their readable size. A tap applies and commits.
 */
@Composable
fun BrushStrip(
    brushes: List<BrushUi>,
    onBrush: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    pillHeight: Dp = CounterproofTokens.PillHeight,
) {
    if (brushes.isEmpty()) return
    val title = stringResource(Res.string.builder_brushes)
    val sound = LocalStudioSound.current
    // A new set of presets (another input selected) starts flush left: no scroll offset carried over clips its first chip.
    val listState = remember(brushes.map { it.id }) { LazyListState() }
    LazyRow(
        modifier.fillMaxWidth().height(pillHeight).semantics { contentDescription = title },
        state = listState,
        contentPadding = PaddingValues(0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(brushes, key = { it.id }) { brush ->
            PresetPill(
                text = brush.label,
                onClick = {
                    sound.faderPreset(PresetShape.of(brush.id + " " + brush.label))
                    onBrush(brush.id)
                },
                enabled = enabled,
                height = pillHeight,
            )
        }
    }
}

@Preview
@Composable
private fun BrushStripPreview() {
    CounterproofPreviewTheme {
        BrushStrip(
            brushes = listOf(BrushUi("triangle", "Triangle + isolated"), BrushUi("connected", "Connected"), BrushUi("cycle", "Cycle"), BrushUi("random", "Random")),
            onBrush = {},
            modifier = Modifier.background(CounterproofColors.bgCanvas).padding(12.dp),
        )
    }
}
