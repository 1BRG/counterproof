package dev.counterproof.app.presentation.screens.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.bench_empty_description
import dev.counterproof.app.generated.resources.bench_empty_title
import dev.counterproof.app.generated.resources.bench_loading
import dev.counterproof.app.generated.resources.guide_open
import dev.counterproof.app.generated.resources.guide_tour_this_page
import dev.counterproof.app.generated.resources.hint_title
import dev.counterproof.app.generated.resources.menu_abandon
import dev.counterproof.app.generated.resources.menu_ask_ai
import dev.counterproof.app.generated.resources.menu_import_proof
import dev.counterproof.app.generated.resources.menu_race
import dev.counterproof.app.generated.resources.menu_toggle_trace
import dev.counterproof.app.generated.resources.menu_version_ladder
import dev.counterproof.app.generated.resources.run_bar_redo
import dev.counterproof.app.generated.resources.run_bar_run
import dev.counterproof.app.generated.resources.run_bar_undo
import dev.counterproof.app.generated.resources.solve_browse_puzzles
import dev.counterproof.app.generated.resources.solve_close
import dev.counterproof.app.generated.resources.solve_more
import dev.counterproof.app.generated.resources.solve_quick_actions
import dev.counterproof.app.generated.resources.solve_save_proof
import dev.counterproof.app.generated.resources.solve_shrink
import dev.counterproof.app.generated.resources.solve_trace
import dev.counterproof.app.generated.resources.solve_tries_title
import dev.counterproof.app.presentation.components.bench.HintCheckpoint
import dev.counterproof.app.presentation.components.bench.HintPopover
import dev.counterproof.app.presentation.components.bench.HintTips
import dev.counterproof.app.presentation.components.common.DesktopShortcut
import dev.counterproof.app.presentation.components.common.DesktopShortcuts
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.LocalGuideActions
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.TourKind
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.getPlatform
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** What floats over the Solve workspace. Drawn in the layout (not a window), so key handling and tests stay simple. */
enum class BenchOverlay { None, Hint, Menu, QuickActions, Tries, Code }

/** The bot a `Match vs Bot` starts against (one of the four real `BotRoster` ids). */
const val DEFAULT_RACE_PROBER: String = "edgewalker"

/**
 * The screen chrome the layouts share: the title, where `←` goes, the overlay opener, and the Desktop Trace drawer's
 * open state (`⌘J`).
 */
internal class SolveChrome(
    val title: String,
    val onBack: () -> Unit,
    val backLabel: String,
    /** Desktop shows `←` only inside a Bout (the rail is the way back otherwise). */
    val desktopBack: Boolean,
    val open: (BenchOverlay) -> Unit,
    val drawerOpen: Boolean,
    val toggleDrawer: () -> Unit,
    /** Expands the Desktop drawer (never collapses it): its tabs and the dock's actions open it on the tab they pick. */
    val openDrawer: () -> Unit,
    val showTrace: () -> Unit,
    /** The dock's `Results`: the Desktop drawer expanded on its Results tab, the Debrief sheet elsewhere. */
    val showResults: () -> Unit,
    /** Another surface owns the single warm-white CTA (a settled match, the drawer's Results / Proof): the dock's is tonal. */
    val demotePrimaryCta: Boolean = false,
    /** A match vs a bot hosts this Solve: the dock's CTA is always `Run` (never a pushed panel). */
    val inBout: Boolean = false,
    /** The Hint's Step 2 was unfolded for this puzzle: it opens unfolded from then on. */
    val hintStep2Shown: Boolean = false,
    val showHintStep2: () -> Unit = {},
)

// ── Top bars ─────────────────────────────────────────────────────────────────────────────────────────────────────

