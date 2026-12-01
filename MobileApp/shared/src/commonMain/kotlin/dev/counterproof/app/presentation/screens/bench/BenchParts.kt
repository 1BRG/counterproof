package dev.counterproof.app.presentation.screens.bench

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bench_arbitrate_hint
import dev.counterproof.app.generated.resources.bench_debrief_summary
import dev.counterproof.app.generated.resources.bench_inspector_capsule_pending
import dev.counterproof.app.generated.resources.bench_lineage_pair
import dev.counterproof.app.generated.resources.bench_open_replay
import dev.counterproof.app.generated.resources.bench_open_rulings
import dev.counterproof.app.generated.resources.bench_open_tunnel
import dev.counterproof.app.generated.resources.bench_stage_code
import dev.counterproof.app.generated.resources.bench_stage_input
import dev.counterproof.app.generated.resources.bench_stage_switcher
import dev.counterproof.app.generated.resources.bench_stress_hint
import dev.counterproof.app.generated.resources.bench_trace_pending
import dev.counterproof.app.generated.resources.capsule_import_title
import dev.counterproof.app.generated.resources.closeness_label
import dev.counterproof.app.generated.resources.drawer_collapse
import dev.counterproof.app.generated.resources.drawer_collapse_keyed
import dev.counterproof.app.generated.resources.drawer_expand
import dev.counterproof.app.generated.resources.drawer_expand_keyed
import dev.counterproof.app.generated.resources.drawer_proof
import dev.counterproof.app.generated.resources.drawer_resize
import dev.counterproof.app.generated.resources.drawer_toggle
import dev.counterproof.app.generated.resources.hint_locked
import dev.counterproof.app.generated.resources.history_chip
import dev.counterproof.app.generated.resources.history_empty
import dev.counterproof.app.generated.resources.lane_sealed
import dev.counterproof.app.generated.resources.lane_sealed_note
import dev.counterproof.app.generated.resources.lane_trap
import dev.counterproof.app.generated.resources.mode_versions
import dev.counterproof.app.generated.resources.output_buggy
import dev.counterproof.app.generated.resources.output_expected
import dev.counterproof.app.generated.resources.proof_pending_cd
import dev.counterproof.app.generated.resources.results_summary_cd
import dev.counterproof.app.generated.resources.root_cause
import dev.counterproof.app.generated.resources.run_bar_redo
import dev.counterproof.app.generated.resources.run_bar_reducing
import dev.counterproof.app.generated.resources.run_bar_run
import dev.counterproof.app.generated.resources.run_bar_undo
import dev.counterproof.app.generated.resources.side_panel_benchmark
import dev.counterproof.app.generated.resources.side_panel_votes
import dev.counterproof.app.generated.resources.solve_code_footer
import dev.counterproof.app.generated.resources.solve_code_window
import dev.counterproof.app.generated.resources.solve_expand
import dev.counterproof.app.generated.resources.solve_open_benchmark
import dev.counterproof.app.generated.resources.solve_open_votes
import dev.counterproof.app.generated.resources.solve_percent
import dev.counterproof.app.generated.resources.solve_redo_glyph
import dev.counterproof.app.generated.resources.solve_resize_columns
import dev.counterproof.app.generated.resources.solve_results
import dev.counterproof.app.generated.resources.solve_save_proof
import dev.counterproof.app.generated.resources.solve_shrink
import dev.counterproof.app.generated.resources.solve_status_edited
import dev.counterproof.app.generated.resources.solve_trace
import dev.counterproof.app.generated.resources.solve_tries
import dev.counterproof.app.generated.resources.solve_tries_label
import dev.counterproof.app.generated.resources.solve_undo_glyph
import dev.counterproof.app.generated.resources.solve_versions_hint
import dev.counterproof.app.generated.resources.trace_caption_returns
import dev.counterproof.app.generated.resources.trace_caption_step
import dev.counterproof.app.generated.resources.trace_cd_slice
import dev.counterproof.app.presentation.components.bench.ExecutionLanes
import dev.counterproof.app.presentation.components.bench.SourcePane
import dev.counterproof.app.presentation.components.bench.gradeLabel
import dev.counterproof.app.presentation.components.builder.ARRAY_BARS_CONTROLS
import dev.counterproof.app.presentation.components.builder.BrushStrip
import dev.counterproof.app.presentation.components.builder.StructureBuilder
import dev.counterproof.app.presentation.components.common.DesktopShortcut
import dev.counterproof.app.presentation.components.common.DesktopShortcuts
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.PageGuideButton
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.replay.TraceAction
import dev.counterproof.app.presentation.components.replay.TraceInspector
import dev.counterproof.app.presentation.components.replay.TraceTimelineFor
import dev.counterproof.app.presentation.components.replay.TraceUi
import dev.counterproof.app.presentation.components.replay.WatchPane
import dev.counterproof.app.presentation.components.replay.rememberPlayhead
import dev.counterproof.app.presentation.components.studio.ClosenessBar
import dev.counterproof.app.presentation.components.studio.LineagePairStrip
import dev.counterproof.app.presentation.components.studio.LineagePairUi
import dev.counterproof.app.presentation.components.studio.OutputPill
import dev.counterproof.app.presentation.components.studio.OutputSide
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.SyntaxCodeCard
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.components.studio.closenessColor
import dev.counterproof.app.presentation.components.studio.horizontalScrollFade
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

// ── Implementations: Buggy Code / Expected, options, versions ─────────────────────────────────────────────────────

/** The borderless implementation switcher: `• Buggy Code`, `Expected 🔒` (or each option / version by its label). */
@Composable
internal fun ImplementationPills(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, modifier: Modifier = Modifier) {
    val shown = state.lanes.filter { it.visible }
    val scroll = rememberScrollState()
    // Long option names (`Prefix sum speedup structure`) scroll sideways instead of clipping at the column edge; the
    // edge fade says there is more.
    Row(
        modifier.horizontalScrollFade(scroll).horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        shown.forEach { lane ->
            ImplementationPill(
                text = laneDisplayName(lane),
                selected = lane.index == state.selectedLane,
                hidden = lane.isHidden,
                struck = lane.struck,
                onClick = { onUiEvent(BenchUiEvent.LaneSelected(lane.index)) },
            )
        }
    }
}

