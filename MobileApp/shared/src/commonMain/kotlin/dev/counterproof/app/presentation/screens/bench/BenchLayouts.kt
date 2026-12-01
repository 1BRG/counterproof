package dev.counterproof.app.presentation.screens.bench

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.SpecCard
import dev.counterproof.app.presentation.navigation.AppWindowClass
import kotlin.math.max

/**
 * The three Solve layouts (North Star Phases 2 and 5):
 * - [BenchCompact] (phone, fits 360 × 780 without scrolling): top bar, the spec (collapsed to three lines), the version
 *   strip on Version History puzzles, the elastic 4-line code window, closeness with the outputs, the flexing input stage
 *   (never under 200 dp), presets and the pinned thumb dock. Shorter phones scroll the column between bar and dock.
 * - [BenchMedium]: two columns (spec + code | input, closeness and dock) over the collapsible Trace drawer.
 * - [BenchExpanded] (1440 × 900): the header, then for Find the Bug and Version History a 46 / 54 stage (spec, switcher
 *   and code | input, presets, closeness and dock) over the collapsible bottom Trace drawer (`⌘J`); for Compare & Vote
 *   and Stress Test a left stage beside a `bgRail` side panel hosting the live Votes or Benchmark. The column divider
 *   drags (32–68% of the width) and the open drawer resizes from its top edge (160 dp up to 480 dp or 55% of the height).
 *
 * [DockHeader] content (the match opponent strip) is mounted above the input stage. [SolveChrome.demotePrimaryCta]
 * turns the dock's warm-white CTA tonal when another surface owns the single primary action.
 */
@Composable
internal fun BenchCompact(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, chrome: SolveChrome, modifier: Modifier = Modifier, dockHeader: DockHeader? = null) {
    val case = state.case ?: return
    BoxWithConstraints(modifier.fillMaxSize()) {
        // The scrollable code window is 144 dp (seven lines) where the column has room (most phones) and gives the input
        // stage back on short viewports (it never goes below four lines). In a match it stops at five lines: `Expand` is
        // one tap away and the opponent bar needs the room.
        val codeMax = if (chrome.inBout) CODE_WINDOW_BOUT else CODE_WINDOW_HEIGHT
        val codeHeight = (maxHeight - COMPACT_CODE_ROOM).coerceIn(CODE_WINDOW_MIN, codeMax)
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PhoneTopBar(chrome)
            // Everything between the top bar and the pinned dock scrolls as one column, and the input stage takes the
            // room left over but never less than [INPUT_STAGE_MIN]: on a short phone (360 × 640) the column scrolls
            // instead of crushing the tree / graph / array builders.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val viewport = if (constraints.hasBoundedHeight) maxHeight else 0.dp
                StageFillColumn(
                    viewport = viewport,
                    minStage = INPUT_STAGE_MIN + PRESETS_ROOM,
                    spacing = 8.dp,
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    top = {
                        Column(Modifier.fillMaxWidth().tourAnchor(TourAnchorId.SpecAndCode), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SpecCard(case.statement, compact = true, showOverline = false, verticalPadding = 10.dp)
                            if (state.isLineage) VersionStrip(state, onUiEvent)
                            CompactCodeCard(state, onUiEvent, onExpand = { chrome.open(BenchOverlay.Code) }, windowHeight = codeHeight)
                        }
                        ClosenessStrip(state, detailed = false, showOutputs = true)
                        dockHeader?.invoke()
                    },
                    stage = {
                        InputStageWithPresets(state, onUiEvent, radius = 20.dp, spacing = 8.dp, modifier = Modifier.fillMaxSize(), compactPresets = true)
                    },
                )
            }
            PhoneDock(state, onUiEvent, onOpenTries = { chrome.open(BenchOverlay.Tries) }, modifier = Modifier.padding(bottom = 8.dp), demote = chrome.demotePrimaryCta, inBout = chrome.inBout)
        }
    }
}

/**
 * [top] stacked [spacing] apart, then [stage] filling what is left of [viewport] (at least [minStage]). Meant for a
 * vertically scrolling parent: when [top] plus [minStage] outgrow the viewport the whole column scrolls.
 */
@Composable
private fun StageFillColumn(
    viewport: Dp,
    minStage: Dp,
    spacing: Dp,
    top: @Composable ColumnScope.() -> Unit,
    stage: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        contents = listOf({ Column(verticalArrangement = Arrangement.spacedBy(spacing), content = top) }, stage),
        modifier = modifier,
    ) { (topMeasurables, stageMeasurables), constraints ->
        val width = constraints.maxWidth
        val gap = spacing.roundToPx()
        val topPlaceable = topMeasurables.firstOrNull()?.measure(Constraints(minWidth = width, maxWidth = width))
        val topHeight = topPlaceable?.height ?: 0
        val stageHeight = max(minStage.roundToPx(), viewport.roundToPx() - topHeight - gap)
        val stagePlaceable = stageMeasurables.firstOrNull()?.measure(Constraints.fixed(width, stageHeight))
        layout(width, topHeight + gap + stageHeight) {
            topPlaceable?.place(0, 0)
            stagePlaceable?.place(0, topHeight + gap)
        }
    }
}