/** Phone: `←`, the Newsreader title (one line), `[? Hint]` and `⋯`, 44 dp tall. */
@Composable
internal fun PhoneTopBar(chrome: SolveChrome, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(chrome)
        Text(
            chrome.title,
            style = CounterproofTypography.titlePhone,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        Row(Modifier.tourAnchor(TourAnchorId.TopBarTools), verticalAlignment = Alignment.CenterVertically) {
            HintPill(onClick = { chrome.open(BenchOverlay.Hint) })
            Spacer(Modifier.width(6.dp))
            RoundAction("⋯", stringResource(Res.string.solve_more), size = 40.dp) { chrome.open(BenchOverlay.Menu) }
        }
    }
}

/**
 * Desktop: a 52 dp header over a `borderDivider`: the Newsreader title, a tonal mode pill (`Find the Bug ·
 * Difficulty 1283`), and on the right `[? Hint]`, the quick-actions key (`[⌘K]` on a Mac, `[Ctrl+K]` elsewhere) and `[⋯]`.
 */
@Composable
internal fun DesktopHeader(chrome: SolveChrome, meta: String?, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(52.dp).bottomDivider().padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Title and mode pill take all the free width (the title ellipsizes), so Hint, ⌘K and ⋯ stay flush right.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (chrome.desktopBack) BackButton(chrome)
            Text(chrome.title, style = CounterproofTypography.titleDesktop, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (meta != null) {
                Text(
                    meta,
                    style = CounterproofTypography.uiCaption,
                    color = CounterproofColors.textSecondary,
                    maxLines = 1,
                    modifier = Modifier.clip(CircleShape).background(CounterproofColors.bgElevated).padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        Row(Modifier.tourAnchor(TourAnchorId.TopBarTools), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HintPill(onClick = { chrome.open(BenchOverlay.Hint) })
            val quick = stringResource(Res.string.solve_quick_actions)
            // The `⌘K` / `Ctrl+K` key label is Desktop's; Android tablets get the plain words.
            TonalPillButton(
                if (isDesktop()) DesktopShortcuts.label(DesktopShortcut.QuickActions) else quick,
                onClick = { chrome.open(BenchOverlay.QuickActions) },
                height = 36.dp,
                modifier = Modifier.semantics { contentDescription = quick },
            )
            RoundAction("⋯", stringResource(Res.string.solve_more), size = 36.dp) { chrome.open(BenchOverlay.Menu) }
        }
    }
}

@Composable
private fun BackButton(chrome: SolveChrome) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = chrome.onBack)
            .semantics { contentDescription = chrome.backLabel },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(UiRes.drawable.ic_back), contentDescription = null, tint = CounterproofColors.textPrimary, modifier = Modifier.size(20.dp))
    }
}

/** `[? Hint]`: a compact tonal pill with a small `?` disc. */
@Composable
private fun HintPill(onClick: () -> Unit) {
    Row(
        Modifier
            .height(CounterproofTokens.PillHeightCompact + 4.dp)
            .clip(CircleShape)
            .background(CounterproofColors.bgElevated)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp).clip(CircleShape).background(CounterproofColors.bgHover), contentAlignment = Alignment.Center) {
            Text("?", style = CounterproofTypography.uiCaption, color = CounterproofColors.textPrimary)
        }
        Spacer(Modifier.width(6.dp))
        Text(stringResource(Res.string.hint_title), style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary)
    }
}

// ── Overlays ─────────────────────────────────────────────────────────────────────────────────────────────────────

/**
 * Everything that floats over Solve: the Hint popover, the `⋯` menu, the `⌘K` quick actions (top-right popovers),
 * and on phone the Tries, Code and Trace sheets (bottom). A tap on the scrim dismisses.
 */
