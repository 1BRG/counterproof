package dev.counterproof.app.presentation.components.replay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.solve_buggy_code
import dev.counterproof.app.generated.resources.solve_expected
import dev.counterproof.app.generated.resources.watch_at_line
import dev.counterproof.app.generated.resources.watch_cd_differs
import dev.counterproof.app.generated.resources.watch_cd_written
import dev.counterproof.app.generated.resources.watch_clear_fork
import dev.counterproof.app.generated.resources.watch_description
import dev.counterproof.app.generated.resources.watch_fork_cd
import dev.counterproof.app.generated.resources.watch_fork_changed
import dev.counterproof.app.generated.resources.watch_fork_error
import dev.counterproof.app.generated.resources.watch_fork_hint
import dev.counterproof.app.generated.resources.watch_fork_result_cd
import dev.counterproof.app.generated.resources.watch_fork_same
import dev.counterproof.app.generated.resources.watch_fork_title
import dev.counterproof.app.generated.resources.watch_header
import dev.counterproof.app.generated.resources.watch_no_locals
import dev.counterproof.app.generated.resources.watch_return
import dev.counterproof.app.generated.resources.watch_sealed
import dev.counterproof.app.generated.resources.watch_state
import dev.counterproof.app.generated.resources.watch_trap
import dev.counterproof.app.generated.resources.watch_unscrubbable
import dev.counterproof.app.generated.resources.watch_var_cd
import dev.counterproof.app.generated.resources.watch_variables
import dev.counterproof.app.generated.resources.watch_writes
import dev.counterproof.app.presentation.components.builder.NumericKeypad
import dev.counterproof.app.presentation.components.common.HoverInspectBar
import dev.counterproof.app.presentation.components.common.hoverInspect
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/**
 * The Variables panel at the playhead (blueprint Section 7.2): a `VARIABLES · at line N` header, then per
 * implementation its step header (step, function, line, call stack, return value or crash), what the statement wrote,
 * and its locals as JetBrains Mono `name = value` pills (`•` just written, `≠` differs between implementations).
 *
 * Tapping or clicking a pill inspects the variable ([TraceAction.HoverVar]); tapping it again, or the inspect bar,
 * clears it. A press that becomes a scroll inspects nothing, and the inspect bar keeps a fixed height.
 *
 * The What-If fork is scalar-only: an Int, Long, Boolean or Char local (`ForkableType != None`) of a scrubbable
 * implementation shows a dashed underline and a `✎` button (a Boolean flips, the others open the [NumericKeypad]);
 * graphs, arrays, strings and intervals stay read-only pills with no edit mark. The result ([fork]) shows whether that
 * one value decides the outcome, with a Clear button.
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
    showInspectBar: Boolean = true,
) {
    var editing by remember { mutableStateOf<Pair<Int, WatchVarUi>?>(null) }
    val shown = watch?.lanes?.filter { lanes == null || it.lane in lanes }.orEmpty()
    val first = shown.firstOrNull()
    val anyForkable = shown.any { l -> !l.sealed && l.scrubbable && l.locals.any { it.type != ForkableType.None } }
    val description = stringResource(Res.string.watch_description)
    val stepState = first?.let { stringResource(Res.string.watch_state, it.step, it.line) } ?: ""
    val forkResult = stringResource(Res.string.watch_fork_result_cd)
    Column(
        modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = description
                stateDescription = stepState
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.watch_variables), style = CounterproofTypography.microOverline, color = CounterproofColors.textMuted, modifier = Modifier.weight(1f))
            first?.let { Text(stringResource(Res.string.watch_at_line, it.line), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted) }
        }
        if (anyForkable && fork == null) {
            Text(stringResource(Res.string.watch_fork_hint), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        }
        if (showInspectBar) HoverInspectBar(hover, onClear = { onAction(TraceAction.HoverVar(null)) })
        shown.forEach { lane -> LaneWatch(lane, showHeader = shown.size > 1, hover, onAction, onFork = { v -> editing = lane.lane to v }) }
        if (fork != null) {
            val text = stringResource(
                if (fork.outcomeChanged) Res.string.watch_fork_changed else Res.string.watch_fork_same,
                fork.name,
                fork.newValue,
                fork.step,
                fork.output,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text,
                    style = CounterproofTypography.uiCaption,
                    color = if (fork.outcomeChanged) CounterproofColors.rootCause else CounterproofColors.textPrimary,
                    modifier = Modifier.align(Alignment.CenterVertically).semantics { contentDescription = forkResult },
                )
                Text(
                    stringResource(Res.string.watch_clear_fork),
                    style = CounterproofTypography.uiCaption,
                    color = CounterproofColors.textPrimary,
                    modifier = Modifier
                        .height(CounterproofTokens.PillHeightCompact)
                        .clip(CircleShape)
                        .background(CounterproofColors.bgElevated)
                        .clickable(role = Role.Button) { onAction(TraceAction.ClearFork) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        if (forkError != null) Text(stringResource(Res.string.watch_fork_error, forkError), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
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
private fun LaneWatch(lane: WatchLaneUi, showHeader: Boolean, hover: HoverUi?, onAction: (TraceAction) -> Unit, onFork: (WatchVarUi) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showHeader || lane.callStack.size > 1) {
            val stack = if (lane.callStack.size > 1) " · ${lane.callStack.joinToString(" › ")}" else ""
            Text(
                stringResource(Res.string.watch_header, watchLaneLabel(lane.label), lane.step, lane.functionName.ifEmpty { "—" }, lane.line) + stack,
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        lane.returnValue?.let { Text(stringResource(Res.string.watch_return, it), style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary) }
        lane.trap?.let { Text(stringResource(Res.string.watch_trap, it), style = CounterproofTypography.codeInline, color = CounterproofColors.error) }
        when {
            lane.sealed -> Text(stringResource(Res.string.watch_sealed), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)

            !lane.scrubbable -> Text(stringResource(Res.string.watch_unscrubbable), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)

            else -> {
                if (lane.writes.isNotEmpty()) {
                    Text(stringResource(Res.string.watch_writes, lane.writes.joinToString(", ")), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 2)
                }
                if (lane.locals.isEmpty()) Text(stringResource(Res.string.watch_no_locals), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    lane.locals.forEach { v -> VariablePill(lane, v, hovered = hover?.name == v.name, onAction, onFork) }
                }
            }
        }
    }
}

/**
 * One `name = value` pill. The pill itself inspects; a scalar ([ForkableType] not None) adds a dashed underline under
 * its value and a separate `✎` button that starts the What-If fork.
 */
