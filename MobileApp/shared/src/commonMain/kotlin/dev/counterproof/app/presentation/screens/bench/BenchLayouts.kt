package dev.counterproof.app.presentation.screens.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bench_arbitrate_hint
import dev.counterproof.app.generated.resources.bench_case_meta
import dev.counterproof.app.generated.resources.bench_debrief_summary
import dev.counterproof.app.generated.resources.bench_header_collapse
import dev.counterproof.app.generated.resources.bench_header_expand
import dev.counterproof.app.generated.resources.bench_inspector_capsule
import dev.counterproof.app.generated.resources.bench_inspector_capsule_pending
import dev.counterproof.app.generated.resources.bench_inspector_debrief
import dev.counterproof.app.generated.resources.bench_inspector_debrief_pending
import dev.counterproof.app.generated.resources.bench_inspector_rulings
import dev.counterproof.app.generated.resources.bench_inspector_rulings_refute
import dev.counterproof.app.generated.resources.bench_inspector_trace
import dev.counterproof.app.generated.resources.bench_inspector_tunnel
import dev.counterproof.app.generated.resources.bench_inspector_tunnel_non_stress
import dev.counterproof.app.generated.resources.bench_lineage_hint
import dev.counterproof.app.generated.resources.bench_lineage_pair
import dev.counterproof.app.generated.resources.bench_open_debrief
import dev.counterproof.app.generated.resources.bench_open_lineage
import dev.counterproof.app.generated.resources.bench_open_replay
import dev.counterproof.app.generated.resources.bench_open_rulings
import dev.counterproof.app.generated.resources.bench_open_tunnel
import dev.counterproof.app.generated.resources.bench_outputs
import dev.counterproof.app.generated.resources.bench_panel_probe
import dev.counterproof.app.generated.resources.bench_panel_source
import dev.counterproof.app.generated.resources.bench_panel_trace
import dev.counterproof.app.generated.resources.bench_stress_hint
import dev.counterproof.app.generated.resources.bench_trace_pending
import dev.counterproof.app.generated.resources.capsule_import_title
import dev.counterproof.app.presentation.components.bench.LaneOutputs
import dev.counterproof.app.presentation.components.bench.LaneTabs
import dev.counterproof.app.presentation.components.bench.ProbeHistoryStrip
import dev.counterproof.app.presentation.components.bench.ProximityGauge
import dev.counterproof.app.presentation.components.bench.RunBar
import dev.counterproof.app.presentation.components.bench.SourcePane
import dev.counterproof.app.presentation.components.bench.VerdictBanner
import dev.counterproof.app.presentation.components.builder.StructureBuilder
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.common.SplitPane
import dev.counterproof.app.presentation.components.replay.TraceInspector
import dev.counterproof.app.presentation.components.replay.TraceTimelineFor
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The three Bench layouts (blueprint Section 1.3):
 * - [BenchCompact]: one column; a segmented switch selects Source, Probe or Trace; Gauge and Run bar pinned below.
 *   The header is one line (tap for the case's details) and the gaps are halved, so the active pane gets the height.
 * - [BenchMedium]: Lanes over Trace on the left, Probe with the dock on the right.
 * - [BenchExpanded]: three panes with draggable splitters: Lanes 30%, Probe with Gauge and Run bar 36%, Inspector 34%.
 *
 * [DockHeader] content (the Bout's opponent strip) is drawn in the dock above the probe history; while it is set the
 * dock leaves out its case-type rows (Rulings, Wind Tunnel, Lineage), which would leave the screen mid-Bout.
 */
@Composable
internal fun BenchCompact(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, modifier: Modifier = Modifier, dockHeader: DockHeader? = null) {
    val windowClass = AppWindowClass.Compact
    Column(modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(CompactGap)) {
        CompactCaseHeader(state)
        PanelSwitch(state.panel, onSelect = { onUiEvent(BenchUiEvent.PanelSelected(it)) })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (state.panel) {
                BenchPanel.Source -> LanesPane(state, onUiEvent, gap = CompactGap)
                BenchPanel.Probe -> ProbePane(state, onUiEvent, gap = CompactGap)
                BenchPanel.Trace -> TracePanel(state, onUiEvent, AppWindowClass.Compact)
            }
        }
        ControlDock(state, onUiEvent, windowClass, gap = CompactGap, dockHeader = dockHeader)
    }
}

@Composable
internal fun BenchMedium(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, modifier: Modifier = Modifier, dockHeader: DockHeader? = null) {
    val windowClass = AppWindowClass.Medium
    Row(modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(0.45f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CaseHeader(state)
            Box(Modifier.weight(0.6f)) { LanesPane(state, onUiEvent) }
            HorizontalDivider(color = BenchTokens.Grid)
            Box(Modifier.weight(0.4f)) { TracePanel(state, onUiEvent, AppWindowClass.Medium) }
        }
        Column(Modifier.weight(0.55f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { ProbePane(state, onUiEvent) }
            ControlDock(state, onUiEvent, windowClass, dockHeader = dockHeader)
        }
    }
}

@Composable
internal fun BenchExpanded(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    modifier: Modifier = Modifier,
    slots: BenchInspectorSlots = BenchInspectorSlots(),
    dockHeader: DockHeader? = null,
) {
    val trace = state.trace
    Column(modifier.fillMaxSize()) {
        BenchExpandedPanes(state, onUiEvent, slots, dockHeader, Modifier.weight(1f))
        // Trace Replay's timeline docks across the bottom of all three panes (blueprint Section 1.3).
        if (trace != null) {
            HorizontalDivider(color = BenchTokens.Grid)
            TraceTimelineFor(trace, { onUiEvent(it.toBenchEvent()) }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun BenchExpandedPanes(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, slots: BenchInspectorSlots, dockHeader: DockHeader?, modifier: Modifier) {
    SplitPane(
        weights = listOf(0.30f, 0.36f, 0.34f),
        modifier = modifier.fillMaxSize(),
        panes = listOf(
            {
                Column(Modifier.fillMaxSize().padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CaseHeader(state)
                    LanesPane(state, onUiEvent)
                }
            },
            {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { ProbePane(state, onUiEvent) }
                    ControlDock(state, onUiEvent, AppWindowClass.Expanded, dockHeader = dockHeader)
                }
            },
            { InspectorPane(state, onUiEvent, slots, Modifier.padding(end = 12.dp)) },
        ),
    )
}

@Composable
private fun CaseHeader(state: BenchUiState) {
    val case = state.case ?: return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        MonoText(
            stringResource(Res.string.bench_case_meta, case.claim.name.lowercase().replaceFirstChar { it.uppercase() }, case.family, case.resilience),
            style = MonoType.caption,
            maxLines = 1,
        )
        Text(case.statement, style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 2)
    }
}

/**
 * Compact only: the statement on one line with a disclosure mark; a tap shows the claim, family and resilience and the
 * whole statement. Collapsed by default so the panes below get the height.
 */
@Composable
private fun CompactCaseHeader(state: BenchUiState) {
    val case = state.case ?: return
    var expanded by rememberSaveable(case.id) { mutableStateOf(false) }
    val toggleLabel = stringResource(if (expanded) Res.string.bench_header_collapse else Res.string.bench_header_expand)
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = toggleLabel) { expanded = !expanded }
            .semantics { stateDescription = if (expanded) "expanded" else "collapsed" },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                case.statement,
                modifier = Modifier.weight(1f),
                style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
                maxLines = if (expanded) 4 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            MonoText(if (expanded) "▴" else "▾", style = MonoType.caption)
        }
        if (expanded) {
            MonoText(
                stringResource(Res.string.bench_case_meta, case.claim.name.lowercase().replaceFirstChar { it.uppercase() }, case.family, case.resilience),
                style = MonoType.caption,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PanelSwitch(selected: BenchPanel, onSelect: (BenchPanel) -> Unit) {
    val labels = listOf(
        BenchPanel.Source to Res.string.bench_panel_source,
        BenchPanel.Probe to Res.string.bench_panel_probe,
        BenchPanel.Trace to Res.string.bench_panel_trace,
    )
    TabChips(labels, selected, onSelect)
}

@Composable
private fun <T> TabChips(items: List<Pair<T, StringResource>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (value, label) ->
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(stringResource(label), style = MonoType.caption, color = BenchTokens.TextPrimary) },
                colors = FilterChipDefaults.filterChipColors(containerColor = BenchTokens.Surface, selectedContainerColor = BenchTokens.SurfaceRaised),
            )
        }
    }
}

/** Lane tabs, the selected lane's source with the current gate's line highlighted, and the outputs. */
@Composable
private fun LanesPane(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, gap: Dp = 8.dp) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
        LaneTabs(
            lanes = state.lanes,
            selected = state.selectedLane,
            onSelect = { onUiEvent(BenchUiEvent.LaneSelected(it)) },
            onToggleVisibility = { onUiEvent(BenchUiEvent.LaneVisibilityToggled(it)) },
        )
        val lane = state.lanes.getOrNull(state.selectedLane)
        val trace = state.trace
        val slice = trace?.slice
        Box(Modifier.weight(1f).fillMaxWidth().background(BenchTokens.Surface)) {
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
        if (state.outputs.isNotEmpty()) LaneOutputs(state.outputs, state.lanes, split = state.gauge.split)
    }
}