@Composable
internal fun BenchOverlays(
    state: BenchUiState,
    onUiEvent: (BenchUiEvent) -> Unit,
    windowClass: AppWindowClass,
    overlay: BenchOverlay,
    onDismiss: () -> Unit,
    chrome: SolveChrome,
    inBout: Boolean,
    onStartRace: ((caseId: String, proberId: String) -> Unit)?,
    onAskBugHunter: ((caseId: String) -> Unit)?,
) {
    val phone = windowClass == AppWindowClass.Compact
    val traceSheet = phone && state.panel == BenchPanel.Trace
    if (overlay == BenchOverlay.None && !traceSheet) return
    val dismissTrace = { onUiEvent(BenchUiEvent.PanelSelected(BenchPanel.Probe)) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetMax = maxHeight * 0.85f
        Scrim(onDismiss = { if (overlay != BenchOverlay.None) onDismiss() else dismissTrace() })
        val popoverPadding = Modifier.padding(top = if (phone) 48.dp else 56.dp, end = if (phone) 12.dp else 24.dp, start = 12.dp)
        when (overlay) {
            BenchOverlay.Hint -> Box(Modifier.align(Alignment.TopEnd).then(popoverPadding)) { HintFor(state, onUiEvent, onDismiss, chrome) }

            BenchOverlay.Menu -> Box(Modifier.align(Alignment.TopEnd).then(popoverPadding)) {
                OverflowMenu(state, inBout, onUiEvent, onDismiss, onStartRace, onAskBugHunter)
            }

            BenchOverlay.QuickActions -> Box(Modifier.align(Alignment.TopEnd).then(popoverPadding)) {
                QuickActionsMenu(state, inBout, windowClass, onUiEvent, onDismiss, chrome)
            }

            BenchOverlay.Tries -> Sheet(stringResource(Res.string.solve_tries_title), onDismiss, sheetMax, Modifier.align(Alignment.BottomCenter)) {
                TriesList(state.history, onSelect = {
                    onUiEvent(BenchUiEvent.HistorySelected(it))
                    onDismiss()
                })
            }

            BenchOverlay.Code -> Sheet(state.lanes.getOrNull(state.selectedLane)?.let { laneDisplayName(it) } ?: "", onDismiss, sheetMax, Modifier.align(Alignment.BottomCenter), scroll = false) {
                ImplementationPills(state, onUiEvent)
                CodePanel(state, onUiEvent, Modifier.fillMaxWidth().weight(1f).padding(top = 12.dp))
            }

            BenchOverlay.None -> if (traceSheet) {
                Sheet(stringResource(Res.string.solve_trace), dismissTrace, sheetMax, Modifier.align(Alignment.BottomCenter)) {
                    TraceSheetBody(state, onUiEvent)
                }
            }
        }
    }
}

@Composable
private fun Scrim(onDismiss: () -> Unit) {
    val close = stringResource(Res.string.solve_close)
    Box(
        Modifier
            .fillMaxSize()
            .background(SCRIM)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = close, onClick = onDismiss),
    )
}

private val SCRIM = Color(0x99000000)

/** A calm bottom sheet: `bgSurface`, 20 dp top corners, a Newsreader title and a tonal Close. */
@Composable
private fun Sheet(title: String, onClose: () -> Unit, maxHeight: Dp, modifier: Modifier, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .then(if (scroll) Modifier.heightIn(max = maxHeight) else Modifier.height(maxHeight))
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(CounterproofColors.bgSurface)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = CounterproofTypography.titleCard, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            TonalPillButton(stringResource(Res.string.solve_close), onClick = onClose, height = CounterproofTokens.PillHeightCompact)
        }
        if (scroll) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
        } else {
            Column(Modifier.fillMaxWidth().weight(1f), content = content)
        }
    }
}

