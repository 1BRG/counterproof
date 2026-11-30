package dev.counterproof.app.presentation.screens.replay

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.replay_ask_detective
import dev.counterproof.app.generated.resources.replay_loading
import dev.counterproof.app.generated.resources.replay_title
import dev.counterproof.app.generated.resources.replay_witness
import dev.counterproof.app.generated.resources.replay_witness_minimal
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.presentation.components.bench.SourcePane
import dev.counterproof.app.presentation.components.capsule.ProofText
import dev.counterproof.app.presentation.components.common.BenchKeyAction
import dev.counterproof.app.presentation.components.common.benchKeyMap
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.replay.TraceAction
import dev.counterproof.app.presentation.components.replay.TraceInspector
import dev.counterproof.app.presentation.components.replay.TraceLaneUi
import dev.counterproof.app.presentation.components.replay.TraceTimelineFor
import dev.counterproof.app.presentation.components.replay.traceActionFor
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.components.studio.dividerTop
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.bench.ImplementationPill
import dev.counterproof.app.presentation.screens.bench.isHidden
import dev.counterproof.app.presentation.screens.bench.laneDisplayName
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import org.jetbrains.compose.resources.stringResource

/** Test tags of the Replay controls. */
object ReplayTags {
    const val ASK_DETECTIVE = "replay_ask_detective"
}

/**
 * The pushed Replay route. [onAskDetective] starts the Explainer AI on this counterexample (the Agent run route);
 * without it the Ask Explainer AI button is not shown.
 */
@Composable
fun ReplayScreen(
    viewModel: ReplayViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAskDetective: ((caseId: String, witnessId: String) -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val askDetective by rememberUpdatedState(onAskDetective)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ReplayEffect.AskDetective -> askDetective?.invoke(effect.caseId, effect.witnessId)
            }
        }
    }
    ReplayScreen(
        uiState = uiState,
        onUiEvent = { event ->
            // Back also reaches the ViewModel first, so Replay's `replay.viewed` is logged as it closes.
            viewModel.onUiEvent(event)
            if (event == ReplayUiEvent.Back) onBack()
        },
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
        showAskDetective = onAskDetective != null,
    )
}

/**
 * Pure overload for `@Preview`, store screenshots and headless UI tests: the North Star pushed scaffold (`←` · title ·
 * tonal `Ask Explainer AI`) over the trace. Compact stacks the lanes, timeline, Root Cause, Variables and source in one
 * scrolling column; Medium and Expanded put the source beside the inspector and dock the timeline across the bottom.
 * The keyboard map scrubs, steps, plays, jumps to the mismatch and toggles the Root Cause.
 */
@Composable
fun ReplayScreen(
    uiState: ReplayUiState,
    onUiEvent: (ReplayUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
    showAskDetective: Boolean = true,
) {
    val trace = uiState.trace
    val title = uiState.title.ifEmpty { stringResource(Res.string.replay_title) }
    val backLabel = stringResource(Res.string.solve_back)
    if (trace == null) {
        StudioPushedScaffold(title = title, onBack = { onUiEvent(ReplayUiEvent.Back) }, backLabel = backLabel, windowClass = windowClass, modifier = modifier, guidePage = GuidePage.Trace) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    uiState.error ?: stringResource(Res.string.replay_loading),
                    style = CounterproofTypography.uiBody,
                    color = if (uiState.error != null) CounterproofColors.error else CounterproofColors.textSecondary,
                )
            }
        }
        return
    }
    val state by rememberUpdatedState(uiState)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val onAction: (TraceAction) -> Unit = { onUiEvent(ReplayUiEvent.of(it)) }
    val compact = windowClass == AppWindowClass.Compact

    StudioPushedScaffold(
        title = title,
        onBack = { onUiEvent(ReplayUiEvent.Back) },
        backLabel = backLabel,
        windowClass = windowClass,
        guidePage = GuidePage.Trace,
        modifier = modifier
            .focusRequester(focus)
            .focusable()
            .benchKeyMap { key -> handleKey(key, state, onUiEvent) },
        trailing = {
            if (showAskDetective && uiState.canAskDetective) {
                TonalPillButton(
                    stringResource(Res.string.replay_ask_detective),
                    { onUiEvent(ReplayUiEvent.AskDetective) },
                    Modifier.testTag(ReplayTags.ASK_DETECTIVE),
                    height = if (compact) 36.dp else 40.dp,
                )
            }
        },
    ) {
        // The trace tracks carry the same `Buggy Code` / `Expected` names as the switcher.
        val names = uiState.lanes.associate { it.index to laneDisplayName(it) }
        val laneLabel: (TraceLaneUi) -> String = { names[it.index] ?: it.label }
        when (windowClass) {
            AppWindowClass.Compact -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ReplayHeader(uiState)
                TraceInspector(trace, onAction, laneLabel = laneLabel)
                LaneChips(uiState, onUiEvent)
                ReplaySource(uiState, onUiEvent, Modifier.fillMaxWidth().height(320.dp))
            }

            AppWindowClass.Medium, AppWindowClass.Expanded -> Column(
                Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(top = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ReplayHeader(uiState)
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(0.42f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LaneChips(uiState, onUiEvent)
                        ReplaySource(uiState, onUiEvent, Modifier.weight(1f).fillMaxWidth())
                    }
                    Column(Modifier.weight(0.58f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        TraceInspector(trace, onAction, showTimeline = false, laneLabel = laneLabel)
                    }
                }
                // The inspector's Slice overlay already offers `Root Cause`; the docked timeline does not repeat it.
                TraceTimelineFor(trace, onAction, Modifier.dividerTop().padding(top = 8.dp, bottom = 8.dp).tourAnchor(TourAnchorId.ReplayTimeline), showSliceToggle = false)
            }
        }
    }
}