/** The Structure Builder (or the Reduction theatre while reducing). */
@Composable
private fun ProbePane(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, gap: Dp = 8.dp) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(gap)) {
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
        )
    }
}

/**
 * Trace Replay of the committed probe: Execution lanes, the timeline (docked across the bottom instead on Expanded),
 * the Slice bar and the Watch; on Compact and Medium an "Open full replay" action once a witness is stored.
 */
@Composable
private fun TracePanel(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, windowClass: AppWindowClass) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val trace = state.trace
        if (trace == null) {
            if (state.outputs.isNotEmpty()) {
                MonoText(stringResource(Res.string.bench_outputs), style = MonoType.caption)
                LaneOutputs(state.outputs, state.lanes, split = state.gauge.split)
            }
            MonoText(stringResource(Res.string.bench_trace_pending), style = MonoType.caption, maxLines = 3)
        } else {
            TraceInspector(
                trace = trace,
                onAction = { onUiEvent(it.toBenchEvent()) },
                visibleLanes = state.lanes.filter { it.visible }.mapTo(HashSet()) { it.index },
                showTimeline = windowClass != AppWindowClass.Expanded,
            )
        }
        if (state.witness != null && windowClass != AppWindowClass.Expanded) {
            TextButton(onClick = { onUiEvent(BenchUiEvent.OpenReplay(windowClass)) }) {
                Text(stringResource(Res.string.bench_open_replay), style = MonoType.caption, color = BenchTokens.TextPrimary)
            }
        }
    }
}