/** A borderless `bgElevated` popover list (16 dp corners). */
@Composable
private fun PopoverList(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .widthIn(min = 240.dp, max = 320.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgElevated)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(vertical = 6.dp),
    ) {
        if (title != null) {
            Text(title, style = CounterproofTypography.microOverline, color = CounterproofColors.textSecondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        content()
    }
}

/**
 * Keyboard shortcut labels ([DesktopShortcuts]: `⌘O` on a Mac, `Ctrl+O` elsewhere …) are Desktop's: Android, tablets
 * included, never shows them.
 */
internal fun isDesktop(): Boolean = getPlatform() == Platform.Desktop

@Composable
private fun MenuItem(text: String, shortcut: String? = null, enabled: Boolean = true, color: Color = CounterproofColors.textPrimary, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = CounterproofTypography.uiBody, color = if (enabled) color else CounterproofColors.textSecondary, modifier = Modifier.weight(1f))
        if (shortcut != null && isDesktop()) Text(shortcut, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, textAlign = TextAlign.End)
    }
}

/** The `⋯` menu: Match vs Bot, Ask Bug Hunter AI, View Version Ladder, Import Proof, How It Works, Tour This Page, Abandon Puzzle. */
@Composable
private fun OverflowMenu(
    state: BenchUiState,
    inBout: Boolean,
    onUiEvent: (BenchUiEvent) -> Unit,
    onDismiss: () -> Unit,
    onStartRace: ((caseId: String, proberId: String) -> Unit)?,
    onAskBugHunter: ((caseId: String) -> Unit)?,
) {
    val case = state.case ?: return
    fun act(block: () -> Unit) {
        onDismiss()
        block()
    }
    PopoverList {
        if (!inBout && state.supportsBotMatch && onStartRace != null) MenuItem(stringResource(Res.string.menu_race)) { act { onStartRace(case.id, DEFAULT_RACE_PROBER) } }
        if (onAskBugHunter != null) MenuItem(stringResource(Res.string.menu_ask_ai)) { act { onAskBugHunter(case.id) } }
        if (state.isLineage) MenuItem(stringResource(Res.string.menu_version_ladder)) { act { onUiEvent(BenchUiEvent.OpenLineage) } }
        MenuItem(stringResource(Res.string.menu_import_proof), shortcut = DesktopShortcuts.label(DesktopShortcut.ImportProof)) { act { onUiEvent(BenchUiEvent.ImportCapsule) } }
        GuideMenuItems(inBout, ::act)
        if (!inBout) MenuItem(stringResource(Res.string.menu_abandon), color = CounterproofColors.error) { act { onUiEvent(BenchUiEvent.AbandonCase) } }
    }
}

/** `⌘K` / `Ctrl+K`: the quick actions with their shortcuts ([MenuItem] prints them on Desktop only). */
@Composable
private fun QuickActionsMenu(state: BenchUiState, inBout: Boolean, windowClass: AppWindowClass, onUiEvent: (BenchUiEvent) -> Unit, onDismiss: () -> Unit, chrome: SolveChrome) {
    fun act(block: () -> Unit) {
        onDismiss()
        block()
    }
    PopoverList(title = stringResource(Res.string.solve_quick_actions)) {
        MenuItem(stringResource(Res.string.run_bar_run), DesktopShortcuts.label(DesktopShortcut.Run), enabled = state.canRun) { act { onUiEvent(BenchUiEvent.RunPressed) } }
        if (state.canReduce) MenuItem(stringResource(Res.string.solve_shrink), "R") { act { onUiEvent(BenchUiEvent.ReducePressed) } }
        if (state.canSeal) MenuItem(stringResource(Res.string.solve_save_proof), "S") { act { onUiEvent(BenchUiEvent.SealPressed(windowClass)) } }
        MenuItem(stringResource(Res.string.hint_title)) { chrome.open(BenchOverlay.Hint) }
        if (windowClass != AppWindowClass.Compact && !state.isArbitrate && !state.isStress) {
            MenuItem(stringResource(Res.string.menu_toggle_trace), DesktopShortcuts.label(DesktopShortcut.ToggleTrace)) { act { chrome.toggleDrawer() } }
        }
        MenuItem(stringResource(Res.string.run_bar_undo), DesktopShortcuts.label(DesktopShortcut.Undo), enabled = state.canUndo) { act { onUiEvent(BenchUiEvent.Undo) } }
        MenuItem(stringResource(Res.string.run_bar_redo), DesktopShortcuts.label(DesktopShortcut.Redo), enabled = state.canRedo) { act { onUiEvent(BenchUiEvent.Redo) } }
        MenuItem(stringResource(Res.string.menu_import_proof), DesktopShortcuts.label(DesktopShortcut.ImportProof)) { act { onUiEvent(BenchUiEvent.ImportCapsule) } }
        GuideMenuItems(inBout, ::act)
    }
}

