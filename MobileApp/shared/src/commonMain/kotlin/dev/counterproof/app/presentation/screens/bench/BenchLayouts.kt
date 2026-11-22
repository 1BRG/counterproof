package dev.counterproof.app.presentation.screens.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.arena_back_puzzles
import dev.counterproof.app.generated.resources.arena_eval
import dev.counterproof.app.generated.resources.arena_hint
import dev.counterproof.app.generated.resources.arena_input_header
import dev.counterproof.app.generated.resources.arena_input_label
import dev.counterproof.app.generated.resources.arena_menu_abandon
import dev.counterproof.app.generated.resources.arena_menu_import
import dev.counterproof.app.generated.resources.arena_menu_replay
import dev.counterproof.app.generated.resources.arena_menu_share
import dev.counterproof.app.generated.resources.arena_menu_shrink
import dev.counterproof.app.generated.resources.arena_minimal_shrunk_from_value
import dev.counterproof.app.generated.resources.arena_mission_arbitrate
import dev.counterproof.app.generated.resources.arena_mission_lineage
import dev.counterproof.app.generated.resources.arena_mission_refute
import dev.counterproof.app.generated.resources.arena_mission_stress
import dev.counterproof.app.generated.resources.arena_more
import dev.counterproof.app.generated.resources.arena_presets
import dev.counterproof.app.generated.resources.arena_rating_description
import dev.counterproof.app.generated.resources.arena_redo
import dev.counterproof.app.generated.resources.arena_review
import dev.counterproof.app.generated.resources.arena_run_input
import dev.counterproof.app.generated.resources.arena_run_review
import dev.counterproof.app.generated.resources.arena_solved_strip
import dev.counterproof.app.generated.resources.arena_solved_strip_minimal
import dev.counterproof.app.generated.resources.arena_speed_title
import dev.counterproof.app.generated.resources.arena_tab_moves
import dev.counterproof.app.generated.resources.arena_undo
import dev.counterproof.app.generated.resources.arena_versions_active
import dev.counterproof.app.generated.resources.arena_vote_title
import dev.counterproof.app.generated.resources.bench_arbitrate_hint
import dev.counterproof.app.generated.resources.bench_case_meta
import dev.counterproof.app.generated.resources.bench_debrief_summary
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
import dev.counterproof.app.generated.resources.bench_stress_hint
import dev.counterproof.app.generated.resources.bench_trace_pending
import dev.counterproof.app.generated.resources.capsule_import_title
import dev.counterproof.app.generated.resources.ic_chevron_right
import dev.counterproof.app.generated.resources.ic_hint
import dev.counterproof.app.generated.resources.ic_more
import dev.counterproof.app.generated.resources.ic_presets
import dev.counterproof.app.generated.resources.ic_redo
import dev.counterproof.app.generated.resources.ic_share_proof
import dev.counterproof.app.generated.resources.ic_shrink
import dev.counterproof.app.generated.resources.ic_undo
import dev.counterproof.app.generated.resources.run_bar_reducing
import dev.counterproof.app.generated.resources.run_bar_running
import dev.counterproof.app.generated.resources.verdict_contract
import dev.counterproof.app.generated.resources.verdict_reducing
import dev.counterproof.app.generated.resources.verdict_split
import dev.counterproof.app.presentation.components.bench.CollapsibleCodePlate
import dev.counterproof.app.presentation.components.bench.CounterexampleSummaryUi
import dev.counterproof.app.presentation.components.bench.Eyebrow
import dev.counterproof.app.presentation.components.bench.GaugeOrientation
import dev.counterproof.app.presentation.components.bench.LaneOutputs
import dev.counterproof.app.presentation.components.bench.LaneTabs
import dev.counterproof.app.presentation.components.bench.MoveLogPanel
import dev.counterproof.app.presentation.components.bench.OutputComparePill
import dev.counterproof.app.presentation.components.bench.ProximityGauge
import dev.counterproof.app.presentation.components.bench.SourcePane
import dev.counterproof.app.presentation.components.bench.laneDisplayLabel
import dev.counterproof.app.presentation.components.builder.StructureBuilder
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.common.SplitPane
import dev.counterproof.app.presentation.components.replay.TraceInspector
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.state.RunController
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The Play arena's three layouts (`DESIGN.md`, Play arena geometry; `blueprint/UI_CODE_ARENA_PLAN.md` Section 3):
 * - [BenchCompact]: one screen, no tabs between code and input. Slim header, the collapsible code plate, the vertical
 *   Eval Bar beside the full-height input stage (~65–70% of the height), a one-line status strip when there is
 *   something to say, and a three-control dock (`Presets` · the one filled CTA · `Hint`).
 * - [BenchMedium]: the Compact column on the left (~60%) and a `Moves | Replay` panel on the right, split by a hairline.
 * - [BenchExpanded]: two columns split by a draggable hairline. Left (~62%): header, full code plate, the Eval Bar and
 *   input stage, and a footer with inline presets, undo/redo, Hint and the CTA. Right (~38%, min 340 dp): tabs
 *   `Moves | Review | Replay | Proof` (`Vote` or `Speed Test` take the first tab for those puzzle types).
 *
 * [DockHeader] content (the Bot Match opponent strip) is drawn under the header; while it is set the mode strips
 * (Version History pair, Vote, Speed Test), which would leave the screen mid-match, are left out.
 */
