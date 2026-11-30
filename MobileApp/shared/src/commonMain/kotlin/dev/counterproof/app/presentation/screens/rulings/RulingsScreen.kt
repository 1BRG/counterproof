package dev.counterproof.app.presentation.screens.rulings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.engine.fuzz.StopReason
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.auto_check
import dev.counterproof.app.generated.resources.mode_compare
import dev.counterproof.app.generated.resources.rulings_all_agreed
import dev.counterproof.app.generated.resources.rulings_all_cases_count
import dev.counterproof.app.generated.resources.rulings_autocheck_all
import dev.counterproof.app.generated.resources.rulings_autocheck_strike
import dev.counterproof.app.generated.resources.rulings_distilling
import dev.counterproof.app.generated.resources.rulings_export_cta
import dev.counterproof.app.generated.resources.rulings_export_status
import dev.counterproof.app.generated.resources.rulings_fuzz_finished
import dev.counterproof.app.generated.resources.rulings_fuzz_pause_short
import dev.counterproof.app.generated.resources.rulings_fuzz_paused
import dev.counterproof.app.generated.resources.rulings_fuzz_ready
import dev.counterproof.app.generated.resources.rulings_fuzz_running
import dev.counterproof.app.generated.resources.rulings_fuzz_runs
import dev.counterproof.app.generated.resources.rulings_fuzz_start_short
import dev.counterproof.app.generated.resources.rulings_loading
import dev.counterproof.app.generated.resources.rulings_not_started
import dev.counterproof.app.generated.resources.rulings_struck_lanes
import dev.counterproof.app.generated.resources.rulings_surviving_lanes
import dev.counterproof.app.generated.resources.rulings_tab_cases
import dev.counterproof.app.generated.resources.rulings_tab_tests
import dev.counterproof.app.generated.resources.rulings_tab_votes
import dev.counterproof.app.generated.resources.rulings_title
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.components.common.LocalTextEntryGate
import dev.counterproof.app.presentation.components.common.TextEntryGate
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.rulings.ClassList
import dev.counterproof.app.presentation.components.rulings.GuardAlertUi
import dev.counterproof.app.presentation.components.rulings.LaneChip
import dev.counterproof.app.presentation.components.rulings.RulingConsensusUi
import dev.counterproof.app.presentation.components.rulings.RulingDeck
import dev.counterproof.app.presentation.components.rulings.optionName
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StatusDot
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.components.studio.dividerTop
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.distill.DistillContent
import dev.counterproof.app.presentation.screens.distill.DistillUiEvent
import dev.counterproof.app.presentation.screens.distill.rememberSuiteSaver
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import org.jetbrains.compose.resources.stringResource

/** The pushed Compare & Vote route (Compact and Medium): `←` top bar over [RulingsContent]; key F starts or pauses. */
@Composable
fun RulingsScreen(
    viewModel: RulingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onUiEvent = rememberRulingsShell(viewModel, onBack)
    RulingsScreen(uiState = uiState, onUiEvent = onUiEvent, windowClass = LocalAppWindowClass.current, modifier = modifier.fillMaxSize())
}

/**
 * Compare & Vote inside the Desktop Solve side panel: the same content without a top bar, as one column for the
 * narrow panel. The Bench's own key map sends F through [BenchSessionHolder][dev.counterproof.app.data.repository.BenchSessionHolder];
 * leaving the screen pauses the fuzzer, so no search runs unseen.
 */
@Composable
fun RulingsPanel(
    viewModel: RulingsViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onUiEvent = rememberRulingsShell(viewModel, onBack = {})
    DisposableEffect(viewModel) { onDispose { viewModel.pause() } }
    RulingsContent(uiState, onUiEvent, AppWindowClass.Compact, modifier.fillMaxSize().padding(24.dp), fuzzKey = false)
}

/** Back and FileKit's saver for the inline suite around a [RulingsViewModel]. */
@Composable
internal fun rememberRulingsShell(viewModel: RulingsViewModel, onBack: () -> Unit): (RulingsUiEvent) -> Unit {
    val back by rememberUpdatedState(onBack)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val latest by rememberUpdatedState(state)
    val save = rememberSuiteSaver { name, error -> viewModel.onUiEvent(RulingsUiEvent.SuiteSaved(name, error)) }
    val sound = LocalStudioSound.current
    return { event ->
        when (event) {
            RulingsUiEvent.Back -> back()

            is RulingsUiEvent.Decide -> {
                if (!latest.deciding) sound.rulingCommit(isSweepComplete = false)
                viewModel.onUiEvent(event)
            }

            RulingsUiEvent.SaveSuite -> latest.distill?.takeIf { it.hasSource }?.let { save(it.fileName, it.source) }

            else -> viewModel.onUiEvent(event)
        }
    }
}