/**
 * `How It Works` and `Tour This Page`: the app guide's entries in the `⋯` and `⌘K` menus (each closes the menu first).
 * The guide opens on, and the tour is, Solve's own page, or Match vs Bot's [inBout].
 */
@Composable
private fun GuideMenuItems(inBout: Boolean, act: (() -> Unit) -> Unit) {
    val guide = LocalGuideActions.current
    MenuItem(stringResource(Res.string.guide_open)) { act { if (inBout) guide.openGuidePage(GuidePage.MatchBot) else guide.openGuide() } }
    MenuItem(stringResource(Res.string.guide_tour_this_page)) { act { guide.startTour(if (inBout) TourKind.Bout else TourKind.Solve) } }
}

/**
 * The Hint popover for the open puzzle: its tip, the one-tap brush the Bench chose for the current probe (a valid
 * setup that never splits; no Apply button when none qualifies), the checkpoint reveal and the puzzle's own nudge.
 */
@Composable
private fun HintFor(state: BenchUiState, onUiEvent: (BenchUiEvent) -> Unit, onDismiss: () -> Unit, chrome: SolveChrome) {
    val case = state.case ?: return
    val param = state.selectedParam
    val current = remember(state.params) { Probe(state.params.map { it.value }) }
    LaunchedEffect(param, current) { onUiEvent(BenchUiEvent.HintRequested(param)) }
    val preset = state.hintBrush?.takeIf { it.param == param && it.probe == current && it.brushId != null }
    val gauge = state.gauge
    val checkpoint = when {
        gauge.gateText != null && gauge.targetKind != TargetKind.Contract -> HintCheckpoint.Revealed(gauge.gateText, gauge.gateLine)
        state.revealsLeft > 0 -> HintCheckpoint.Available(state.revealsLeft, enabled = gauge.gateLane != null)
        else -> HintCheckpoint.Exhausted
    }
    HintPopover(
        tip = HintTips.tipFor(case.family, case.id),
        presetLabel = preset?.label,
        checkpoint = checkpoint,
        onApplyPreset = {
            val id = preset?.brushId
            if (id != null) onUiEvent(BenchUiEvent.BrushApplied(param, id))
            onDismiss()
        },
        onReveal = { onUiEvent(BenchUiEvent.RevealGate) },
        nudge = HintTips.nudgeFor(case.id),
        step2Shown = chrome.hintStep2Shown,
        onShowStep2 = chrome.showHintStep2,
    )
}

// ── Empty / loading ──────────────────────────────────────────────────────────────────────────────────────────────

/** No puzzle open (or loading, or a puzzle that failed): a calm centre with `Browse Puzzles`, so no one is stranded. */
@Composable
internal fun BenchEmptyState(state: BenchUiState, onBrowse: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().background(CounterproofColors.bgCanvas).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                state.loading -> stringResource(Res.string.bench_loading)
                state.error != null -> state.error
                else -> stringResource(Res.string.bench_empty_title)
            },
            style = CounterproofTypography.titleDesktop,
            textAlign = TextAlign.Center,
        )
        if (!state.loading) {
            if (state.error == null) {
                Text(stringResource(Res.string.bench_empty_description), style = CounterproofTypography.uiBody, color = CounterproofColors.textMuted, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(8.dp))
            PrimaryPillButton(stringResource(Res.string.solve_browse_puzzles), onClick = onBrowse)
        }
    }
}
