package dev.counterproof.app.presentation.screens.bench

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.counterproof.app.presentation.components.studio.SpecCard
import dev.counterproof.app.presentation.navigation.AppWindowClass

/**
 * The three Solve layouts (North Star Phase 2):
 * - [BenchCompact] (phone, safe at 360 × 780, no outer scroll): top bar, the pinned spec, the version strip on Version
 *   History puzzles, the elastic 4-line code window, closeness with the outputs, the flexing input stage, presets and
 *   the floating thumb dock. Code, closeness, input and dock stay on one screen: nothing hides behind a tab.
 * - [BenchMedium]: two columns (spec + code | input, closeness and dock) over the collapsible Trace drawer.
 * - [BenchExpanded] (1440 × 900): the header, then for Find the Bug and Version History a 46 / 54 stage (spec, switcher
 *   and code | input, presets, closeness and dock) over the collapsible bottom Trace drawer (`⌘J`); for Compare & Vote
 *   and Stress Test a left stage beside a `bgRail` side panel hosting the live Votes or Benchmark.
 *
 * [DockHeader] content (the Bout's opponent strip) is mounted above the input stage.
 */
@Composable
internal fun BenchCompact(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, chrome: SolveChrome, modifier: Modifier = Modifier, dockHeader: DockHeader? = null) {
    val case = state.case ?: return
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PhoneTopBar(chrome)
        SpecCard(case.statement, compact = true, showOverline = false)
        if (state.isLineage) VersionStrip(state, onUiEvent)
        CompactCodeCard(state, onUiEvent, onExpand = { chrome.open(BenchOverlay.Code) })
        ClosenessStrip(state, detailed = false, showOutputs = true)
        dockHeader?.invoke()
        InputStage(state, onUiEvent, radius = 20.dp, modifier = Modifier.weight(1f).fillMaxWidth())
        PresetsRow(state, onUiEvent)
        PhoneDock(state, onUiEvent, onOpenTries = { chrome.open(BenchOverlay.Tries) }, modifier = Modifier.padding(bottom = 8.dp))
    }
}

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
            Column(Modifier.weight(0.44f).fillMaxHeight().endDivider().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SpecCard(case.statement, compact = true, showOverline = true)
                if (state.isLineage) VersionStrip(state, onUiEvent)
                ImplementationPills(state, onUiEvent)
                CodePanel(state, onUiEvent, Modifier.weight(1f).fillMaxWidth())
            }
            Column(Modifier.weight(0.56f).fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                dockHeader?.invoke()
                InputStage(state, onUiEvent, radius = CARD_RADIUS, modifier = Modifier.weight(1f).fillMaxWidth())
                PresetsRow(state, onUiEvent)
                ClosenessStrip(state, detailed = false, showOutputs = panelMode)
                DesktopDock(state, onUiEvent, AppWindowClass.Medium, onShowTrace = chrome.showTrace)
            }
        }
        if (!panelMode) TraceDrawer(state, onUiEvent, open = chrome.drawerOpen, onToggle = chrome.toggleDrawer, slots = slots, bodyHeight = 220.dp)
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
    Column(modifier.fillMaxSize()) {
        DesktopHeader(chrome, meta)
        if (state.isArbitrate || state.isStress) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.weight(0.56f).fillMaxHeight().endDivider()) {
                    Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SpecCard(case.statement, compact = false, showOverline = true)
                        ImplementationPills(state, onUiEvent)
                        CodePanel(state, onUiEvent, Modifier.weight(1f).fillMaxWidth())
                        dockHeader?.invoke()
                        InputStage(state, onUiEvent, radius = CARD_RADIUS, modifier = Modifier.fillMaxWidth().height(if (chrome.drawerOpen) 180.dp else 240.dp))
                        PresetsRow(state, onUiEvent)
                        DesktopDock(state, onUiEvent, AppWindowClass.Expanded, onShowTrace = chrome.showTrace)
                    }
                    TraceDrawer(state, onUiEvent, open = chrome.drawerOpen, onToggle = chrome.toggleDrawer, slots = slots, bodyHeight = 220.dp)
                }
                SidePanel(state, onUiEvent, slots, Modifier.weight(0.44f).fillMaxHeight())
            }
        } else {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.weight(0.46f).fillMaxHeight().endDivider().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SpecCard(case.statement, compact = false, showOverline = true)
                    if (state.isLineage) VersionStrip(state, onUiEvent)
                    ImplementationPills(state, onUiEvent)
                    CodePanel(state, onUiEvent, Modifier.weight(1f).fillMaxWidth())
                }
                Column(Modifier.weight(0.54f).fillMaxHeight().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    dockHeader?.invoke()
                    InputStage(state, onUiEvent, radius = CARD_RADIUS, modifier = Modifier.weight(1f).fillMaxWidth())
                    PresetsRow(state, onUiEvent)
                    ClosenessStrip(state, detailed = true, showOutputs = false)
                    DesktopDock(state, onUiEvent, AppWindowClass.Expanded, onShowTrace = chrome.showTrace)
                }
            }
            TraceDrawer(state, onUiEvent, open = chrome.drawerOpen, onToggle = chrome.toggleDrawer, slots = slots)
        }
    }
}

private val CARD_RADIUS = 14.dp

/** Content mounted above the input stage (the Bout's opponent strip). */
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