/** One tonal implementation pill: `bgHover` with a blue dot when selected, `bgElevated` otherwise (Solve, Replay). */
@Composable
internal fun ImplementationPill(text: String, selected: Boolean, hidden: Boolean, struck: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(if (selected) CounterproofColors.bgHover else CounterproofColors.bgElevated)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(CounterproofColors.buggyAccent))
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text,
            style = (if (selected) CounterproofTypography.uiLabel else CounterproofTypography.uiBody).copy(
                textDecoration = if (struck) TextDecoration.LineThrough else null,
            ),
            color = if (selected) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
            maxLines = 1,
        )
        if (hidden) {
            Spacer(Modifier.width(6.dp))
            Text(stringResource(Res.string.hint_locked), style = CounterproofTypography.uiCaption)
        }
    }
}

/**
 * Version History's pair strip, `v1→v2 ✓ · v2→v3 ●`: the pair being solved is active (told apart once its bug is
 * found here); tapping any pair opens the version ladder. Semantics "Version History" with the focused pair as state.
 */
@Composable
internal fun VersionStrip(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, modifier: Modifier = Modifier) {
    val count = state.lanes.size
    if (count < 2) return
    val pairs = (0 until count - 1).map { i ->
        LineagePairUi(versionLabel(i), versionLabel(i + 1), separated = state.lineagePair == i && state.bugFound, active = state.lineagePair == i)
    }
    val description = stringResource(Res.string.mode_versions)
    val pairText = state.lineagePairText?.let { stringResource(Res.string.bench_lineage_pair, it) } ?: stringResource(Res.string.solve_versions_hint)
    Box(
        modifier.semantics {
            contentDescription = description
            stateDescription = pairText
        },
    ) {
        LineagePairStrip(pairs, onSelect = { onUiEvent(BenchUiEvent.OpenLineage) })
    }
}

// ── Code ──────────────────────────────────────────────────────────────────────────────────────────────────────────

/**
 * Phone: a fixed-height code window ([windowHeight], [CODE_WINDOW_HEIGHT] by default) holding every line of the
 * selected implementation. It scrolls vertically and, whenever the playhead / checkpoint / mismatch line changes,
 * auto-scrolls so that line sits with [CODE_CONTEXT_LINES] whole lines of context above it (never a half-cut top line).
 * The sideways-scrolling implementation pills and a pinned `Expand ⤢` sit in its header. A hidden Expected shows only
 * that it is hidden.
 */
@Composable
internal fun CompactCodeCard(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    windowHeight: Dp = CODE_WINDOW_HEIGHT,
) {
    val focus = state.codeFocusLine()
    val lines = state.codeLines()
    val description = stringResource(Res.string.solve_code_window, focus ?: 1)
    val expand = stringResource(Res.string.solve_expand)
    val header: @Composable ColumnScope.() -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ImplementationPills(state, onUiEvent, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(
                "$expand ⤢",
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onExpand)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(CounterproofTokens.CardRadius)).background(CounterproofColors.bgSurface).padding(top = 10.dp),
    ) {
        Column(Modifier.padding(horizontal = 10.dp).padding(bottom = 6.dp), content = header)
        if (lines.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(windowHeight).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(Res.string.hint_locked) + "  " + stringResource(Res.string.lane_sealed),
                        style = CounterproofTypography.uiBody,
                        color = CounterproofColors.textMuted,
                    )
                    Text(stringResource(Res.string.lane_sealed_note), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, textAlign = TextAlign.Center)
                }
            }
        } else {
            val scroll = rememberScrollState()
            val density = LocalDensity.current
            val lineHeight = CounterproofTypography.codeBodyPhone.lineHeight
            // Snap to a whole line: the first shown line is [CODE_CONTEXT_LINES] above the focus line, its top a hair below
            // the window's top edge. Inside the card's own 10 dp top padding, line n starts at 10 dp + (n - 1) rows; an
            // early focus line keeps the top (and that padding) in view, and the scroll state clamps the far end.
            LaunchedEffect(focus, state.selectedLane) {
                val line = focus ?: return@LaunchedEffect
                val first = line - CODE_CONTEXT_LINES
                val target = if (first <= 1) {
                    0
                } else {
                    with(density) { (CODE_CARD_INSET.toPx() + (first - 1) * lineHeight.toPx() - CODE_TOP_GAP.toPx()).roundToInt() }
                }
                if (state.reduceMotion) scroll.scrollTo(target) else scroll.animateScrollTo(target)
            }
            Box(Modifier.fillMaxWidth().height(windowHeight).verticalScroll(scroll)) {
                SyntaxCodeCard(lines = lines, contentDescription = description, compact = true)
            }
        }
    }
}

/** The phone code window's height where the column has room; short viewports shrink it toward [CODE_WINDOW_MIN]. */
internal val CODE_WINDOW_HEIGHT = 144.dp

/** The shortest phone code window (four lines), for short viewports such as the 698 dp store-screenshot phone. */
internal val CODE_WINDOW_MIN = 76.dp
private val CODE_CARD_INSET = 10.dp // SyntaxCodeCard's own vertical padding above the first line
private val CODE_TOP_GAP = 4.dp
private const val CODE_CONTEXT_LINES = 2

/**
 * The full code surface (Desktop column, phone Expand sheet): the scrolling [SourcePane] in the syntax colours with
 * tap-to-inspect, heat and run counts, on `bgSurface`, with a quiet `Kotlin · N lines · read-only while solving` footer.
 */
