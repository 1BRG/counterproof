package dev.counterproof.app.presentation.components.replay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.slice_inputs
import dev.counterproof.app.generated.resources.slice_no_inputs
import dev.counterproof.app.generated.resources.slice_off_hint
import dev.counterproof.app.generated.resources.slice_summary
import dev.counterproof.app.generated.resources.slice_toggle
import dev.counterproof.app.generated.resources.slice_unscrubbable
import dev.counterproof.app.generated.resources.trace_cd_slice
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * The causal Slice bar (blueprint Sections 4.4 and 7.2): "17 of 1,204 steps · 6 of 14 lines · inputs a[1], a[2]",
 * a Slice on / off chip and one badge per input the slice reads. When the run is not [scrubbable] (over
 * `ScrubLimits.MAX_SCRUB_STEPS` steps or `MAX_SCRUB_HEAP_CELLS` heap cells) it says to reduce the witness first;
 * line heat and totals stay visible elsewhere.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SliceOverlay(
    slice: SliceUi?,
    scrubbable: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!scrubbable || slice == null) {
        if (!scrubbable) {
            MonoText(
                stringResource(Res.string.slice_unscrubbable),
                modifier = modifier.fillMaxWidth().semantics { contentDescription = "Root Cause unavailable" },
                style = MonoType.caption,
            )
        }
        return
    }
    val summary = stringResource(
        Res.string.slice_summary,
        groupDigits(slice.stepCount.toLong()),
        groupDigits(slice.totalSteps),
        slice.lines.size,
        slice.totalLines,
    )
    val inputs = if (slice.inputLabels.isEmpty()) {
        stringResource(Res.string.slice_no_inputs)
    } else {
        stringResource(Res.string.slice_inputs, slice.inputLabels.joinToString(", "))
    }
    val toggleCd = stringResource(Res.string.trace_cd_slice)
    Column(
        modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = false) {
                contentDescription = "Root Cause"
                stateDescription = "${if (slice.enabled) "on" else "off"} · $summary · $inputs"
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
            FilterChip(
                selected = slice.enabled,
                onClick = onToggle,
                modifier = Modifier.semantics { contentDescription = toggleCd }.align(Alignment.CenterVertically),
                label = { Text(stringResource(Res.string.slice_toggle), style = MonoType.caption, color = BenchTokens.TextPrimary) },
                colors = FilterChipDefaults.filterChipColors(containerColor = BenchTokens.Surface, selectedContainerColor = BenchTokens.SurfaceRaised),
            )
            MonoText("$summary · $inputs", style = MonoType.caption.copy(color = if (slice.enabled) BenchTokens.TextPrimary else BenchTokens.TextMuted), modifier = Modifier.align(Alignment.CenterVertically))
        }
        if (!slice.enabled) {
            MonoText(stringResource(Res.string.slice_off_hint), style = MonoType.caption.copy(color = BenchTokens.TextMuted))
        }
        if (slice.inputLabels.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                slice.inputLabels.forEach { label ->
                    MonoText(
                        label,
                        style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
                        modifier = Modifier
                            .background(if (slice.enabled) BenchTokens.Grid else BenchTokens.SurfaceRaised, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Preview
@Composable
private fun SliceOverlayPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(BenchTokens.Surface).padding(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SliceOverlay(ReplayPreviewData.trace.slice, scrubbable = true, onToggle = {})
            SliceOverlay(null, scrubbable = false, onToggle = {})
        }
    }
}