/** The phone column height, beyond the code window, that keeps the input stage roomy: 144 dp of code from ~740 dp up. */
private val COMPACT_CODE_ROOM = 596.dp

/** The phone code window in a match: five lines (the full code is one `Expand` tap away). */
private val CODE_WINDOW_BOUT = 92.dp

/** The phone input stage never goes shorter than this, so canvas builders never clip their nodes. */
private val INPUT_STAGE_MIN = 200.dp

/** The 32 dp phone presets row and its 8 dp gap under the input stage. */
private val PRESETS_ROOM = 40.dp

@Composable
internal fun BenchMedium(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    chrome: SolveChrome,
    modifier: Modifier = Modifier,
    slots: BenchInspectorSlots = BenchInspectorSlots(),
    dockHeader: DockHeader? = null,
) {
    val case = state.case ?: return
    val panelMode = state.isArbitrate || state.isStress
    Column(modifier.fillMaxSize()) {
        DesktopHeader(chrome, meta = null)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.weight(0.44f).fillMaxHeight().endDivider().padding(16.dp).tourAnchor(TourAnchorId.SpecAndCode), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SpecCard(case.statement, compact = true, showOverline = true)
                if (state.isLineage) VersionStrip(state, onUiEvent)
                ImplementationPills(state, onUiEvent)
                CodePanel(state, onUiEvent, Modifier.weight(1f).fillMaxWidth().heightIn(min = CODE_MIN_HEIGHT))
            }
            Column(Modifier.weight(0.56f).fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                dockHeader?.invoke()
                InputStageWithPresets(state, onUiEvent, radius = CARD_RADIUS, spacing = 12.dp, modifier = Modifier.weight(1f).fillMaxWidth())
                ClosenessStrip(state, detailed = false, showOutputs = panelMode)
                DesktopDock(state, onUiEvent, AppWindowClass.Medium, onShowTrace = chrome.showTrace, onShowResults = chrome.showResults, demote = chrome.demotePrimaryCta, inBout = chrome.inBout)
            }
        }
        if (!panelMode) TraceDrawer(state, onUiEvent, open = chrome.drawerOpen, onToggle = chrome.toggleDrawer, onOpen = chrome.openDrawer, slots = slots, bodyHeight = 220.dp)
    }
}

@Composable
internal fun BenchExpanded(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    chrome: SolveChrome,
    meta: String?,
    modifier: Modifier = Modifier,
    slots: BenchInspectorSlots = BenchInspectorSlots(),
    dockHeader: DockHeader? = null,
) {
    val case = state.case ?: return
    val panelMode = state.isArbitrate || state.isStress
    val leftShare = rememberSaveable(panelMode) { mutableFloatStateOf(if (panelMode) 0.56f else 0.46f) }
    val drawerBody = rememberSaveable { mutableFloatStateOf(DRAWER_BODY_DEFAULT.value) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val drawerMax = min(DRAWER_BODY_MAX, maxHeight * DRAWER_MAX_FRACTION).coerceAtLeast(DRAWER_BODY_MIN)
        val bodyHeight = drawerBody.floatValue.dp.coerceIn(DRAWER_BODY_MIN, drawerMax)
        // Dragging the top edge up grows the drawer.
        val resizeDrawer: (Dp) -> Unit = { delta -> drawerBody.floatValue = (bodyHeight - delta).coerceIn(DRAWER_BODY_MIN, drawerMax).value }
        Column(Modifier.fillMaxSize()) {
            DesktopHeader(chrome, meta)
            if (panelMode) {
                // The Benchmark owns patterns and the CTA: the left stage keeps only spec, code and input.
                val benchmarkActive = state.isStress && slots.tunnel != null
                ResizableColumns(
                    share = leftShare,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    left = {
                        Column(Modifier.fillMaxSize().endDivider()) {
                            Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (state.isArbitrate) {
                                    // Compare & Vote: spec, then `Code | Test Input`, so the code card owns the column
                                    // (14+ lines) by default instead of being crushed under the input stage and dock.
                                    // The spec + code anchor is the whole stage column (on its Code tab by default).
                                    Column(Modifier.weight(1f).fillMaxWidth().tourAnchor(TourAnchorId.SpecAndCode), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        SpecCard(case.statement, compact = false, showOverline = true)
                                        ArbitrateStageColumn(state, onUiEvent, chrome, case.id, dockHeader)
                                    }
                                } else {
                                    Column(Modifier.weight(1f).fillMaxWidth().tourAnchor(TourAnchorId.SpecAndCode), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        SpecCard(case.statement, compact = false, showOverline = true)
                                        ImplementationPills(state, onUiEvent)
                                        CodePanel(state, onUiEvent, Modifier.weight(1f).fillMaxWidth().heightIn(min = CODE_MIN_HEIGHT))
                                    }
                                    dockHeader?.invoke()
                                    InputStageWithPresets(
                                        state,
                                        onUiEvent,
                                        radius = CARD_RADIUS,
                                        spacing = 12.dp,
                                        modifier = Modifier.fillMaxWidth(),
                                        stageModifier = Modifier.fillMaxWidth().height(if (chrome.drawerOpen) 180.dp else 240.dp),
                                        showPresets = !benchmarkActive,
                                    )
                                    if (!benchmarkActive) {
                                        DesktopDock(state, onUiEvent, AppWindowClass.Expanded, onShowTrace = chrome.showTrace, onShowResults = chrome.showResults, demote = chrome.demotePrimaryCta, inBout = chrome.inBout)
                                    }
                                }
                            }
                            TraceDrawer(state, onUiEvent, open = chrome.drawerOpen, onToggle = chrome.toggleDrawer, onOpen = chrome.openDrawer, slots = slots, bodyHeight = bodyHeight, onResize = resizeDrawer)
                        }
                    },
                    right = { SidePanel(state, onUiEvent, slots, Modifier.fillMaxSize()) },
                )
            } else {
                ResizableColumns(
                    share = leftShare,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    left = {
                        Column(Modifier.fillMaxSize().endDivider().padding(24.dp).tourAnchor(TourAnchorId.SpecAndCode), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SpecCard(case.statement, compact = false, showOverline = true)
                            if (state.isLineage) VersionStrip(state, onUiEvent)
                            ImplementationPills(state, onUiEvent)
                            CodePanel(state, onUiEvent, Modifier.weight(1f).fillMaxWidth().heightIn(min = CODE_MIN_HEIGHT))
                        }
                    },
                    right = {
                        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            dockHeader?.invoke()
                            InputStageWithPresets(state, onUiEvent, radius = CARD_RADIUS, spacing = 14.dp, modifier = Modifier.weight(1f).fillMaxWidth())
                            ClosenessStrip(state, detailed = true, showOutputs = false)
                            DesktopDock(state, onUiEvent, AppWindowClass.Expanded, onShowTrace = chrome.showTrace, onShowResults = chrome.showResults, demote = chrome.demotePrimaryCta, inBout = chrome.inBout)
                        }
                    },
                )
                TraceDrawer(state, onUiEvent, open = chrome.drawerOpen, onToggle = chrome.toggleDrawer, onOpen = chrome.openDrawer, slots = slots, bodyHeight = bodyHeight, onResize = resizeDrawer)
            }
        }
    }
}