@Composable
internal fun CodePanel(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, modifier: Modifier = Modifier) {
    val lane = state.lanes.getOrNull(state.selectedLane)
    val trace = state.trace
    val slice = trace?.slice
    Column(modifier.clip(RoundedCornerShape(CounterproofTokens.CardRadius)).background(CounterproofColors.bgSurface)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            SourcePane(
                lane,
                highlightLine = state.gauge.gateLine.takeIf { state.gauge.gateLane == state.selectedLane },
                playheadLine = trace?.playheadLine(state.selectedLane),
                lineCounts = trace?.lane(state.selectedLane)?.lineCounts.orEmpty(),
                sliceLines = if (slice != null && slice.enabled && slice.lane == state.selectedLane) slice.lines else null,
                hoveredVar = trace?.hover?.name,
                onHoverVar = if (trace != null) ({ onUiEvent(BenchUiEvent.TraceHoverVar(it)) }) else null,
            )
        }
        if (lane != null && lane.lines.isNotEmpty()) {
            Text(
                stringResource(Res.string.solve_code_footer, lane.lines.size),
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textMuted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

// ── Closeness and outputs ────────────────────────────────────────────────────────────────────────────────────────

/**
 * The closeness strip: the status (`Close! · line 12`, `Bug found!`, the invalid-input rule) and the percent, the
 * [ClosenessBar] (draw-phase lambda, spring-animated), and on phone the output pills 8 dp below. An input that breaks
 * the contract wraps its whole reason (up to three lines) across the full row and hides the now-stale percent.
 */
@Composable
internal fun ClosenessStrip(state: BenchUiState, detailed: Boolean, showOutputs: Boolean, modifier: Modifier = Modifier) {
    val edited = stringResource(Res.string.solve_status_edited)
    // In a match the gauge holds the last Run: once the input moves on, say so instead of the stale detail.
    val status = state.ghost?.let { ClosenessStatus(it.text, null) }
        ?: closenessWithResults(state, detailed).let { if (state.gaugeStale) it.copy(detail = edited) else it }
    val percent = state.closenessPercent
    val target = percent / 100f
    val animated = animateFloatAsState(
        targetValue = target,
        animationSpec = if (state.reduceMotion) snap() else spring(dampingRatio = 1f, stiffness = CLOSENESS_STIFFNESS),
        label = "closeness",
    )
    // An input that breaks the contract shows the muted warning fill and its full reason, never closeness progress.
    val invalid = state.ghost == null && (state.contractMessage != null || state.gauge.targetKind == TargetKind.Contract)
    val headColor = when {
        status.hit -> CounterproofColors.solved
        status.close -> CounterproofColors.closenessWarm
        else -> CounterproofColors.textPrimary
    }
    Column(modifier.fillMaxWidth().tourAnchor(TourAnchorId.ClosenessAndRun), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = headColor)) { append(status.head) }
                    status.detail?.let { withStyle(SpanStyle(color = CounterproofColors.textMuted)) { append(" · $it") } }
                },
                style = CounterproofTypography.uiBody,
                maxLines = if (invalid) INVALID_MAX_LINES else 1,
                softWrap = invalid,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!invalid) {
                Text(stringResource(Res.string.solve_percent, percent), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
            }
        }
        ClosenessBar(
            fraction = { animated.value },
            contentDescription = stringResource(Res.string.closeness_label),
            semanticsFraction = target,
            stateDescription = status.text,
            valid = !invalid,
        )
        if (showOutputs && state.outputs.isNotEmpty()) OutputsRow(state, Modifier.padding(top = 2.dp))
    }
}

/** [closenessStatus], with a concluded session's headline numbers as the detail once the bug is found. */
@Composable
private fun closenessWithResults(state: BenchUiState, detailed: Boolean): ClosenessStatus {
    val base = closenessStatus(state, detailed)
    val debrief = state.debrief ?: return base
    if (!state.bugFound) return base
    val text = stringResource(Res.string.bench_debrief_summary, debrief.efficiency?.toString() ?: "–", debrief.rigorText ?: "–") + (debrief.band?.let { " · $it" } ?: "")
    return base.copy(detail = text)
}

private const val CLOSENESS_STIFFNESS = 380f
private const val INVALID_MAX_LINES = 3

/** `Buggy: false` / `Expected: false` (or each option by label), left-aligned, scrolling sideways when wide. */
@Composable
internal fun OutputsRow(state: BenchUiState, modifier: Modifier = Modifier) {
    val buggy = stringResource(Res.string.output_buggy)
    val expected = stringResource(Res.string.output_expected)
    val crash = stringResource(Res.string.lane_trap)
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        state.outputs.forEach { o ->
            val lane = state.lanes.getOrNull(o.lane)
            if (lane != null && !lane.visible) return@forEach
            val side = when (lane?.role) {
                LaneRole.SUSPECT -> OutputSide.Buggy
                LaneRole.REFERENCE -> OutputSide.Expected
                else -> if (o.block == 0) OutputSide.Buggy else OutputSide.Expected
            }
            val label = when (lane?.role) {
                LaneRole.SUSPECT -> buggy
                LaneRole.REFERENCE -> expected
                else -> "${lane?.label ?: o.lane}:"
            }
            val raw = (if (o.isTrap) "$crash " else "") + o.text
            OutputPill(side, label, if (raw.length > OUTPUT_CHARS) raw.take(OUTPUT_CHARS - 1) + "…" else raw)
        }
    }
}

private const val OUTPUT_CHARS = 28

// ── Input stage and presets ──────────────────────────────────────────────────────────────────────────────────────

/**
 * The matte `bgSurface` input stage (no border) hosting the [StructureBuilder], or the Auto-Shrink theatre while
 * shrinking. Canvas builders are sized to the stage, and anything taller scrolls inside it (never the screen).
 */
