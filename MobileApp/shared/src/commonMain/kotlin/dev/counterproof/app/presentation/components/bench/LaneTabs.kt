package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lane_struck
import dev.counterproof.app.generated.resources.lane_toggle
import dev.counterproof.app.generated.resources.lane_trap
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.bench.LaneUi
import dev.counterproof.app.presentation.screens.bench.OutputChipUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * One tab per lane: a visibility swatch in the lane's colour (filled = shown; keys 1 to 7 do the same) and the label.
 * A struck lane keeps its hue at 35% with a strike line; a sealed lane says so. Colour is never the only signal.
 */
@Composable
fun LaneTabs(
    lanes: List<LaneUi>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onToggleVisibility: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        lanes.forEach { lane ->
            val color = if (lane.struck) LaneColors.struck(lane.index) else LaneColors.of(lane.index)
            val isSelected = lane.index == selected
            Row(
                Modifier
                    .heightIn(min = BenchTokens.MinTouch)
                    .background(if (isSelected) BenchTokens.SurfaceRaised else Color.Transparent, RoundedCornerShape(8.dp))
                    .then(if (isSelected) Modifier.border(1.dp, color, RoundedCornerShape(8.dp)) else Modifier)
                    .clickable(role = Role.Tab) { onSelect(lane.index) }
                    .semantics { this.selected = isSelected }
                    .padding(start = 4.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val toggle = stringResource(Res.string.lane_toggle, lane.label)
                Box(
                    Modifier
                        .sizeIn(minWidth = 36.dp, minHeight = 36.dp)
                        .clickable(role = Role.Checkbox) { onToggleVisibility(lane.index) }
                        .semantics {
                            contentDescription = toggle
                            stateDescription = if (lane.visible) "shown" else "hidden"
                            role = Role.Checkbox
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Spacer(
                        Modifier
                            .size(12.dp)
                            .border(2.dp, color, CircleShape)
                            .then(if (lane.visible) Modifier.background(color, CircleShape) else Modifier),
                    )
                }
                Column {
                    MonoText(
                        lane.label,
                        style = MonoType.value.copy(textDecoration = if (lane.struck) TextDecoration.LineThrough else null),
                        color = if (lane.struck) BenchTokens.TextMuted else BenchTokens.TextPrimary,
                        maxLines = 1,
                    )
                    val role = lane.role.name.lowercase()
                    val tags = listOfNotNull(role, if (lane.sealed) "hidden" else null, if (lane.struck) stringResource(Res.string.lane_struck) else null)
                    MonoText(tags.joinToString(" · "), style = MonoType.caption, maxLines = 1)
                }
            }
        }
    }
}

/**
 * One chip per lane output: the lane's colour, its label and the rendered value (or trap). When the lanes split,
 * chips outside the majority block get a [BenchTokens.Signal] outline.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LaneOutputs(
    outputs: List<OutputChipUi>,
    lanes: List<LaneUi>,
    split: Boolean,
    modifier: Modifier = Modifier,
) {
    val majority = outputs.groupingBy { it.block }.eachCount().maxByOrNull { it.value }?.key
    val trap = stringResource(Res.string.lane_trap)
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        outputs.forEach { out ->
            val lane = lanes.firstOrNull { it.index == out.lane }
            if (lane != null && !lane.visible) return@forEach
            val label = lane?.label ?: "#${out.lane}"
            val parted = split && out.block != majority
            Row(
                Modifier
                    .background(BenchTokens.SurfaceRaised, RoundedCornerShape(6.dp))
                    .border(1.dp, if (parted) BenchTokens.Signal else BenchTokens.Grid, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Spacer(Modifier.size(8.dp).background(LaneColors.of(out.lane), CircleShape))
                MonoText(label, style = MonoType.caption, maxLines = 1)
                MonoText(
                    if (out.isTrap) "$trap ${out.text}" else out.text,
                    color = if (out.isTrap) BenchTokens.Contract else BenchTokens.TextPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Preview
@Composable
private fun LaneTabsPreview() {
    val lanes = listOf(
        LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false),
        LaneUi(1, "Reference", LaneRole.REFERENCE, sealed = true),
        LaneUi(2, "Variant C", LaneRole.VARIANT, sealed = false, struck = true, visible = false),
    )
    AppTheme(isDarkMode = true) {
        Column(Modifier.background(BenchTokens.Surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LaneTabs(lanes, selected = 0, onSelect = {}, onToggleVisibility = {})
            LaneOutputs(listOf(OutputChipUi(0, "3", false, 0), OutputChipUi(1, "2", false, 1)), lanes, split = true)
        }
    }
}