/**
 * The Desktop Compare & Vote left stage below the spec: the `Code | Test Input` switcher, then either the option pills
 * over the full-height code card (default), or the input stage, presets and the tonal `Run` dock (the side panel's
 * `Export kotlin.test Suite` owns the warm-white CTA). The choice is kept per puzzle.
 */
@Composable
private fun ColumnScope.ArbitrateStageColumn(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    chrome: SolveChrome,
    caseId: String,
    dockHeader: DockHeader?,
) {
    var stage by rememberSaveable(caseId) { mutableStateOf(ArbitrateStage.Code) }
    ArbitrateStageSwitcher(stage, onSelect = { stage = it })
    when (stage) {
        ArbitrateStage.Code -> {
            ImplementationPills(state, onUiEvent)
            CodePanel(state, onUiEvent, Modifier.weight(1f).fillMaxWidth().heightIn(min = CODE_MIN_HEIGHT))
        }

        ArbitrateStage.Input -> {
            dockHeader?.invoke()
            InputStageWithPresets(state, onUiEvent, radius = CARD_RADIUS, spacing = 12.dp, modifier = Modifier.weight(1f).fillMaxWidth())
            DesktopDock(state, onUiEvent, AppWindowClass.Expanded, onShowTrace = chrome.showTrace, onShowResults = chrome.showResults, demote = true, inBout = chrome.inBout)
        }
    }
}

private val CARD_RADIUS = 14.dp

/** The Desktop code card never shrinks below a readable height, however long the spec or tall the drawer. */
private val CODE_MIN_HEIGHT = 140.dp

private val DRAWER_BODY_DEFAULT = 260.dp
private val DRAWER_BODY_MIN = 160.dp
private val DRAWER_BODY_MAX = 480.dp
private const val DRAWER_MAX_FRACTION = 0.55f

/** Content mounted above the input stage (the match opponent strip). */
typealias DockHeader = @Composable () -> Unit

/**
 * The live panels the ViewModel overload of `BenchScreen` plugs in (each hosts its own ViewModel): the drawer's
 * Results and Proof tabs, and the Desktop side panel of Compare & Vote and Stress Test puzzles. Previews and headless
 * tests leave them null and get a summary instead.
 */
class BenchInspectorSlots(
    val debrief: (@Composable (sessionId: String) -> Unit)? = null,
    val capsule: (@Composable (capsuleId: String) -> Unit)? = null,
    /** The live Votes of a Compare & Vote puzzle (its ViewModel owns the fuzzer). */
    val rulings: (@Composable (caseId: String) -> Unit)? = null,
    /** The live Benchmark of a Stress Test puzzle (its ViewModel owns the sweeps). */
    val tunnel: (@Composable (caseId: String) -> Unit)? = null,
)