@Composable
internal fun BenchCompact(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    modifier: Modifier = Modifier,
    dockHeader: DockHeader? = null,
    chrome: ArenaChrome = ArenaChrome(),
) {
    ArenaColumn(state, onUiEvent, AppWindowClass.Compact, dockHeader, chrome, modifier.fillMaxSize())
}

@Composable
internal fun BenchMedium(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    modifier: Modifier = Modifier,
    dockHeader: DockHeader? = null,
    chrome: ArenaChrome = ArenaChrome(),
) {
    Row(modifier.fillMaxSize()) {
        ArenaColumn(state, onUiEvent, AppWindowClass.Medium, dockHeader, chrome, Modifier.weight(0.6f).fillMaxHeight())
        Hairline(vertical = true)
        var tab by rememberSaveable { mutableStateOf(InspectorTab.Moves) }
        val tabs = listOf(InspectorTab.Moves to Res.string.arena_tab_moves, InspectorTab.Trace to Res.string.bench_inspector_trace)
        Column(Modifier.weight(0.4f).fillMaxHeight().background(BenchTokens.SurfaceRaised)) {
            PanelTabs(tabs, tab, onSelect = { tab = it })
            Hairline()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    InspectorTab.Trace -> TracePanel(state, onUiEvent, AppWindowClass.Medium)
                    else -> MovesTab(state, onUiEvent, AppWindowClass.Medium)
                }
            }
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
    chrome: ArenaChrome = ArenaChrome(),
) {
    SplitPane(
        weights = listOf(0.62f, 0.38f),
        modifier = modifier.fillMaxSize(),
        minPaneWidth = 340.dp,
        panes = listOf(
            { ExpandedStage(state, onUiEvent, dockHeader, chrome) },
            { InspectorPane(state, onUiEvent, slots) },
        ),
    )
}

/** What the pure `BenchScreen` overload passes down for the header: a title override, a back action, or the Puzzles shortcut. */
class ArenaChrome(
    val title: String? = null,
    val onBack: (() -> Unit)? = null,
    val onOpenPuzzles: (() -> Unit)? = null,
)

// ─────────────────────────────────────────── Compact / Medium column ───────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArenaColumn(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    windowClass: AppWindowClass,
    dockHeader: DockHeader?,
    chrome: ArenaChrome,
    modifier: Modifier,
) {
    var codeExpanded by rememberSaveable(state.case?.id) { mutableStateOf(false) }
    var presetsOpen by remember { mutableStateOf(false) }
    Column(modifier.background(BenchTokens.Surface)) {
        CompactHeader(state, onUiEvent, windowClass, chrome)
        Hairline()
        ModeStrips(state, onUiEvent, dockHeader)
        CollapsibleCodePlate(
            lane = state.lanes.getOrNull(state.selectedLane),
            highlightLine = state.gauge.gateLine.takeIf { state.gauge.gateLane == state.selectedLane },
            fault = state.gauge.split,
            mission = missionText(state),
            expanded = codeExpanded,
            onToggle = { codeExpanded = !codeExpanded },
            badge = { PlateBadge(state) },
            expandedContent = { FullSource(state, onUiEvent) },
        )
        Hairline()
        if (dockHeader == null && (state.isArbitrate || state.isStress)) {
            ModeBanner(state)
            Hairline()
        }
        HeroStage(state, onUiEvent, showUndoRedo = true, modifier = Modifier.weight(1f))
        StatusStrip(state, onUiEvent, windowClass)
        Hairline()
        CompactDock(state, onUiEvent, windowClass, onPresets = { presetsOpen = true })
    }
    if (presetsOpen) {
        val param = state.params.getOrNull(state.selectedParam)
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { presetsOpen = false }, sheetState = sheet, containerColor = BenchTokens.SurfaceRaised) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Eyebrow(stringResource(Res.string.arena_presets), Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                param?.brushes.orEmpty().forEach { brush ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = BenchTokens.MinTouch)
                            .clickable(role = Role.Button) {
                                presetsOpen = false
                                onUiEvent(BenchUiEvent.BrushApplied(state.selectedParam, brush.id))
                            }
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(brush.label, fontSize = 15.sp, color = BenchTokens.TextPrimary)
                    }
                }
            }
        }
    }
}