/** Pure overload for `@Preview`, store screenshots and headless UI tests. */
@Composable
fun RulingsScreen(
    uiState: RulingsUiState,
    onUiEvent: (RulingsUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    StudioPushedScaffold(
        title = uiState.caseTitle.ifEmpty { stringResource(Res.string.rulings_title) },
        onBack = { onUiEvent(RulingsUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
        badge = if (uiState.caseTitle.isNotEmpty()) stringResource(Res.string.mode_compare) else null,
        guidePage = GuidePage.CompareVote,
    ) {
        val pad = if (windowClass == AppWindowClass.Compact) 16.dp else 24.dp
        // The vote card sizes its input canvas by window class: previews and screenshots pass it explicitly.
        CompositionLocalProvider(LocalAppWindowClass provides windowClass) {
            RulingsContent(uiState, onUiEvent, windowClass, Modifier.weight(1f).fillMaxWidth().padding(start = pad, end = pad, top = 8.dp, bottom = 16.dp))
        }
    }
}

/**
 * The Compare & Vote body (blueprint Section 1.3). Compact (and the Desktop side panel): tonal tabs `Votes · N` /
 * `All Cases` / `Tests`, the live fuzzer card, Auto-Check alerts, then the vote deck, the case list or the inline
 * test export, over the export footer. Medium and Expanded: the same column beside `All Cases`. [fuzzKey] installs F
 * (start / pause) on the root.
 */
@Composable
fun RulingsContent(
    uiState: RulingsUiState,
    onUiEvent: (RulingsUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
    fuzzKey: Boolean = true,
) {
    // Inside the Solve side panel the Bench's gate is used; the pushed route installs its own for its F key.
    val own = remember { TextEntryGate() }
    val textEntry = LocalTextEntryGate.current ?: own
    if (uiState.loading || uiState.error != null) {
        Box(modifier.padding(vertical = 12.dp)) {
            Text(uiState.error ?: stringResource(Res.string.rulings_loading), style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary)
        }
        return
    }
    val keys = if (fuzzKey) {
        Modifier.onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.F && !e.isCtrlPressed && !e.isMetaPressed && !textEntry.active) {
                onUiEvent(RulingsUiEvent.ToggleFuzz)
                true
            } else {
                false
            }
        }
    } else {
        Modifier
    }
    CompositionLocalProvider(LocalTextEntryGate provides textEntry) {
        RulingsBody(uiState, onUiEvent, windowClass, modifier.then(keys))
    }
}

@Composable
private fun RulingsBody(uiState: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit, windowClass: AppWindowClass, modifier: Modifier) {
    val showFooter = !(uiState.view == RulingsView.Distill && uiState.distill != null)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (windowClass) {
            AppWindowClass.Compact -> Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Tabs(uiState, onUiEvent, withCases = true)
                FuzzCard(uiState, onUiEvent)
                uiState.message?.let { Message(it) }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val distill = uiState.distill
                    when {
                        uiState.view == RulingsView.Distill && distill != null -> DistillPane(uiState, onUiEvent)

                        uiState.view == RulingsView.Classes -> ClassList(uiState.classes, onOpenClass = { onUiEvent(RulingsUiEvent.OpenClass(it)) }, Modifier.fillMaxSize(), front = uiState.frontClassId)

                        else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            AutoCheckAlerts(uiState)
                            Deck(uiState, onUiEvent, Modifier.fillMaxWidth().tourAnchor(TourAnchorId.RulingsDeck))
                        }
                    }
                }
            }

            AppWindowClass.Medium, AppWindowClass.Expanded -> Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(0.58f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tabs(uiState, onUiEvent, withCases = false)
                    FuzzCard(uiState, onUiEvent)
                    uiState.message?.let { Message(it) }
                    OptionsSummary(uiState)
                    AutoCheckAlerts(uiState)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (uiState.view == RulingsView.Distill && uiState.distill != null) {
                            DistillPane(uiState, onUiEvent)
                        } else {
                            Deck(uiState, onUiEvent, Modifier.fillMaxWidth().tourAnchor(TourAnchorId.RulingsDeck))
                        }
                    }
                }
                Column(Modifier.weight(0.42f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Overline(stringResource(Res.string.rulings_all_cases_count, uiState.classes.size), modifier = Modifier.padding(top = 10.dp))
                    ClassList(uiState.classes, onOpenClass = { onUiEvent(RulingsUiEvent.OpenClass(it)) }, Modifier.weight(1f).fillMaxWidth(), front = uiState.frontClassId)
                }
            }
        }
        // Compact has no `Still in` chips, so its footer's `N still in` caption is the survivors anchor.
        if (showFooter) ExportFooter(uiState, onUiEvent, anchorSurvivors = windowClass == AppWindowClass.Compact)
    }
}