@Composable
internal fun InputStage(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, radius: Dp, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.testTag(INPUT_STAGE_TAG).clip(RoundedCornerShape(radius)).background(CounterproofColors.bgSurface)) {
        val pills = if (state.params.size > 1) 42.dp else 0.dp
        val reduction = state.reduction
        // The array faders need only their `×` strip and the cue under the canvas: reserving the tree / graph control
        // row for them left an empty band at the bottom of the card.
        val controls = when (state.params.getOrNull(state.selectedParam)?.type) {
            is ParamType.IntArrP, is ParamType.LongArrP -> ARRAY_BARS_CONTROLS
            else -> STAGE_CONTROLS
        }
        val chrome = STAGE_PADDING * 2 + pills + controls + CUE_BREATHING + when {
            reduction == null -> 0.dp
            reduction.done -> SUMMARY_HEADER
            else -> THEATRE_HEADER
        }
        // The running theatre may go shorter than an editor: its bars must fit under its header on a phone stage.
        val floor = if (reduction != null && !reduction.done) MIN_THEATRE_CANVAS else MIN_CANVAS
        val canvas = if (maxHeight == Dp.Infinity) null else (maxHeight - chrome).coerceIn(floor, MAX_CANVAS)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(STAGE_PADDING)) {
            StructureBuilder(
                params = state.params,
                selected = state.selectedParam,
                onSelect = { onUiEvent(BenchUiEvent.ParamSelected(it)) },
                onChange = { p, v -> onUiEvent(BenchUiEvent.ProbeChanged(p, v)) },
                onCommit = { onUiEvent(BenchUiEvent.ProbeCommitted) },
                onBrush = { p, id -> onUiEvent(BenchUiEvent.BrushApplied(p, id)) },
                highlight = state.builderHighlight,
                reduction = state.reduction,
                reduceMotion = state.reduceMotion,
                enabled = state.busy != BenchBusy.Reducing,
                showBrushes = false,
                canvasHeight = canvas,
            )
            // Breathing room under the builder's micro-cue (`Drag bars to resize · Tap value to type`).
            Spacer(Modifier.height(CUE_BREATHING))
        }
    }
}

/** Tags the input stage for the phone layout UI tests. */
const val INPUT_STAGE_TAG = "input_stage"

private val STAGE_PADDING = 16.dp
private val STAGE_CONTROLS = 76.dp // the canvas editors' control row and the micro-cue
private val CUE_BREATHING = 8.dp
private val THEATRE_HEADER = 116.dp // the theatre's padding, header row and counter row above its bars
private val SUMMARY_HEADER = 54.dp
private val MIN_CANVAS = 140.dp
private val MIN_THEATRE_CANVAS = 72.dp
private val MAX_CANVAS = 420.dp

/**
 * The input stage with its presets row below, [spacing] apart, as one guided-tour anchor ([TourAnchorId.InputStage]) so
 * the spotlight frames both. [stageModifier] sizes the stage inside the column (by default it takes the room left over
 * by the presets); [showPresets] false leaves the stage alone (the Benchmark owns the patterns); [compactPresets] draws
 * the phone's 32 dp preset pills.
 */
@Composable
internal fun InputStageWithPresets(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    radius: Dp,
    spacing: Dp,
    modifier: Modifier = Modifier,
    stageModifier: Modifier? = null,
    showPresets: Boolean = true,
    compactPresets: Boolean = false,
) {
    Column(modifier.tourAnchor(TourAnchorId.InputStage), verticalArrangement = Arrangement.spacedBy(spacing)) {
        InputStage(state, onUiEvent, radius = radius, modifier = stageModifier ?: Modifier.weight(1f).fillMaxWidth())
        if (showPresets) PresetsRow(state, onUiEvent, compact = compactPresets)
    }
}

/** The borderless preset row of the selected input (36 dp, or 32 dp [compact] on phone; scrolling, never squeezed). */
@Composable
internal fun PresetsRow(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val param = state.params.getOrNull(state.selectedParam) ?: return
    BrushStrip(
        param.brushes,
        onBrush = { onUiEvent(BenchUiEvent.BrushApplied(state.selectedParam, it)) },
        modifier = modifier,
        enabled = state.busy != BenchBusy.Reducing,
        pillHeight = if (compact) CounterproofTokens.PillHeightCompact else CounterproofTokens.PillHeight,
    )
}

// ── The dock: Undo, Tries, contextual tonal actions, the single warm-white CTA ───────────────────────────────────

/** Phone: the floating 64 dp thumb dock. */
@Composable
internal fun PhoneDock(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    onOpenTries: () -> Unit,
    modifier: Modifier = Modifier,
    demote: Boolean = false,
    inBout: Boolean = false,
) {
    val cta = state.solveCta(phone = true, inBout = inBout)
    val contextual = contextualActions(state, cta)
    Row(
        modifier.fillMaxWidth().height(64.dp).clip(CircleShape).background(CounterproofColors.bgSurface).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        RoundAction(stringResource(Res.string.solve_undo_glyph), stringResource(Res.string.run_bar_undo), enabled = state.canUndo) { onUiEvent(BenchUiEvent.Undo) }
        val tries = stringResource(Res.string.solve_tries, state.history.size)
        Box(Modifier.weight(1f)) {
            DockPill(if (contextual.isEmpty()) tries else "${state.history.size}", onClick = onOpenTries, description = tries)
        }
        contextual.forEach { action -> DockPill(stringResource(action.label), onClick = { action.run(onUiEvent, AppWindowClass.Compact) }) }
        PrimaryCta(state, cta, onUiEvent, AppWindowClass.Compact, shortcut = false, demote = demote)
    }
}

/**
 * Desktop and Medium: Undo, Redo and the numbered try dots on the left; the contextual tonal actions and the CTA
 * (`Run ⌘↵`) pinned to the right edge of the column. [demote] draws the CTA tonal (another surface owns the primary).
 */
@Composable
internal fun DesktopDock(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    windowClass: AppWindowClass,
    onShowTrace: () -> Unit,
    onShowResults: () -> Unit,
    modifier: Modifier = Modifier,
    demote: Boolean = false,
    inBout: Boolean = false,
) {
    val cta = state.solveCta(phone = windowClass != AppWindowClass.Expanded, inBout = inBout)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // The left group takes all the free width (the dots scroll inside it), so the actions always end flush right.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundAction(stringResource(Res.string.solve_undo_glyph), stringResource(Res.string.run_bar_undo), enabled = state.canUndo) { onUiEvent(BenchUiEvent.Undo) }
            RoundAction(stringResource(Res.string.solve_redo_glyph), stringResource(Res.string.run_bar_redo), enabled = state.canRedo) { onUiEvent(BenchUiEvent.Redo) }
            if (state.history.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.solve_tries_label), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1, softWrap = false)
                TryDots(state.history, onSelect = { onUiEvent(BenchUiEvent.HistorySelected(it)) }, modifier = Modifier.weight(1f, fill = false))
            }
        }
        contextualActions(state, cta).forEach { action ->
            TonalPillButton(stringResource(action.label), onClick = {
                when (action) {
                    ContextualAction.Trace -> onShowTrace()
                    ContextualAction.Results -> onShowResults()
                }
            })
        }
        PrimaryCta(state, cta, onUiEvent, windowClass, shortcut = windowClass == AppWindowClass.Expanded, demote = demote)
    }
}