private fun handleKey(key: BenchKeyAction, state: ReplayUiState, onUiEvent: (ReplayUiEvent) -> Unit): Boolean {
    val trace = state.trace ?: return false
    val event = when (key) {
        is BenchKeyAction.ToggleLane -> if (state.lanes.any { it.index == key.lane }) ReplayUiEvent.SelectLane(key.lane) else null
        else -> traceActionFor(key, trace)?.let { ReplayUiEvent.of(it) }
    } ?: return false
    onUiEvent(event)
    return true
}

@Composable
private fun ReplayHeader(state: ReplayUiState) {
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "Replay header" },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val witness = stringResource(Res.string.replay_witness, state.witnessText) + if (state.minimal) " · " + stringResource(Res.string.replay_witness_minimal) else ""
        Text(witness, style = CounterproofTypography.codeBodyDesktop, color = CounterproofColors.textPrimary, maxLines = 1)
        val detail = listOfNotNull(state.splitText, state.trace?.split?.flag).joinToString(" · ")
        if (detail.isNotEmpty()) Text(ProofText.clean(detail), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 2)
        if (state.statement.isNotEmpty()) Text(state.statement, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 2)
    }
}

/** The `Buggy Code` / `Expected` switcher in the Solve screen's tonal dot-pill style (never a warm-white pill). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LaneChips(state: ReplayUiState, onUiEvent: (ReplayUiEvent) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.lanes.forEach { lane ->
            ImplementationPill(
                text = laneDisplayName(lane),
                selected = lane.index == state.selectedLane,
                hidden = lane.isHidden,
                struck = lane.struck,
                onClick = { onUiEvent(ReplayUiEvent.SelectLane(lane.index)) },
            )
        }
    }
}

@Composable
private fun ReplaySource(state: ReplayUiState, onUiEvent: (ReplayUiEvent) -> Unit, modifier: Modifier) {
    val trace = state.trace ?: return
    val selected = state.selectedLane
    val lane = state.lanes.firstOrNull { it.index == selected } ?: return
    val slice = trace.slice
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(CounterproofColors.bgSurface)) {
        SourcePane(
            lane = lane,
            highlightLine = null,
            playheadLine = trace.playheadLine(selected),
            lineCounts = trace.lane(selected)?.lineCounts.orEmpty(),
            sliceLines = if (slice != null && slice.enabled && slice.lane == selected) slice.lines else null,
            hoveredVar = trace.hover?.name,
            onHoverVar = { onUiEvent(ReplayUiEvent.HoverVar(it)) },
        )
    }
}

@Preview
@Composable
private fun ReplayScreenCompactPreview() {
    CounterproofPreviewTheme {
        ReplayScreen(uiState = ReplayPreviewData.state, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun ReplayScreenLoadingPreview() {
    CounterproofPreviewTheme {
        ReplayScreen(uiState = ReplayPreviewData.loading, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1280, heightDp = 800)
@Composable
private fun ReplayScreenExpandedPreview() {
    CounterproofPreviewTheme {
        ReplayScreen(uiState = ReplayPreviewData.state, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "08-replay")
@Composable
private fun ReplayStoreScreenshot_Tablet_en() {
    CounterproofPreviewTheme {
        ReplayScreen(uiState = ReplayPreviewData.state, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