/** `Votes · N` · `All Cases` · `Tests`: borderless tonal pills, the active one on `bgHover`. */
@Composable
private fun Tabs(state: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit, withCases: Boolean) {
    val inTests = state.view == RulingsView.Distill && state.distill != null
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TonalPillButton(
            stringResource(Res.string.rulings_tab_votes, state.openCount),
            onClick = { onUiEvent(RulingsUiEvent.ViewSelected(RulingsView.Deck)) },
            selected = state.view == RulingsView.Deck || (!withCases && !inTests),
            height = 36.dp,
        )
        if (withCases) {
            TonalPillButton(
                stringResource(Res.string.rulings_tab_cases),
                onClick = { onUiEvent(RulingsUiEvent.ViewSelected(RulingsView.Classes)) },
                selected = state.view == RulingsView.Classes,
                height = 36.dp,
            )
        }
        TonalPillButton(
            stringResource(Res.string.rulings_tab_tests),
            onClick = { onUiEvent(if (state.distill != null) RulingsUiEvent.ViewSelected(RulingsView.Distill) else RulingsUiEvent.Distill) },
            enabled = state.distill != null || canExport(state),
            selected = inTests,
            height = 36.dp,
        )
    }
}

/** Mint dot + `Fuzzing · 1,420/s`, `4,810 runs · 3 disagreements open`, and a tonal Start / Pause. */
@Composable
private fun FuzzCard(state: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit) {
    val f = state.fuzz
    val head = when {
        f.running -> stringResource(Res.string.rulings_fuzz_running, KotlinTestEmitter.formatCount(f.perSecond))
        f.finished != null && f.finished != StopReason.Cancelled -> stringResource(Res.string.rulings_fuzz_finished)
        f.executions > 0 -> stringResource(Res.string.rulings_fuzz_paused)
        else -> stringResource(Res.string.rulings_fuzz_ready)
    }
    val sub = if (state.agreed) {
        stringResource(Res.string.rulings_all_agreed, state.lanes.size)
    } else {
        stringResource(Res.string.rulings_fuzz_runs, KotlinTestEmitter.formatCount(f.executions), state.openCount)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .tourAnchor(TourAnchorId.RulingsFuzzBar)
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.bgSurface)
            .semantics(mergeDescendants = true) {
                contentDescription = "Fuzz status"
                stateDescription = "$head · $sub"
            }
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(if (f.running) CounterproofColors.solved else CounterproofColors.textMuted)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(head, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
            Text(sub, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TonalPillButton(
            stringResource(if (f.running) Res.string.rulings_fuzz_pause_short else Res.string.rulings_fuzz_start_short),
            onClick = { onUiEvent(RulingsUiEvent.ToggleFuzz) },
            enabled = !state.complete,
            height = 34.dp,
        )
    }
}

/** `Still in` and `Ruled out` options as borderless chips (wide layouts). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionsSummary(state: RulingsUiState) {
    FlowRow(
        Modifier.tourAnchor(TourAnchorId.RulingsSurvivors),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Res.string.rulings_surviving_lanes), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
        state.survivors.forEach { LaneChip(it.index, it) }
        if (state.struck.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Text(stringResource(Res.string.rulings_struck_lanes), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
            state.struck.forEach { LaneChip(it.index, it) }
        }
    }
}

/** Auto-Check findings on a borderless `warningTint` strip: every option it ruled out, and the newest two broken checks. */
@Composable
private fun AutoCheckAlerts(state: RulingsUiState) {
    val (strikes, broken) = state.guardAlerts.partition { it.lane != null }
    val prefix = stringResource(Res.string.auto_check)
    (strikes + broken.takeLast(2)).forEach { a ->
        val body = alertText(a)
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = CounterproofColors.warning, fontWeight = FontWeight.SemiBold)) { append(prefix) }
                append("  ")
                append(body)
            },
            style = CounterproofTypography.uiBody,
            color = CounterproofColors.textPrimary,
            maxLines = 3,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(CounterproofColors.warningTint)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics { contentDescription = "Auto-Check alert" },
        )
    }
}

@Composable
private fun alertText(a: GuardAlertUi): String {
    val lane = a.lane
    return if (lane != null) {
        stringResource(Res.string.rulings_autocheck_strike, optionName(lane), a.guard, a.probeText)
    } else {
        stringResource(Res.string.rulings_autocheck_all, a.guard, a.probeText)
    }
}

/**
 * The quiet survivor caption and the single warm-white `Export kotlin.test Suite`. Wide enough (the Desktop side
 * panel, tablets) it is one footer row: the status pinned left and a normal-sized button pinned right; on a phone the
 * caption sits over a full-width thumb button. [anchorSurvivors] marks the caption as the tour's survivors anchor.
 */