/** The tonal actions a state has earned: `Trace` next to `Shrink`, `Results` next to `Save Proof` once concluded. */
internal enum class ContextualAction(val label: org.jetbrains.compose.resources.StringResource) {
    Trace(Res.string.solve_trace),
    Results(Res.string.solve_results),
    ;

    fun run(onUiEvent: (BenchUiEvent) -> Unit, windowClass: AppWindowClass) = when (this) {
        Trace -> onUiEvent(if (windowClass == AppWindowClass.Compact) BenchUiEvent.PanelSelected(BenchPanel.Trace) else BenchUiEvent.OpenReplay(windowClass))
        Results -> onUiEvent(BenchUiEvent.OpenDebrief(windowClass))
    }
}

internal fun contextualActions(state: BenchUiState, cta: SolveCta): List<ContextualAction> = when {
    cta == SolveCta.Shrink && state.trace != null -> listOf(ContextualAction.Trace)
    cta == SolveCta.SaveProof && state.hasResults -> listOf(ContextualAction.Results)
    else -> emptyList()
}

/**
 * The single warm-white action, morphing Run → Shrink → Save Proof (or Open Votes / Open Benchmark). [demote] draws it
 * as a [TonalPillButton] when another surface on screen owns the one primary action (a settled match's `Done`, the
 * drawer's `Next Puzzle` / `Save .cproof File`, Compare & Vote's `Export kotlin.test Suite`).
 */
@Composable
internal fun PrimaryCta(
    state: BenchUiState,
    cta: SolveCta,
    onUiEvent: (BenchUiEvent) -> Unit,
    windowClass: AppWindowClass,
    shortcut: Boolean,
    modifier: Modifier = Modifier,
    demote: Boolean = false,
) {
    val label = stringResource(
        when (cta) {
            SolveCta.Run -> Res.string.run_bar_run
            SolveCta.Shrinking -> Res.string.run_bar_reducing
            SolveCta.Shrink -> Res.string.solve_shrink
            SolveCta.SaveProof -> Res.string.solve_save_proof
            SolveCta.OpenVotes -> Res.string.solve_open_votes
            SolveCta.OpenBenchmark -> Res.string.solve_open_benchmark
        },
    )
    val enabled = when (cta) {
        SolveCta.Run -> state.canRun
        SolveCta.Shrinking -> false
        SolveCta.Shrink -> state.busy == BenchBusy.Idle
        SolveCta.SaveProof -> state.canSeal
        SolveCta.OpenVotes, SolveCta.OpenBenchmark -> true
    }
    val onClick = {
        onUiEvent(
            when (cta) {
                SolveCta.Run, SolveCta.Shrinking -> BenchUiEvent.RunPressed
                SolveCta.Shrink -> BenchUiEvent.ReducePressed
                SolveCta.SaveProof -> BenchUiEvent.SealPressed(windowClass)
                SolveCta.OpenVotes -> BenchUiEvent.OpenRulings(windowClass)
                SolveCta.OpenBenchmark -> BenchUiEvent.OpenTunnel(windowClass)
            },
        )
    }
    if (demote) {
        TonalPillButton(text = label, onClick = onClick, enabled = enabled, modifier = modifier.testTag(SOLVE_CTA_TAG))
    } else {
        PrimaryPillButton(
            text = label,
            enabled = enabled,
            shortcut = if (shortcut && cta == SolveCta.Run && isDesktop()) DesktopShortcuts.label(DesktopShortcut.Run) else null,
            modifier = modifier.testTag(SOLVE_CTA_TAG),
            onClick = onClick,
        )
    }
}

/** Tags the Solve dock's CTA (primary or demoted) for the single-primary UI tests. */
const val SOLVE_CTA_TAG = "solve_cta"

/** A 44 dp circular tonal control (`↺`, `↻`, `⋯`). */
@Composable
internal fun RoundAction(glyph: String, description: String, enabled: Boolean = true, size: Dp = 44.dp, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(CounterproofColors.bgElevated)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = CounterproofTypography.titleCard, color = if (enabled) CounterproofColors.textPrimary else CounterproofColors.textSecondary)
    }
}

/** The compact 40 dp tonal pill of the phone dock (tighter than [TonalPillButton] so a 360 dp dock fits). */
@Composable
private fun DockPill(text: String, onClick: () -> Unit, description: String? = null) {
    Box(
        Modifier
            .height(40.dp)
            .widthIn(min = 40.dp)
            .clip(CircleShape)
            .background(CounterproofColors.bgElevated)
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Desktop: one numbered dot per try, tinted along the closeness spectrum by how close it came (cold indigo → warm
 * amber → hot coral, mint for a try that found the bug), so every past try reads at a glance. The current one sits
 * on a stronger tint with a crisp 2 dp `textPrimary` ring.
 */
@Composable
private fun TryDots(history: List<AttemptChipUi>, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        history.forEach { a ->
            val label = stringResource(Res.string.history_chip, a.ordinal, gradeLabel(a.grade)) +
                " · " + stringResource(Res.string.solve_percent, (a.proximity * 100).roundToInt())
            val tint = tryTint(a)
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = if (a.isCurrent) TRY_TINT_CURRENT else TRY_TINT).compositeOver(CounterproofColors.bgElevated))
                    .then(if (a.isCurrent) Modifier.border(CounterproofTokens.SelectionRing, CounterproofColors.textPrimary, CircleShape) else Modifier)
                    .clickable(role = Role.Button) { onSelect(a.ordinal) }
                    .semantics {
                        contentDescription = label
                        selected = a.isCurrent
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("${a.ordinal}", style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary)
            }
        }
    }
}

