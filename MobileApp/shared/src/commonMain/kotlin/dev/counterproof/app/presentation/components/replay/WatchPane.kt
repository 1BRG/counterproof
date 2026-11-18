package dev.counterproof.app.presentation.components.replay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.watch_clear_fork
import dev.counterproof.app.generated.resources.watch_fork
import dev.counterproof.app.generated.resources.watch_fork_changed
import dev.counterproof.app.generated.resources.watch_fork_error
import dev.counterproof.app.generated.resources.watch_fork_same
import dev.counterproof.app.generated.resources.watch_fork_title
import dev.counterproof.app.generated.resources.watch_header
import dev.counterproof.app.generated.resources.watch_no_locals
import dev.counterproof.app.generated.resources.watch_return
import dev.counterproof.app.generated.resources.watch_sealed
import dev.counterproof.app.generated.resources.watch_trap
import dev.counterproof.app.generated.resources.watch_unscrubbable
import dev.counterproof.app.generated.resources.watch_writes
import dev.counterproof.app.presentation.components.builder.NumericKeypad
import dev.counterproof.app.presentation.components.common.HoverInspectBar
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.common.hoverInspect
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * The Watch at the playhead (blueprint Section 7.2): per lane, the step header (step, function, line, call stack,
 * return value or trap), what the statement wrote, and the locals in scope, the ones just written marked with `•`
 * and the ones that differ between lanes with `≠`.
 *
 * Tapping or clicking a local inspects it ([TraceAction.HoverVar]); tapping it again, or the inspect bar, clears it.
 * A press that becomes a scroll inspects nothing, and the inspect bar keeps a fixed height. An Int, Long, Boolean or Char
 * local of a visible, scrubbable lane offers a What-If Fork: a Boolean flips, the others open the [NumericKeypad]; the
 * result ([fork]) shows whether that one value decides the outcome, with a Clear fork chip.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WatchPane(
    watch: WatchUi?,
    hover: HoverUi?,
    fork: ForkUi?,
    forkError: String?,
    onAction: (TraceAction) -> Unit,
    modifier: Modifier = Modifier,
    lanes: Set<Int>? = null,
) {
    var editing by remember { mutableStateOf<Pair<Int, WatchVarUi>?>(null) }
    val shown = watch?.lanes?.filter { lanes == null || it.lane in lanes }.orEmpty()
    val first = shown.firstOrNull()
    Column(
        modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "Watch"
                stateDescription = first?.let { "step ${it.step} · line ${it.line}" } ?: ""
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HoverInspectBar(hover, onClear = { onAction(TraceAction.HoverVar(null)) })
        shown.forEach { lane -> LaneWatch(lane, hover, onAction, onFork = { v -> editing = lane.lane to v }) }
        if (fork != null) {
            val text = stringResource(
                if (fork.outcomeChanged) Res.string.watch_fork_changed else Res.string.watch_fork_same,
                fork.name,
                fork.newValue,
                fork.step,
                fork.output,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MonoText(
                    text,
                    style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
                    modifier = Modifier.align(Alignment.CenterVertically).semantics { contentDescription = "Fork result" },
                )
                AssistChip(
                    onClick = { onAction(TraceAction.ClearFork) },
                    label = { Text(stringResource(Res.string.watch_clear_fork), style = MonoType.caption, color = BenchTokens.TextPrimary) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = BenchTokens.SurfaceRaised),
                )
            }
        }
        if (forkError != null) MonoText(stringResource(Res.string.watch_fork_error, forkError), style = MonoType.caption)
    }

    editing?.let { (lane, v) ->
        val (lo, hi) = when (v.type) {
            ForkableType.Int -> Int.MIN_VALUE.toLong() to Int.MAX_VALUE.toLong()
            ForkableType.Char -> 0L to Char.MAX_VALUE.code.toLong()
            else -> Long.MIN_VALUE to Long.MAX_VALUE
        }
        NumericKeypad(
            title = stringResource(Res.string.watch_fork_title, v.name, first?.step ?: 0L),
            initial = v.raw,
            lo = lo,
            hi = hi,
            onDone = { value ->
                editing = null
                onAction(TraceAction.Fork(lane, v.slot, v.name, value))
            },
            onDismiss = { editing = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LaneWatch(lane: WatchLaneUi, hover: HoverUi?, onAction: (TraceAction) -> Unit, onFork: (WatchVarUi) -> Unit) {
    val color = LaneColors.of(lane.lane)
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(6.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val stack = if (lane.callStack.size > 1) " · ${lane.callStack.joinToString(" › ")}" else ""
        MonoText(
            stringResource(Res.string.watch_header, lane.label, lane.step, lane.functionName.ifEmpty { "—" }, lane.line) + stack,
            style = MonoType.caption.copy(color = color),
            maxLines = 2,
        )
        lane.returnValue?.let { MonoText(stringResource(Res.string.watch_return, it), style = MonoType.caption.copy(color = BenchTokens.TextPrimary)) }
        lane.trap?.let { MonoText(stringResource(Res.string.watch_trap, it), style = MonoType.caption.copy(color = BenchTokens.TextPrimary)) }
        when {
            lane.sealed -> MonoText(stringResource(Res.string.watch_sealed), style = MonoType.caption)

            !lane.scrubbable -> MonoText(stringResource(Res.string.watch_unscrubbable), style = MonoType.caption)

            else -> {
                if (lane.writes.isNotEmpty()) {
                    MonoText(stringResource(Res.string.watch_writes, lane.writes.joinToString(", ")), style = MonoType.caption, maxLines = 2)
                }
                if (lane.locals.isEmpty()) MonoText(stringResource(Res.string.watch_no_locals), style = MonoType.caption)
                lane.locals.forEach { v ->
                    val hovered = hover?.name == v.name
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (hovered) BenchTokens.Grid else BenchTokens.SurfaceRaised)
                            .hoverInspect(v.name, hovered) { onAction(TraceAction.HoverVar(it)) }
                            .semantics(mergeDescendants = true) {
                                contentDescription = "${lane.label} ${v.name} = ${v.value}${if (v.written) ", written" else ""}${if (v.differs) ", differs" else ""}"
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MonoText(if (v.written) "•" else " ", style = MonoType.value.copy(color = color), modifier = Modifier.width(12.dp))
                        MonoText(v.name, style = MonoType.value.copy(color = BenchTokens.TextMuted), modifier = Modifier.width(88.dp), maxLines = 1)
                        MonoText(
                            v.value,
                            style = MonoType.value.copy(
                                color = BenchTokens.TextPrimary,
                                fontWeight = if (v.written) FontWeight.Bold else FontWeight.Medium,
                            ),
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        if (v.differs) MonoText("≠", style = MonoType.value.copy(color = BenchTokens.TextPrimary))
                        Spacer(Modifier.width(4.dp))
                        if (v.type != ForkableType.None) {
                            AssistChip(
                                onClick = {
                                    if (v.type == ForkableType.Boolean) {
                                        onAction(TraceAction.Fork(lane.lane, v.slot, v.name, if (v.raw != 0L) 0L else 1L))
                                    } else {
                                        onFork(v)
                                    }
                                },
                                modifier = Modifier.semantics { contentDescription = "Fork ${v.name}" },
                                label = { Text(stringResource(Res.string.watch_fork), style = MonoType.caption, color = BenchTokens.TextPrimary) },
                                colors = AssistChipDefaults.assistChipColors(containerColor = BenchTokens.Surface),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun WatchPanePreview() {
    val trace = ReplayPreviewData.trace
    AppTheme(isDarkMode = true) {
        WatchPane(trace.watch, trace.hover, trace.fork, null, onAction = {}, modifier = Modifier.background(BenchTokens.Surface).padding(8.dp))
    }
}