/**
 * The thumb-zone dock: verdict, the concluded session's Debrief row, history, Gauge and Run bar. [gap] is halved on
 * Compact. Seal and the Debrief row pass [windowClass] so the ViewModel picks the Inspector tab or the sheet / route.
 */
@Composable
private fun ControlDock(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, windowClass: AppWindowClass, gap: Dp = 8.dp, dockHeader: DockHeader? = null) {
    val current = state.history.lastOrNull { it.isCurrent } ?: state.history.lastOrNull()
    Column(Modifier.fillMaxWidth().padding(bottom = gap / 2), verticalArrangement = Arrangement.spacedBy(gap)) {
        VerdictBanner(
            grade = current?.grade,
            split = state.split,
            reduction = state.reduction,
            witness = state.witness,
            contractMessage = state.contractMessage,
            ghost = state.ghost,
            reducing = state.busy == BenchBusy.Reducing,
        )
        state.debrief?.let { DebriefRow(it, onOpen = { onUiEvent(BenchUiEvent.OpenDebrief(windowClass)) }) }
        if (dockHeader == null) {
            if (state.isArbitrate) ArbitrateRow(onOpen = { onUiEvent(BenchUiEvent.OpenRulings(windowClass)) })
            if (state.isStress && windowClass != AppWindowClass.Expanded) StressRow(onOpen = { onUiEvent(BenchUiEvent.OpenTunnel(windowClass)) })
            if (state.isLineage) LineageRow(state.lineagePairText, onOpen = { onUiEvent(BenchUiEvent.OpenLineage) })
        } else {
            dockHeader()
        }
        ProbeHistoryStrip(state.history, onSelect = { onUiEvent(BenchUiEvent.HistorySelected(it)) })
        val gauge = state.gauge
        ProximityGauge(
            proximity = { gauge.proximity },
            gateIndex = gauge.gateIndex,
            gateCount = gauge.gateCount,
            gateText = gauge.gateText,
            targetKind = gauge.targetKind,
            split = gauge.split,
            coarse = gauge.coarse,
            onRevealGate = if (state.revealsLeft > 0 && gauge.gateLane != null) ({ onUiEvent(BenchUiEvent.RevealGate) }) else null,
            gateLine = gauge.gateLine,
            reduceMotion = state.reduceMotion,
        )
        RunBar(
            busy = state.busy,
            canRun = state.canRun,
            canReduce = state.canReduce,
            canUndo = state.canUndo,
            canRedo = state.canRedo,
            onRun = { onUiEvent(BenchUiEvent.RunPressed) },
            onReduce = { onUiEvent(BenchUiEvent.ReducePressed) },
            onSeal = { onUiEvent(BenchUiEvent.SealPressed(windowClass)) },
            onUndo = { onUiEvent(BenchUiEvent.Undo) },
            onRedo = { onUiEvent(BenchUiEvent.Redo) },
            canSeal = state.canSeal,
        )
    }
}