/** A try's closeness colour: mint once it found the bug, else the ramp at its proximity. */
internal fun tryTint(a: AttemptChipUi): Color = closenessColor(a.proximity, hit = a.grade == AttemptGrade.Witness || a.grade == AttemptGrade.MinimalWitness)

private const val TRY_TINT = 0.22f
private const val TRY_TINT_CURRENT = 0.42f

/** The phone's attempt history (the Tries sheet): newest first, each row selects that try. */
@Composable
internal fun TriesList(history: List<AttemptChipUi>, onSelect: (Int) -> Unit) {
    if (history.isEmpty()) {
        Text(stringResource(Res.string.history_empty), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        history.asReversed().forEach { a ->
            val grade = gradeLabel(a.grade)
            val label = stringResource(Res.string.history_chip, a.ordinal, grade)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = CounterproofTokens.MinTouch)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (a.isCurrent) CounterproofColors.bgHover else CounterproofColors.bgSurface)
                    .clickable(role = Role.Button) { onSelect(a.ordinal) }
                    .semantics(mergeDescendants = true) { contentDescription = label }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("${a.ordinal}", style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary)
                Text(grade, style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary, modifier = Modifier.weight(1f))
                Text(stringResource(Res.string.solve_percent, (a.proximity * 100).roundToInt()), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
            }
        }
    }
}

// ── The Trace: the phone sheet body and the Desktop bottom drawer ────────────────────────────────────────────────

/** The phone Trace sheet: the full inspector (timeline included) and, once a counterexample is stored, `Open full trace`. */
@Composable
internal fun TraceSheetBody(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit) {
    val trace = state.trace
    if (trace == null) {
        Text(stringResource(Res.string.bench_trace_pending), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted)
    } else {
        TraceInspector(
            trace = trace,
            onAction = { onUiEvent(it.toBenchEvent()) },
            visibleLanes = state.lanes.filter { it.visible }.mapTo(HashSet()) { it.index },
        )
    }
    if (state.witness != null) {
        TonalPillButton(stringResource(Res.string.bench_open_replay), onClick = { onUiEvent(BenchUiEvent.OpenReplay(AppWindowClass.Compact)) }, modifier = Modifier.padding(top = 12.dp))
    }
}

/** Which drawer tab is showing: Trace, or Results / Proof when asked for. */
internal fun drawerTab(state: BenchUiState): InspectorTab = when (state.inspector) {
    InspectorTab.Debrief -> InspectorTab.Debrief
    InspectorTab.Capsule -> InspectorTab.Capsule
    else -> InspectorTab.Trace
}

/**
 * The collapsible Desktop Trace drawer (`bgRail`, top `borderDivider`, `⌘J`): contextual tabs only (`Trace`, then
 * `Results` once a session concluded and `Proof` once one is saved), the outputs inline, and the toggle. Open, the
 * Trace tab shows the waveforms over the Root Cause toggle, transport and scrubber beside the Variables panel.
 */
@Composable
internal fun TraceDrawer(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    open: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    slots: BenchInspectorSlots,
    modifier: Modifier = Modifier,
    bodyHeight: Dp = DRAWER_BODY,
    onResize: ((delta: Dp) -> Unit)? = null,
) {
    val tab = drawerTab(state)
    val toggleDescription = stringResource(Res.string.drawer_toggle)
    val showResults = state.hasResults || tab == InspectorTab.Debrief
    val showProof = state.lastCapsuleId != null || tab == InspectorTab.Capsule

    // A tab never switches silently behind a collapsed drawer: picking one always expands it on that tab.
    fun select(t: InspectorTab) {
        onUiEvent(BenchUiEvent.InspectorSelected(t))
        onOpen()
    }
    Column(modifier.fillMaxWidth().background(CounterproofColors.bgRail).topDivider()) {
        if (open && onResize != null) DrawerResizeHandle(onResize)
        Row(
            Modifier.fillMaxWidth().height(DRAWER_BAR).tourAnchor(TourAnchorId.TraceDrawer).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DrawerTab(stringResource(Res.string.solve_trace), selected = open && tab == InspectorTab.Trace) { select(InspectorTab.Trace) }
            if (showResults) DrawerTab(stringResource(Res.string.solve_results), selected = open && tab == InspectorTab.Debrief) { select(InspectorTab.Debrief) }
            if (showProof) DrawerTab(stringResource(Res.string.drawer_proof), selected = open && tab == InspectorTab.Capsule) { select(InspectorTab.Capsule) }
            Spacer(Modifier.width(4.dp))
            OutputsRow(state, Modifier.weight(1f))
            // Open, the drawer's `?` explains the tab it shows (Trace, Results or Proof Card) in one tap.
            if (open) PageGuideButton(drawerGuidePage(tab))
            // The `⌘J` / `Ctrl+J` key rides along on Desktop only; an Android tablet's drawer shows the plain label.
            val drawerKey = DesktopShortcuts.label(DesktopShortcut.ToggleTrace)
            TonalPillButton(
                when {
                    !isDesktop() -> stringResource(if (open) Res.string.drawer_collapse else Res.string.drawer_expand)
                    open -> stringResource(Res.string.drawer_collapse_keyed, drawerKey)
                    else -> stringResource(Res.string.drawer_expand_keyed, drawerKey)
                },
                onClick = onToggle,
                height = CounterproofTokens.PillHeightCompact,
                modifier = Modifier.semantics { contentDescription = toggleDescription },
            )
        }
        if (open) {
            Box(Modifier.fillMaxWidth().height(bodyHeight).padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                when (tab) {
                    InspectorTab.Debrief -> ResultsBody(state, slots)
                    InspectorTab.Capsule -> ProofBody(state, onUiEvent, slots)
                    else -> DrawerTraceBody(state, onUiEvent)
                }
            }
        }
    }
}