@Composable
private fun ExportFooter(state: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit, anchorSurvivors: Boolean) {
    val statusAnchor = if (anchorSurvivors) Modifier.tourAnchor(TourAnchorId.RulingsSurvivors) else Modifier
    val status = stringResource(Res.string.rulings_export_status, state.survivors.size)
    val label = stringResource(if (state.distilling) Res.string.rulings_distilling else Res.string.rulings_export_cta)
    val onClick = { onUiEvent(RulingsUiEvent.Distill) }
    BoxWithConstraints(Modifier.fillMaxWidth().tourAnchor(TourAnchorId.RulingsExport).dividerTop().padding(top = 14.dp)) {
        if (maxWidth >= FOOTER_ROW_MIN_WIDTH) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(status, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).then(statusAnchor))
                PrimaryPillButton(label, onClick = onClick, enabled = canExport(state), modifier = Modifier.widthIn(min = 220.dp), height = 44.dp)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(status, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1, modifier = statusAnchor)
                PrimaryPillButton(label, onClick = onClick, enabled = canExport(state), modifier = Modifier.fillMaxWidth(), height = 46.dp)
            }
        }
    }
}

/** From this width the export footer is a single row (status left, button right) instead of a stacked plank. */
private val FOOTER_ROW_MIN_WIDTH = 440.dp

private fun canExport(state: RulingsUiState): Boolean = !state.distilling && (state.classes.isNotEmpty() || state.complete)

@Composable
private fun Deck(state: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit, modifier: Modifier) {
    RulingDeck(
        cards = state.cards,
        lanes = state.lanes,
        onDecide = { id, d -> onUiEvent(RulingsUiEvent.Decide(id, d)) },
        modifier = modifier,
        fuzzing = state.fuzz.running,
        summary = state.summary,
        onToggleFuzz = { onUiEvent(RulingsUiEvent.ToggleFuzz) },
        onDistill = { onUiEvent(RulingsUiEvent.Distill) },
        onReset = { onUiEvent(RulingsUiEvent.ResetArbitration) },
        reduceMotion = state.reduceMotion,
        enabled = !state.deciding,
        rejections = state.rejections,
        idleNote = if (state.notStarted) stringResource(Res.string.rulings_not_started) else null,
        consensus = if (state.agreed) {
            RulingConsensusUi(inputs = KotlinTestEmitter.formatCount(state.fuzz.executions), implementations = state.lanes.size, canResume = !state.complete)
        } else {
            null
        },
    )
}

@Composable
private fun DistillPane(state: RulingsUiState, onUiEvent: (RulingsUiEvent) -> Unit) {
    val distill = state.distill ?: return
    DistillContent(
        uiState = distill,
        onUiEvent = { e ->
            when (e) {
                DistillUiEvent.Copy -> onUiEvent(RulingsUiEvent.CopySuite)
                DistillUiEvent.SaveFile -> onUiEvent(RulingsUiEvent.SaveSuite)
                DistillUiEvent.Back -> onUiEvent(RulingsUiEvent.CloseDistill)
                else -> Unit
            }
        },
        windowClass = AppWindowClass.Compact,
        modifier = Modifier.fillMaxSize(),
        onClose = { onUiEvent(RulingsUiEvent.CloseDistill) },
    )
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = CounterproofTypography.uiBody,
        color = CounterproofColors.textPrimary,
        modifier = Modifier.semantics {
            contentDescription = "Rulings message"
            liveRegion = LiveRegionMode.Polite
        },
    )
}

@Preview
@Composable
private fun RulingsScreenCompactPreview() {
    CounterproofPreviewTheme {
        RulingsScreen(uiState = RulingsPreviewData.touching, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun RulingsScreenCompletePreview() {
    CounterproofPreviewTheme {
        RulingsScreen(uiState = RulingsPreviewData.complete, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 568, heightDp = 900)
@Composable
private fun RulingsPanelPreview() {
    CounterproofPreviewTheme {
        Box(Modifier.fillMaxSize().background(CounterproofColors.bgRail)) {
            RulingsContent(RulingsPreviewData.touching, {}, AppWindowClass.Compact, Modifier.fillMaxSize().padding(24.dp), fuzzKey = false)
        }
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "05-rulings")
@Composable
private fun RulingsStoreScreenshot_Phone_en() {
    CounterproofPreviewTheme {
        RulingsScreen(uiState = RulingsPreviewData.touching, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "05-rulings")
@Composable
private fun RulingsStoreScreenshot_Tablet_en() {
    CounterproofPreviewTheme {
        RulingsScreen(uiState = RulingsPreviewData.touching, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