/** 48 dp: `‹ Puzzles` (or a back arrow), the title, the rating pill and the `⋮` overflow menu. */
@Composable
private fun CompactHeader(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, windowClass: AppWindowClass, chrome: ArenaChrome) {
    val case = state.case ?: return
    Row(
        Modifier.fillMaxWidth().height(BenchTokens.HeaderHeight).padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when {
            chrome.onBack != null -> IconButton(onClick = chrome.onBack) {
                Icon(painterResource(UiRes.drawable.ic_back), contentDescription = null, tint = BenchTokens.TextPrimary, modifier = Modifier.size(20.dp))
            }

            chrome.onOpenPuzzles != null -> TextButton(onClick = chrome.onOpenPuzzles, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("‹ " + stringResource(Res.string.arena_back_puzzles), fontSize = 13.sp, color = BenchTokens.TextMuted, maxLines = 1)
            }

            else -> Spacer(Modifier.width(8.dp))
        }
        Text(
            chrome.title ?: case.title,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = BenchTokens.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        RatingPill(state.rigor)
        OverflowMenu(state, onUiEvent, windowClass)
    }
}

/** The `⋮` menu: Replay, Share Proof, Shrink, Import Proof Card and Give up. */
@Composable
private fun OverflowMenu(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, windowClass: AppWindowClass) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(Res.drawable.ic_more), contentDescription = stringResource(Res.string.arena_more), tint = BenchTokens.TextSecondary, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = BenchTokens.SurfaceElevated) {
            fun item(label: StringResource, enabled: Boolean, event: BenchUiEvent): @Composable () -> Unit = {
                DropdownMenuItem(
                    text = { Text(stringResource(label), color = if (enabled) BenchTokens.TextPrimary else BenchTokens.TextMuted) },
                    enabled = enabled,
                    onClick = {
                        open = false
                        onUiEvent(event)
                    },
                )
            }
            item(Res.string.arena_menu_replay, state.trace != null || state.witness != null, BenchUiEvent.OpenReplay(windowClass))()
            item(Res.string.arena_menu_share, state.canSeal, BenchUiEvent.SealPressed(windowClass))()
            item(Res.string.arena_menu_shrink, state.canReduce && state.busy == BenchBusy.Idle, BenchUiEvent.ReducePressed)()
            item(Res.string.arena_menu_import, true, BenchUiEvent.ImportCapsule)()
            item(Res.string.arena_menu_abandon, state.case?.closed == false, BenchUiEvent.AbandonCase)()
        }
    }
}

/** `1500 ?` while the rating is provisional (deviation above 110), `1562` once it settles. */
@Composable
private fun RatingPill(rating: RatingUi) {
    val description = stringResource(Res.string.arena_rating_description, rating.rating)
    val text = if (rating.deviation > PROVISIONAL_DEVIATION) "${rating.rating} ?" else "${rating.rating}"
    Box(
        Modifier
            .border(1.dp, BenchTokens.Grid, RoundedCornerShape(BenchTokens.RadiusTight))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        MonoText(text, style = MonoType.caption, color = BenchTokens.TextSecondary, maxLines = 1)
    }
}

private const val PROVISIONAL_DEVIATION = 110

/** The Bot Match strip, or a Version History pair strip on a version-history puzzle. */
@Composable
private fun ModeStrips(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, dockHeader: DockHeader?) {
    if (dockHeader != null) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) { dockHeader() }
        Hairline()
    } else if (state.isLineage) {
        LineageRow(state.lineagePairText, onOpen = { onUiEvent(BenchUiEvent.OpenLineage) })
        Hairline()
    }
}

/** Compare & Vote and Speed Test explain themselves in one quiet block above the input stage (the CTA is in the dock). */
@Composable
private fun ModeBanner(state: BenchUiState) {
    val (title, hint) = if (state.isArbitrate) {
        Res.string.arena_vote_title to Res.string.bench_arbitrate_hint
    } else {
        Res.string.arena_speed_title to Res.string.bench_stress_hint
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) { contentDescription = if (state.isArbitrate) "Compare and Vote" else "Speed Test" },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Eyebrow(stringResource(title))
        Text(stringResource(hint), fontSize = 13.sp, color = BenchTokens.TextSecondary, maxLines = 2)
    }
}

/** The plate's trailing badge: the output comparison, or how many versions are still in on Compare & Vote. */
@Composable
private fun PlateBadge(state: BenchUiState) {
    if (state.isArbitrate) {
        val active = state.lanes.count { !it.struck }
        Box(
            Modifier
                .background(BenchTokens.SurfaceElevated, RoundedCornerShape(BenchTokens.RadiusTight))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(stringResource(Res.string.arena_versions_active, active, state.lanes.size), fontSize = 12.sp, color = BenchTokens.TextSecondary, maxLines = 1)
        }
    } else {
        OutputComparePill(state.outputs, state.lanes, split = state.gauge.split)
    }
}