@Composable
private fun VariablePill(lane: WatchLaneUi, v: WatchVarUi, hovered: Boolean, onAction: (TraceAction) -> Unit, onFork: (WatchVarUi) -> Unit) {
    val forkable = v.type != ForkableType.None
    val forkLabel = stringResource(Res.string.watch_fork_cd, v.name)
    val flags = listOfNotNull(
        if (v.written) stringResource(Res.string.watch_cd_written) else null,
        if (v.differs) stringResource(Res.string.watch_cd_differs) else null,
    )
    val description = (listOf(stringResource(Res.string.watch_var_cd, watchLaneLabel(lane.label), v.name, v.value)) + flags).joinToString(", ")
    Row(
        Modifier
            .height(CounterproofTokens.PillHeightCompact)
            .clip(RoundedCornerShape(10.dp))
            .background(if (hovered) CounterproofColors.bgHover else CounterproofColors.bgSurface)
            .semantics(mergeDescendants = true) {
                contentDescription = description
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .hoverInspect(v.name, hovered) { onAction(TraceAction.HoverVar(it)) }
                .padding(start = 10.dp, end = if (forkable) 4.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (v.written) Text("• ", style = CounterproofTypography.codeInline, color = CounterproofColors.buggyAccent)
            Text("${v.name} = ", style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary, maxLines = 1)
            Text(
                v.value,
                style = CounterproofTypography.codeInline.copy(fontWeight = if (v.written) FontWeight.Bold else FontWeight.Medium),
                color = if (forkable) CounterproofColors.syntaxNumber else CounterproofColors.syntaxType,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .widthIn(max = 220.dp)
                    .then(if (forkable) Modifier.dashedUnderline() else Modifier),
            )
            if (v.differs) Text(" ≠", style = CounterproofTypography.codeInline, color = CounterproofColors.closenessHot)
        }
        if (forkable) {
            Text(
                "✎",
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = forkLabel) {
                        if (v.type == ForkableType.Boolean) {
                            onAction(TraceAction.Fork(lane.lane, v.slot, v.name, if (v.raw != 0L) 0L else 1L))
                        } else {
                            onFork(v)
                        }
                    }
                    .semantics { contentDescription = forkLabel }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/** A subtle 1 dp dashed underline: the affordance that a scalar value can be forked. */
private fun Modifier.dashedUnderline(): Modifier = drawWithCache {
    val y = size.height - 1.dp.toPx()
    val stroke = 1.dp.toPx()
    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
    onDrawBehind { drawLine(CounterproofColors.textSecondary, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke, pathEffect = dash) }
}

@Preview
@Composable
private fun WatchPanePreview() {
    val trace = ReplayPreviewData.trace
    CounterproofPreviewTheme {
        WatchPane(trace.watch, trace.hover, trace.fork, null, onAction = {}, modifier = Modifier.background(CounterproofColors.bgRail).padding(12.dp))
    }
}

/**
 * The plain display name of a trace label, mapped only at render time (as `ExecutionLanes` does): the engine's
 * `Suspect` reads `Buggy Code` and `Reference` reads `Expected`; the trace models keep their raw labels.
 */
@Composable
internal fun watchLaneLabel(label: String): String = when (label) {
    "Suspect" -> stringResource(Res.string.solve_buggy_code)
    "Reference" -> stringResource(Res.string.solve_expected)
    else -> label
}