/** The guide page that explains the drawer's [tab]. */
internal fun drawerGuidePage(tab: InspectorTab): GuidePage = when (tab) {
    InspectorTab.Debrief -> GuidePage.Results
    InspectorTab.Capsule -> GuidePage.ProofCard
    else -> GuidePage.Trace
}

internal val DRAWER_BAR = 44.dp
internal val DRAWER_BODY = 236.dp

/** The open drawer's top edge: a slim grip that resizes the drawer body by dragging (up grows it). */
@Composable
private fun DrawerResizeHandle(onResize: (delta: Dp) -> Unit) {
    val density = LocalDensity.current
    val description = stringResource(Res.string.drawer_resize)
    val state = rememberDraggableState { px -> onResize(with(density) { px.toDp() }) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(10.dp)
            .draggable(state, Orientation.Vertical)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(CounterproofColors.bgHover))
    }
}

/**
 * Two Desktop columns split at [share] of the width, with an invisible 12 dp drag handle over the boundary that moves
 * it between 32% and 68%. The share lives in the caller's saveable state, so it survives recomposition.
 */
@Composable
internal fun ResizableColumns(
    share: MutableFloatState,
    modifier: Modifier = Modifier,
    left: @Composable () -> Unit,
    right: @Composable () -> Unit,
) {
    val description = stringResource(Res.string.solve_resize_columns)
    BoxWithConstraints(modifier) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val handlePx = with(LocalDensity.current) { COLUMN_HANDLE.toPx() }
        val drag = rememberDraggableState { px -> share.floatValue = (share.floatValue + px / widthPx).coerceIn(MIN_COLUMN_SHARE, MAX_COLUMN_SHARE) }
        val current = share.floatValue.coerceIn(MIN_COLUMN_SHARE, MAX_COLUMN_SHARE)
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(current).fillMaxHeight()) { left() }
            Box(Modifier.weight(1f - current).fillMaxHeight()) { right() }
        }
        Box(
            Modifier
                .offset { IntOffset((widthPx * current - handlePx / 2f).roundToInt(), 0) }
                .width(COLUMN_HANDLE)
                .fillMaxHeight()
                .draggable(drag, Orientation.Horizontal)
                .semantics {
                    contentDescription = description
                    progressBarRangeInfo = ProgressBarRangeInfo(current, MIN_COLUMN_SHARE..MAX_COLUMN_SHARE)
                },
        )
    }
}

private val COLUMN_HANDLE = 12.dp
private const val MIN_COLUMN_SHARE = 0.32f
private const val MAX_COLUMN_SHARE = 0.68f

@Composable
private fun DrawerTab(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(CounterproofTokens.PillHeightCompact)
            .clip(CircleShape)
            .background(if (selected) CounterproofColors.bgElevated else CounterproofColors.bgRail)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = CounterproofTypography.uiLabel, color = if (selected) CounterproofColors.textPrimary else CounterproofColors.textSecondary)
    }
}

@Composable
private fun DrawerTraceBody(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit) {
    val trace = state.trace
    if (trace == null) {
        Text(stringResource(Res.string.bench_trace_pending), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted)
        return
    }
    val onAction: (TraceAction) -> Unit = { onUiEvent(it.toBenchEvent()) }
    val visible = remember(state.lanes) { state.lanes.filter { it.visible }.mapTo(HashSet()) { it.index } }
    // Same list instance across playhead moves, so the waveforms keep their decimation cache.
    val tracks = remember(trace.lanes, trace.fork, visible) { trace.tracks.filter { it.isFork || it.index in visible } }
    val names = state.lanes.associate { it.index to laneDisplayName(it) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ExecutionLanes(
            lanes = tracks,
            playhead = rememberPlayhead(trace.playhead),
            maxSteps = trace.maxSteps,
            split = trace.split,
            slice = trace.slice,
            onSeek = { onAction(TraceAction.Seek(it)) },
            laneLabel = { names[it.index] ?: it.label },
            // The drawer carries the Trace page's anchors too, so its in-place tour runs over the open drawer.
            modifier = Modifier.tourAnchor(TourAnchorId.ReplayLanes),
        )
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(0.6f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.tourAnchor(TourAnchorId.ReplaySlice), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RootCausePill(trace, onToggle = { onAction(TraceAction.ToggleSlice) })
                    stepCaption(trace, state.selectedLane)?.let { Text(it, style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary, maxLines = 1) }
                }
                TraceTimelineFor(trace, onAction, Modifier.tourAnchor(TourAnchorId.ReplayTimeline), showSliceToggle = false)
            }
            WatchPane(
                trace.watch,
                trace.hover,
                trace.fork,
                trace.forkError,
                onAction,
                modifier = Modifier.weight(0.4f).fillMaxHeight().tourAnchor(TourAnchorId.ReplayWatch).verticalScroll(rememberScrollState()),
                lanes = visible,
                showInspectBar = false,
            )
        }
    }
}

/** `[● Root Cause]`: the tonal toggle of the Root Cause slice (violet dot, `bgHover` while on). */
@Composable
private fun RootCausePill(trace: TraceUi, onToggle: () -> Unit) {
    val on = trace.slice?.enabled == true
    val enabled = trace.slice != null
    val description = stringResource(Res.string.trace_cd_slice)
    Row(
        Modifier
            .height(CounterproofTokens.PillHeightCompact)
            .clip(CircleShape)
            .background(if (on) CounterproofColors.bgHover else CounterproofColors.bgElevated)
            .clickable(enabled = enabled, role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = description }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) CounterproofColors.rootCause else CounterproofColors.rootCauseTint))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(Res.string.root_cause), style = CounterproofTypography.uiLabel, color = if (enabled) CounterproofColors.textPrimary else CounterproofColors.textSecondary)
    }
}

/** `line 12 · returns false` (or `line 12 · step 4`) for the selected implementation at the playhead. */
@Composable
private fun stepCaption(trace: TraceUi, lane: Int): String? {
    val watch = trace.watch?.lane(lane) ?: trace.watch?.lanes?.firstOrNull() ?: return null
    if (watch.line <= 0) return null
    return watch.returnValue?.let { stringResource(Res.string.trace_caption_returns, watch.line, it) }
        ?: stringResource(Res.string.trace_caption_step, watch.line, watch.step)
}