/** The full source with version tabs when there are more than two, hover inspection, line heat and the playhead. */
@Composable
private fun FullSource(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        if (state.lanes.size > 2) {
            LaneTabs(
                lanes = state.lanes,
                selected = state.selectedLane,
                onSelect = { onUiEvent(BenchUiEvent.LaneSelected(it)) },
                onToggleVisibility = { onUiEvent(BenchUiEvent.LaneVisibilityToggled(it)) },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        val lane = state.lanes.getOrNull(state.selectedLane)
        val trace = state.trace
        val slice = trace?.slice
        SourcePane(
            lane,
            highlightLine = state.gauge.gateLine.takeIf { state.gauge.gateLane == state.selectedLane },
            playheadLine = trace?.playheadLine(state.selectedLane),
            lineCounts = trace?.lane(state.selectedLane)?.lineCounts.orEmpty(),
            sliceLines = if (slice != null && slice.enabled && slice.lane == state.selectedLane) slice.lines else null,
            hoveredVar = trace?.hover?.name,
            onHoverVar = if (trace != null) ({ onUiEvent(BenchUiEvent.TraceHoverVar(it)) }) else null,
            fault = state.gauge.split,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

// ─────────────────────────────────────────── The hero stage ───────────────────────────────────────────

/**
 * The vertical Eval Bar pinned to the left edge beside the input workspace: a header row (`a: IntArray (5)`, the
 * parameter switch, undo/redo or the Eval readout) over the Structure Builder, or the shrinking input while shrinking.
 */
@Composable
private fun HeroStage(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, showUndoRedo: Boolean, modifier: Modifier = Modifier, showEvalReadout: Boolean = false) {
    Row(modifier.fillMaxWidth()) {
        val gauge = state.gauge
        ProximityGauge(
            proximity = { gauge.proximity },
            gateIndex = gauge.gateIndex,
            gateCount = gauge.gateCount,
            gateText = gauge.gateText,
            targetKind = gauge.targetKind,
            split = gauge.split,
            coarse = gauge.coarse,
            onRevealGate = null,
            gateLine = gauge.gateLine,
            reduceMotion = state.reduceMotion,
            orientation = GaugeOrientation.Vertical,
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
        )
        Column(Modifier.weight(1f).fillMaxHeight()) {
            InputHeader(state, onUiEvent, showUndoRedo, showEvalReadout)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
                val chips = if (state.params.size > 1) 48.dp else 0.dp
                val editorHeight = (maxHeight - chips - 8.dp).coerceAtLeast(MinEditorHeight)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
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
                        editorHeight = editorHeight,
                        showBrushes = false,
                    )
                }
            }
        }
    }
}

private val MinEditorHeight = 160.dp

/** `a: IntArray (5)` with undo/redo icons (Compact, Medium) or the `EVAL 88%` readout (Expanded). */
@Composable
private fun InputHeader(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, showUndoRedo: Boolean, showEvalReadout: Boolean) {
    val param = state.params.getOrNull(state.selectedParam)
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showEvalReadout) Eyebrow(stringResource(Res.string.arena_input_label))
        if (param != null) {
            MonoText(
                stringResource(Res.string.arena_input_header, param.name, typeName(param.type), RunController.elementsOf(param.value)),
                modifier = Modifier.weight(1f),
                style = MonoType.value,
                color = BenchTokens.TextSecondary,
                maxLines = 1,
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (showUndoRedo) {
            UndoRedo(state, onUiEvent)
        }
        if (showEvalReadout) {
            val percent = (state.gauge.proximity.coerceIn(0f, 1f) * 100).toInt()
            Eyebrow(stringResource(Res.string.arena_eval))
            MonoText(
                "$percent%",
                modifier = Modifier.padding(end = 12.dp),
                style = MonoType.value,
                color = if (state.gauge.split) BenchTokens.Signal else BenchTokens.TextPrimary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun UndoRedo(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit) {
    IconAction(Res.drawable.ic_undo, Res.string.arena_undo, enabled = state.canUndo) { onUiEvent(BenchUiEvent.Undo) }
    IconAction(Res.drawable.ic_redo, Res.string.arena_redo, enabled = state.canRedo) { onUiEvent(BenchUiEvent.Redo) }
}

@Composable
private fun IconAction(icon: DrawableResource, label: StringResource, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            painterResource(icon),
            contentDescription = stringResource(label),
            tint = if (enabled) BenchTokens.TextSecondary else BenchTokens.Grid,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** The Kotlin-ish name of a parameter type for the input header: `IntArray`, `Long`, `String`, `Tree`, … */
private fun typeName(type: ParamType): String = when (type) {
    is ParamType.IntArrP -> "IntArray"
    is ParamType.LongArrP -> "LongArray"
    is ParamType.IntP -> "Int"
    is ParamType.LongP -> "Long"
    ParamType.BoolP -> "Boolean"
    is ParamType.StrP -> "String"
    else -> type::class.simpleName.orEmpty().removeSuffix("P")
}

// ─────────────────────────────────────────── Status strip and dock ───────────────────────────────────────────

/**
 * One calm line, only when there is something to say, most important first: the ghost replay, a shrink in progress,
 * an invalid input, the stored counterexample (`Bug Found · Shrank 5 → 2 · Review ›`), or a fresh disagreement.
 */
@Composable
private fun StatusStrip(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, windowClass: AppWindowClass) {
    val ghost = state.ghost
    val reduction = state.reduction
    val witness = state.witness
    val split = state.split
    val content: Pair<String, Color> = when {
        ghost != null -> ghost.text to BenchTokens.TextPrimary

        state.busy == BenchBusy.Reducing && reduction != null ->
            stringResource(Res.string.verdict_reducing, reduction.pass.ifEmpty { "…" }, reduction.fromElements, reduction.toElements) to BenchTokens.Signal

        state.contractMessage != null -> stringResource(Res.string.verdict_contract, state.contractMessage) to BenchTokens.Contract

        witness != null && split != null -> stringResource(
            if (witness.minimal) Res.string.arena_solved_strip_minimal else Res.string.arena_solved_strip,
            witness.foundElements,
            witness.minimalElements,
        ) to BenchTokens.Signal

        split != null -> stringResource(Res.string.verdict_split, split.text) to BenchTokens.Signal

        else -> null
    } ?: return
    Hairline()
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(start = 16.dp, end = 4.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (content.second == BenchTokens.Signal) Box(Modifier.size(6.dp).background(BenchTokens.Signal, CircleShape))
        Text(content.first, modifier = Modifier.weight(1f), fontSize = 13.sp, color = content.second, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (state.debrief != null && ghost == null) {
            TextButton(onClick = { onUiEvent(BenchUiEvent.OpenDebrief(windowClass)) }) {
                Text(stringResource(Res.string.arena_review), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = BenchTokens.TextPrimary)
                Icon(painterResource(Res.drawable.ic_chevron_right), contentDescription = null, tint = BenchTokens.TextPrimary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** The CTA's label, whether it is enabled, and what it sends. */
private class PrimaryCta(val label: StringResource, val enabled: Boolean, val event: BenchUiEvent)

private fun primaryCta(state: BenchUiState, windowClass: AppWindowClass): PrimaryCta = when {
    state.busy == BenchBusy.Running || state.busy == BenchBusy.Sealing -> PrimaryCta(Res.string.run_bar_running, false, BenchUiEvent.RunPressed)
    state.busy == BenchBusy.Reducing -> PrimaryCta(Res.string.run_bar_reducing, false, BenchUiEvent.RunPressed)
    state.debrief != null -> PrimaryCta(Res.string.arena_run_review, true, BenchUiEvent.OpenDebrief(windowClass))
    state.isArbitrate && windowClass != AppWindowClass.Expanded -> PrimaryCta(Res.string.bench_open_rulings, true, BenchUiEvent.OpenRulings(windowClass))
    state.isStress && windowClass != AppWindowClass.Expanded -> PrimaryCta(Res.string.bench_open_tunnel, true, BenchUiEvent.OpenTunnel(windowClass))
    else -> PrimaryCta(Res.string.arena_run_input, state.canRun, BenchUiEvent.RunPressed)
}

/** The Hint button reveals the current hidden condition (the 2-step Coach Hint arrives in Phase 5). */
private fun canHint(state: BenchUiState): Boolean = state.revealsLeft > 0 && state.gauge.gateLane != null && state.gauge.gateText == null && !state.gauge.split

/** `[Presets]` · the one filled CTA · `[Hint]`, 64 dp, in the thumb zone. */
@Composable
private fun CompactDock(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, windowClass: AppWindowClass, onPresets: () -> Unit) {
    val hasPresets = state.params.getOrNull(state.selectedParam)?.brushes?.isNotEmpty() == true
    Row(
        Modifier.fillMaxWidth().height(BenchTokens.DockHeight).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SecondaryButton(Res.string.arena_presets, Res.drawable.ic_presets, enabled = hasPresets && state.busy == BenchBusy.Idle, onClick = onPresets)
        PrimaryButton(primaryCta(state, windowClass), onUiEvent, Modifier.weight(1f))
        SecondaryButton(Res.string.arena_hint, Res.drawable.ic_hint, enabled = canHint(state)) { onUiEvent(BenchUiEvent.RevealGate) }
    }
}

@Composable
private fun PrimaryButton(cta: PrimaryCta, onUiEvent: (BenchUiEvent) -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = { onUiEvent(cta.event) },
        enabled = cta.enabled,
        modifier = modifier.heightIn(min = BenchTokens.MinTouch),
        shape = RoundedCornerShape(BenchTokens.RadiusSoft),
        colors = ButtonDefaults.buttonColors(
            containerColor = BenchTokens.PrimaryAction,
            contentColor = BenchTokens.OnPrimaryAction,
            disabledContainerColor = BenchTokens.SurfaceElevated,
            disabledContentColor = BenchTokens.TextMuted,
        ),
    ) {
        Text(stringResource(cta.label), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun SecondaryButton(label: StringResource, icon: DrawableResource?, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = BenchTokens.MinTouch),
        shape = RoundedCornerShape(BenchTokens.RadiusSoft),
        border = androidx.compose.foundation.BorderStroke(1.dp, BenchTokens.Grid),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = BenchTokens.SurfaceElevated.copy(alpha = 0.5f),
            contentColor = BenchTokens.TextPrimary,
            disabledContentColor = BenchTokens.TextMuted,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp),
    ) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(stringResource(label), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

// ─────────────────────────────────────────── Expanded left stage ───────────────────────────────────────────

@Composable
private fun ExpandedStage(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, dockHeader: DockHeader?, chrome: ArenaChrome) {
    BoxWithConstraints(Modifier.fillMaxSize().background(BenchTokens.Surface)) {
        val codeHeight = maxHeight * 0.40f
        Column(Modifier.fillMaxSize()) {
            ExpandedHeader(state, chrome)
            Hairline()
            ModeStrips(state, onUiEvent, dockHeader)
            FullSource(state, onUiEvent, Modifier.fillMaxWidth().height(codeHeight).padding(top = 4.dp))
            Hairline()
            HeroStage(state, onUiEvent, showUndoRedo = false, showEvalReadout = true, modifier = Modifier.weight(1f))
            Hairline()
            ExpandedFooter(state, onUiEvent)
        }
    }
}

/** `Puzzles / Longest increasing run   Duplicates · 950` … `● Buggy 3 ≠ Expected 2` `1500 ?`. */
@Composable
private fun ExpandedHeader(state: BenchUiState, chrome: ArenaChrome) {
    val case = state.case ?: return
    Row(
        Modifier.fillMaxWidth().height(BenchTokens.HeaderHeight).padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (chrome.onBack != null) {
            IconButton(onClick = chrome.onBack) {
                Icon(painterResource(UiRes.drawable.ic_back), contentDescription = null, tint = BenchTokens.TextPrimary, modifier = Modifier.size(20.dp))
            }
        } else {
            val crumb = stringResource(Res.string.arena_back_puzzles)
            Text(
                crumb,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .then(if (chrome.onOpenPuzzles != null) Modifier.clickable(role = Role.Button, onClick = chrome.onOpenPuzzles) else Modifier),
                fontSize = 13.sp,
                color = BenchTokens.TextMuted,
                maxLines = 1,
            )
            Text("/", fontSize = 13.sp, color = BenchTokens.TextMuted)
        }
        Text(chrome.title ?: case.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BenchTokens.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            stringResource(Res.string.bench_case_meta, claimName(case.claim), case.family.replaceFirstChar { it.uppercase() }, case.resilience),
            modifier = Modifier.weight(1f).padding(start = 8.dp),
            fontSize = 12.sp,
            color = BenchTokens.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        PlateBadge(state)
        RatingPill(state.rigor)
    }
}

/** `PRESETS  All equal  Sorted up  Random` … undo · redo | `Hint` `Run Input`. */
@Composable
private fun ExpandedFooter(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit) {
    val param = state.params.getOrNull(state.selectedParam)
    Row(
        Modifier.fillMaxWidth().height(BenchTokens.DockHeight).padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val brushes = param?.brushes.orEmpty()
        if (brushes.isNotEmpty()) Eyebrow(stringResource(Res.string.arena_presets), Modifier.padding(end = 8.dp))
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            brushes.forEach { brush ->
                TextButton(
                    onClick = { onUiEvent(BenchUiEvent.BrushApplied(state.selectedParam, brush.id)) },
                    enabled = state.busy == BenchBusy.Idle,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Text(brush.label, fontSize = 13.sp, color = BenchTokens.TextSecondary, maxLines = 1)
                }
            }
        }
        UndoRedo(state, onUiEvent)
        Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(24.dp).background(BenchTokens.Grid))
        SecondaryButton(Res.string.arena_hint, null, enabled = canHint(state)) { onUiEvent(BenchUiEvent.RevealGate) }
        Spacer(Modifier.width(4.dp))
        PrimaryButton(primaryCta(state, AppWindowClass.Expanded), onUiEvent)
    }
}

private fun claimName(claim: ClaimKind): String = when (claim) {
    ClaimKind.REFUTE -> "Find the Bug"
    ClaimKind.ARBITRATE -> "Compare & Vote"
    ClaimKind.STRESS -> "Speed Test"
    ClaimKind.LINEAGE -> "Version History"
}

@Composable
private fun missionText(state: BenchUiState): String = stringResource(
    when {
        state.isArbitrate -> Res.string.arena_mission_arbitrate
        state.isStress -> Res.string.arena_mission_stress
        state.isLineage -> Res.string.arena_mission_lineage
        else -> Res.string.arena_mission_refute
    },
)

// ─────────────────────────────────────────── Right panel ───────────────────────────────────────────

/** Underlined text tabs on the panel's surface; the selected tab is TextPrimary over a 2 dp PrimaryAction rule. */
@Composable
private fun PanelTabs(tabs: List<Pair<InspectorTab, StringResource>>, selected: InspectorTab, onSelect: (InspectorTab) -> Unit) {
    Row(Modifier.fillMaxWidth().height(BenchTokens.HeaderHeight).padding(horizontal = 8.dp), verticalAlignment = Alignment.Bottom) {
        tabs.forEach { (tab, label) ->
            val isSelected = tab == selected
            Column(
                Modifier
                    .fillMaxHeight()
                    .width(IntrinsicSize.Max)
                    .clickable(role = Role.Tab) { onSelect(tab) }
                    .semantics {
                        this.selected = isSelected
                        role = Role.Tab
                    }
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    stringResource(label),
                    modifier = Modifier.padding(bottom = 12.dp),
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) BenchTokens.TextPrimary else BenchTokens.TextMuted,
                    maxLines = 1,
                )
                Box(Modifier.height(2.dp).fillMaxWidth().background(if (isSelected) BenchTokens.PrimaryAction else Color.Transparent))
            }
        }
    }
}

/** The tabs a puzzle type shows on the right: its own first tab, then Review, Replay and Proof. */
private fun panelTabs(state: BenchUiState): List<Pair<InspectorTab, StringResource>> {
    val first = when {
        state.isArbitrate -> InspectorTab.Rulings to Res.string.bench_inspector_rulings
        state.isStress -> InspectorTab.Tunnel to Res.string.bench_inspector_tunnel
        else -> InspectorTab.Moves to Res.string.arena_tab_moves
    }
    return listOf(
        first,
        InspectorTab.Debrief to Res.string.bench_inspector_debrief,
        InspectorTab.Trace to Res.string.bench_inspector_trace,
        InspectorTab.Capsule to Res.string.bench_inspector_capsule,
    )
}

/**
 * The live panels the ViewModel overload of `BenchScreen` plugs into the Expanded right panel's Review, Proof, Vote and
 * Speed Test tabs (each hosts its own ViewModel). Previews and headless tests leave them null and get a summary instead.
 */
class BenchInspectorSlots(
    val debrief: (@Composable (sessionId: String) -> Unit)? = null,
    val capsule: (@Composable (capsuleId: String) -> Unit)? = null,
    /** The live Compare & Vote panel of an Arbitrate puzzle (its ViewModel owns the search). */
    val rulings: (@Composable (caseId: String) -> Unit)? = null,
    /** The live Speed Test of a Stress puzzle (its ViewModel owns the sweeps). */
    val tunnel: (@Composable (caseId: String) -> Unit)? = null,
)

/** Content drawn under the arena header (the Bot Match opponent strip). */
typealias DockHeader = @Composable () -> Unit

/**
 * Expanded only: the right panel. A tab the puzzle type does not offer (Moves on Compare & Vote, say) shows the type's
 * first tab. Review shows [BenchUiState.lastSessionId] and Proof [BenchUiState.lastCapsuleId] through [slots] (a
 * summary without them); Vote hosts the open puzzle's live Compare & Vote, Speed Test its live sweeps.
 */
@Composable
private fun InspectorPane(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, slots: BenchInspectorSlots, modifier: Modifier = Modifier) {
    val tabs = panelTabs(state)
    val current = tabs.firstOrNull { it.first == state.inspector }?.first ?: tabs.first().first
    Column(modifier.fillMaxSize().background(BenchTokens.SurfaceRaised)) {
        PanelTabs(tabs, current, onSelect = { onUiEvent(BenchUiEvent.InspectorSelected(it)) })
        Hairline()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val sessionId = state.lastSessionId
            val capsuleId = state.lastCapsuleId
            val padded = Modifier.fillMaxSize().padding(16.dp)
            when (current) {
                InspectorTab.Moves -> MovesTab(state, onUiEvent, AppWindowClass.Expanded)

                InspectorTab.Trace -> Box(padded) { TracePanel(state, onUiEvent, AppWindowClass.Expanded) }

                InspectorTab.Debrief -> Box(padded) {
                    when {
                        sessionId == null -> PanelNote(stringResource(Res.string.bench_inspector_debrief_pending))
                        slots.debrief != null -> key(sessionId) { slots.debrief.invoke(sessionId) }
                        else -> state.debrief?.let { DebriefRow(it, onOpen = {}) }
                    }
                }

                InspectorTab.Capsule -> Box(padded) {
                    when {
                        capsuleId != null && slots.capsule != null -> key(capsuleId) { slots.capsule.invoke(capsuleId) }

                        else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PanelNote(
                                capsuleId ?: stringResource(Res.string.bench_inspector_capsule_pending),
                                Modifier.semantics { contentDescription = "Capsule pending" },
                            )
                            TextButton(onClick = { onUiEvent(BenchUiEvent.ImportCapsule) }) {
                                Text(stringResource(Res.string.capsule_import_title), fontSize = 13.sp, color = BenchTokens.TextPrimary)
                            }
                        }
                    }
                }

                InspectorTab.Rulings -> Box(padded) {
                    val case = state.case
                    when {
                        case == null || !state.isArbitrate -> PanelNote(stringResource(Res.string.bench_inspector_rulings_refute))
                        slots.rulings != null -> key(case.id) { slots.rulings.invoke(case.id) }
                        else -> ArbitrateRow(onOpen = { onUiEvent(BenchUiEvent.OpenRulings(AppWindowClass.Expanded)) })
                    }
                }

                InspectorTab.Tunnel -> Box(padded) {
                    val case = state.case
                    when {
                        case == null || !state.isStress -> PanelNote(
                            stringResource(Res.string.bench_inspector_tunnel_non_stress),
                            Modifier.semantics { contentDescription = "Tunnel unavailable" },
                        )

                        slots.tunnel != null -> key("tunnel:${case.id}") { slots.tunnel.invoke(case.id) }

                        else -> StressRow(onOpen = { onUiEvent(BenchUiEvent.OpenTunnel(AppWindowClass.Expanded)) })
                    }
                }
            }
        }
    }
}

/** The move log, the counterexample summary, and Shrink / Share Proof once a bug is found. */
@Composable
private fun MovesTab(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, windowClass: AppWindowClass) {
    val witness = state.witness
    MoveLogPanel(
        history = state.history,
        onSelect = { onUiEvent(BenchUiEvent.HistorySelected(it)) },
        summary = counterexampleSummary(state),
        actions = if (witness != null || state.canReduce) {
            {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(Res.string.arena_menu_shrink, Res.drawable.ic_shrink, enabled = state.canReduce && state.busy == BenchBusy.Idle, modifier = Modifier.weight(1f)) {
                        onUiEvent(BenchUiEvent.ReducePressed)
                    }
                    SecondaryButton(Res.string.arena_menu_share, Res.drawable.ic_share_proof, enabled = state.canSeal, modifier = Modifier.weight(1f)) {
                        onUiEvent(BenchUiEvent.SealPressed(windowClass))
                    }
                }
            }
        } else {
            null
        },
    )
}

/** The stored counterexample as summary rows: its input, each version's output while they disagree, and where it began. */
@Composable
private fun counterexampleSummary(state: BenchUiState): CounterexampleSummaryUi? {
    val witness = state.witness ?: return null
    val outputs = if (state.split != null) {
        state.outputs.map { out ->
            val lane = state.lanes.firstOrNull { it.index == out.lane }
            laneDisplayLabel(lane, "#${out.lane}") to out.text
        }
    } else {
        emptyList()
    }
    val firstBug = state.history.firstOrNull { it.split }?.inputText?.takeIf { it.isNotEmpty() && it != witness.minimalText }
    val shrunkFrom = firstBug
        ?: stringResource(Res.string.arena_minimal_shrunk_from_value, witness.foundElements).takeIf { witness.foundElements != witness.minimalElements }
    return CounterexampleSummaryUi(minimal = witness.minimal, input = witness.minimalText, outputs = outputs, shrunkFrom = shrunkFrom)
}

@Composable
private fun PanelNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontSize = 13.sp, color = BenchTokens.TextMuted)
}

/**
 * Replay of the committed input: Execution lanes, the timeline, Root Cause and the Watch; on Compact and Medium an
 * "Open full replay" action once a counterexample is stored.
 */
@Composable
private fun TracePanel(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, windowClass: AppWindowClass) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val trace = state.trace
        if (trace == null) {
            if (state.outputs.isNotEmpty()) {
                Eyebrow(stringResource(Res.string.bench_outputs))
                LaneOutputs(state.outputs, state.lanes, split = state.gauge.split)
            }
            PanelNote(stringResource(Res.string.bench_trace_pending))
        } else {
            TraceInspector(
                trace = trace,
                onAction = { onUiEvent(it.toBenchEvent()) },
                visibleLanes = state.lanes.filter { it.visible }.mapTo(HashSet()) { it.index },
                showTimeline = true,
            )
        }
        if (state.witness != null && windowClass != AppWindowClass.Expanded) {
            TextButton(onClick = { onUiEvent(BenchUiEvent.OpenReplay(windowClass)) }) {
                Text(stringResource(Res.string.bench_open_replay), fontSize = 13.sp, color = BenchTokens.TextPrimary)
            }
        }
    }
}

// ─────────────────────────────────────────── Shared rows ───────────────────────────────────────────

/** "Efficiency 83 · Rating 1500 → 1562" with a Review action. */
@Composable
private fun DebriefRow(summary: DebriefSummaryUi, onOpen: () -> Unit) {
    val efficiency = summary.efficiency?.toString() ?: "–"
    val rigor = summary.rigorText ?: "–"
    val text = stringResource(Res.string.bench_debrief_summary, efficiency, rigor) + (summary.band?.let { " · $it" } ?: "")
    Row(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceElevated, RoundedCornerShape(BenchTokens.RadiusTight))
            .clickable(onClickLabel = stringResource(Res.string.bench_open_debrief), onClick = onOpen)
            .padding(horizontal = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Debrief summary" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(text, modifier = Modifier.weight(1f), style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 1)
        TextButton(onClick = onOpen) {
            Text(stringResource(Res.string.bench_open_debrief), fontSize = 13.sp, color = BenchTokens.TextPrimary, maxLines = 1)
        }
    }
}

/** Compare & Vote without its live panel: the hint with Open Vote. */
@Composable
private fun ArbitrateRow(onOpen: () -> Unit) {
    ModeRow(stringResource(Res.string.bench_arbitrate_hint), stringResource(Res.string.bench_open_rulings), onOpen, Modifier.semantics(mergeDescendants = true) { contentDescription = "Arbitrate" })
}

/** Speed Test without its live panel: the hint with Open Speed Test. */
@Composable
private fun StressRow(onOpen: () -> Unit) {
    ModeRow(stringResource(Res.string.bench_stress_hint), stringResource(Res.string.bench_open_tunnel), onOpen, Modifier.semantics(mergeDescendants = true) { contentDescription = "Stress" })
}

/** Version History: the focused pair ("Pair S1 → S2") or the hint, with Open Version History. */
@Composable
private fun LineageRow(pairText: String?, onOpen: () -> Unit) {
    val text = pairText?.let { stringResource(Res.string.bench_lineage_pair, it) } ?: stringResource(Res.string.bench_lineage_hint)
    ModeRow(
        text,
        stringResource(Res.string.bench_open_lineage),
        onOpen,
        Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) {
            contentDescription = "Version History"
            stateDescription = text
        },
    )
}

@Composable
private fun ModeRow(text: String, action: String, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, modifier = Modifier.weight(1f), fontSize = 13.sp, color = BenchTokens.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onOpen) {
            Text(action, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = BenchTokens.TextPrimary, maxLines = 1)
        }
    }
}

/** A 1 dp full-bleed hairline in [BenchTokens.Grid]. */
@Composable
private fun Hairline(vertical: Boolean = false) {
    if (vertical) VerticalDivider(thickness = 1.dp, color = BenchTokens.Grid) else HorizontalDivider(thickness = 1.dp, color = BenchTokens.Grid)
}