/** "Efficiency 83 · Rigor 1500 → 1562" with a Debrief action; tapping reopens the Debrief. */
@Composable
private fun DebriefRow(summary: DebriefSummaryUi, onOpen: () -> Unit) {
    val efficiency = summary.efficiency?.toString() ?: "–"
    val rigor = summary.rigorText ?: "–"
    val text = stringResource(Res.string.bench_debrief_summary, efficiency, rigor) + (summary.band?.let { " · $it" } ?: "")
    Row(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised)
            .clickable(onClickLabel = stringResource(Res.string.bench_open_debrief), onClick = onOpen)
            .padding(horizontal = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Debrief summary" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(text, modifier = Modifier.weight(1f), style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 1)
        TextButton(onClick = onOpen) {
            Text(stringResource(Res.string.bench_open_debrief), style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
        }
    }
}

/** Arbitrate cases are fuzzed and ruled: "Fuzz the variants and rule on where they part (F)" with Open Rulings. */
@Composable
private fun ArbitrateRow(onOpen: () -> Unit) {
    val label = stringResource(Res.string.bench_open_rulings)
    Row(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised)
            .padding(horizontal = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Arbitrate" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(stringResource(Res.string.bench_arbitrate_hint), modifier = Modifier.weight(1f), style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 2)
        TextButton(onClick = onOpen) {
            Text(label, style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
        }
    }
}

/** Stress cases are swept: "Sweep input sizes and find where the lane breaks its budget" with Open Wind Tunnel. */
@Composable
private fun StressRow(onOpen: () -> Unit) {
    val label = stringResource(Res.string.bench_open_tunnel)
    Row(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised)
            .padding(horizontal = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Stress" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(stringResource(Res.string.bench_stress_hint), modifier = Modifier.weight(1f), style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 2)
        TextButton(onClick = onOpen) {
            Text(label, style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
        }
    }
}

/** Lineage cases: the focused pair ("Pair S1 -> S2") or the hint, with Open Lineage (the revision ladder). */
@Composable
private fun LineageRow(pairText: String?, onOpen: () -> Unit) {
    val label = stringResource(Res.string.bench_open_lineage)
    val text = pairText?.let { stringResource(Res.string.bench_lineage_pair, it) } ?: stringResource(Res.string.bench_lineage_hint)
    Row(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised)
            .padding(horizontal = 8.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Lineage"
                stateDescription = text
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(text, modifier = Modifier.weight(1f), style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 2)
        TextButton(onClick = onOpen) {
            Text(label, style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1)
        }
    }
}

/** Content drawn in the Bench dock above the probe history (the Bout's opponent strip). */
typealias DockHeader = @Composable () -> Unit

/**
 * The live panels the ViewModel overload of `BenchScreen` plugs into the Expanded Inspector's Debrief and Capsule tabs
 * (each hosts its own ViewModel). Previews and headless tests leave them null and get a summary instead.
 */
class BenchInspectorSlots(
    val debrief: (@Composable (sessionId: String) -> Unit)? = null,
    val capsule: (@Composable (capsuleId: String) -> Unit)? = null,
    /** The live Rulings of an Arbitrate case (its ViewModel owns the fuzzer). */
    val rulings: (@Composable (caseId: String) -> Unit)? = null,
    /** The live Wind Tunnel of a Stress case (its ViewModel owns the sweeps). */
    val tunnel: (@Composable (caseId: String) -> Unit)? = null,
)

/** Vertical gap between the Compact column's blocks (8 dp elsewhere). */
private val CompactGap = 4.dp

/**
 * Expanded only: Trace, Debrief, Rulings, Tunnel and Capsule tabs. Debrief shows [BenchUiState.lastSessionId] and
 * Capsule [BenchUiState.lastCapsuleId] through [slots] (a summary without them); Rulings host the open Arbitrate case's
 * live Rulings (an Open Rulings row without the slot); Tunnel hosts the open Stress case's live Wind Tunnel (an Open
 * Wind Tunnel row without the slot).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InspectorPane(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, slots: BenchInspectorSlots, modifier: Modifier = Modifier) {
    val tabs = listOf(
        InspectorTab.Trace to Res.string.bench_inspector_trace,
        InspectorTab.Debrief to Res.string.bench_inspector_debrief,
        InspectorTab.Rulings to Res.string.bench_inspector_rulings,
        InspectorTab.Tunnel to Res.string.bench_inspector_tunnel,
        InspectorTab.Capsule to Res.string.bench_inspector_capsule,
    )
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEach { (tab, label) ->
                FilterChip(
                    selected = tab == state.inspector,
                    onClick = { onUiEvent(BenchUiEvent.InspectorSelected(tab)) },
                    label = { Text(stringResource(label), style = MonoType.caption, color = BenchTokens.TextPrimary) },
                    colors = FilterChipDefaults.filterChipColors(containerColor = BenchTokens.Surface, selectedContainerColor = BenchTokens.SurfaceRaised),
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val sessionId = state.lastSessionId
            val capsuleId = state.lastCapsuleId
            when (state.inspector) {
                InspectorTab.Trace -> TracePanel(state, onUiEvent, AppWindowClass.Expanded)

                InspectorTab.Debrief -> when {
                    sessionId == null -> MonoText(stringResource(Res.string.bench_inspector_debrief_pending), style = MonoType.caption)
                    slots.debrief != null -> key(sessionId) { slots.debrief.invoke(sessionId) }
                    else -> state.debrief?.let { DebriefRow(it, onOpen = {}) }
                }

                InspectorTab.Capsule -> when {
                    capsuleId != null && slots.capsule != null -> key(capsuleId) { slots.capsule.invoke(capsuleId) }

                    else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MonoText(
                            if (capsuleId != null) capsuleId else stringResource(Res.string.bench_inspector_capsule_pending),
                            style = MonoType.caption,
                            modifier = Modifier.semantics { contentDescription = "Capsule pending" },
                        )
                        TextButton(onClick = { onUiEvent(BenchUiEvent.ImportCapsule) }) {
                            Text(stringResource(Res.string.capsule_import_title), style = MonoType.caption, color = BenchTokens.TextPrimary)
                        }
                    }
                }

                InspectorTab.Rulings -> {
                    val case = state.case
                    when {
                        case == null || !state.isArbitrate -> MonoText(stringResource(Res.string.bench_inspector_rulings_refute), style = MonoType.caption)
                        slots.rulings != null -> key(case.id) { slots.rulings.invoke(case.id) }
                        else -> ArbitrateRow(onOpen = { onUiEvent(BenchUiEvent.OpenRulings(AppWindowClass.Expanded)) })
                    }
                }

                InspectorTab.Tunnel -> {
                    val case = state.case
                    when {
                        case == null || !state.isStress -> MonoText(
                            stringResource(Res.string.bench_inspector_tunnel_non_stress),
                            style = MonoType.caption,
                            modifier = Modifier.semantics { contentDescription = "Tunnel unavailable" },
                        )

                        slots.tunnel != null -> key("tunnel:${case.id}") { slots.tunnel.invoke(case.id) }

                        else -> StressRow(onOpen = { onUiEvent(BenchUiEvent.OpenTunnel(AppWindowClass.Expanded)) })
                    }
                }
            }
        }
    }
}