@Composable
private fun ResultsBody(state: BenchUiState, slots: BenchInspectorSlots) {
    val sessionId = state.lastSessionId
    when {
        sessionId != null && slots.debrief != null -> key(sessionId) { slots.debrief.invoke(sessionId) }

        else -> state.debrief?.let { d ->
            val description = stringResource(Res.string.results_summary_cd)
            val text = stringResource(Res.string.bench_debrief_summary, d.efficiency?.toString() ?: "–", d.rigorText ?: "–") + (d.band?.let { " · $it" } ?: "")
            Text(
                text,
                style = CounterproofTypography.uiBody,
                color = CounterproofColors.textPrimary,
                modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
            )
        }
    }
}

@Composable
private fun ProofBody(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, slots: BenchInspectorSlots) {
    val capsuleId = state.lastCapsuleId
    if (capsuleId != null && slots.capsule != null) {
        key(capsuleId) { slots.capsule.invoke(capsuleId) }
        return
    }
    val pending = stringResource(Res.string.proof_pending_cd)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            capsuleId ?: stringResource(Res.string.bench_inspector_capsule_pending),
            style = CounterproofTypography.uiBody,
            color = CounterproofColors.textMuted,
            modifier = Modifier.semantics { contentDescription = pending },
        )
        TonalPillButton(stringResource(Res.string.capsule_import_title), onClick = { onUiEvent(BenchUiEvent.ImportCapsule) }, height = CounterproofTokens.PillHeightCompact)
    }
}

// ── Compare & Vote and Stress Test: the right-hand side panel ───────────────────────────────────────────────────

/** What the Desktop Compare & Vote left stage shows under the spec: the code (default) or the manual test input. */
internal enum class ArbitrateStage { Code, Input }

/**
 * Desktop Compare & Vote: the tier-2 segmented `Code | Test Input` switcher under the spec. The code gets the whole
 * column by default; manual input testing (input stage, presets and the `Run` dock) stays one tap away.
 */
@Composable
internal fun ArbitrateStageSwitcher(selected: ArbitrateStage, onSelect: (ArbitrateStage) -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(Res.string.bench_stage_switcher)
    Row(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CounterproofColors.bgElevated)
            .border(1.dp, CounterproofColors.borderSubtle, RoundedCornerShape(10.dp))
            .padding(3.dp)
            .semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArbitrateStage.entries.forEach { stage ->
            val on = stage == selected
            Box(
                Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) CounterproofColors.bgHover else CounterproofColors.bgElevated)
                    .selectable(selected = on, role = Role.Tab) { onSelect(stage) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(if (stage == ArbitrateStage.Code) Res.string.bench_stage_code else Res.string.bench_stage_input),
                    style = if (on) CounterproofTypography.uiLabel else CounterproofTypography.uiBody,
                    color = if (on) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Desktop Compare & Vote / Stress Test: the `bgRail` side panel that hosts the live Votes ([BenchInspectorSlots.rulings])
 * or Benchmark ([BenchInspectorSlots.tunnel]) directly, so Phase 3 drops its restyled panels in without moving geometry.
 * Without a slot (previews, headless tests) it explains the mode and offers to open it.
 */
@Composable
internal fun SidePanel(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, slots: BenchInspectorSlots, modifier: Modifier = Modifier) {
    val case = state.case ?: return
    Box(modifier.background(CounterproofColors.bgRail)) {
        when {
            state.isArbitrate && slots.rulings != null -> EmbeddedPanel(Res.string.side_panel_votes, GuidePage.CompareVote) {
                key(case.id) { slots.rulings.invoke(case.id) }
            }

            state.isStress && slots.tunnel != null -> EmbeddedPanel(Res.string.side_panel_benchmark, GuidePage.StressTest) {
                key("tunnel:${case.id}") { slots.tunnel.invoke(case.id) }
            }

            else -> Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(if (state.isArbitrate) Res.string.side_panel_votes else Res.string.side_panel_benchmark),
                    style = CounterproofTypography.titleCard,
                )
                Text(
                    stringResource(if (state.isArbitrate) Res.string.bench_arbitrate_hint else Res.string.bench_stress_hint),
                    style = CounterproofTypography.uiBody,
                    color = CounterproofColors.textMuted,
                )
                TonalPillButton(
                    stringResource(if (state.isArbitrate) Res.string.bench_open_rulings else Res.string.bench_open_tunnel),
                    onClick = {
                        onUiEvent(if (state.isArbitrate) BenchUiEvent.OpenRulings(AppWindowClass.Expanded) else BenchUiEvent.OpenTunnel(AppWindowClass.Expanded))
                    },
                )
            }
        }
    }
}

/**
 * A live panel embedded in the Solve side panel: a slim overline header naming it, with its own `?` that opens the
 * guide straight on [page] (the pushed screen carries its `?` in its own top bar instead), over the panel itself.
 */
@Composable
private fun EmbeddedPanel(title: StringResource, page: GuidePage, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Overline(stringResource(title), Modifier.weight(1f))
            PageGuideButton(page)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

// ── Structural splits ────────────────────────────────────────────────────────────────────────────────────────────

/** A 1 dp `borderDivider` along the top edge (drawer, column splits). */
internal fun Modifier.topDivider(): Modifier = drawBehind {
    drawLine(CounterproofColors.borderDivider, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
}

/** A 1 dp `borderDivider` along the bottom edge (the Desktop header). */
internal fun Modifier.bottomDivider(): Modifier = drawBehind {
    val y = size.height - 0.5.dp.toPx()
    drawLine(CounterproofColors.borderDivider, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
}

/** A 1 dp `borderDivider` along the end edge (the left column of the Desktop stage). */
internal fun Modifier.endDivider(): Modifier = drawBehind {
    val x = size.width - 0.5.dp.toPx()
    drawLine(CounterproofColors.borderDivider, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
}
