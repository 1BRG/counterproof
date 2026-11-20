package dev.counterproof.app.presentation.screens.debrief

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.debrief_ask_detective
import dev.counterproof.app.generated.resources.debrief_bout
import dev.counterproof.app.generated.resources.debrief_bout_vs
import dev.counterproof.app.generated.resources.debrief_compare_equal
import dev.counterproof.app.generated.resources.debrief_compare_larger
import dev.counterproof.app.generated.resources.debrief_compare_smaller
import dev.counterproof.app.generated.resources.debrief_distill
import dev.counterproof.app.generated.resources.debrief_efficiency
import dev.counterproof.app.generated.resources.debrief_elements
import dev.counterproof.app.generated.resources.debrief_grades
import dev.counterproof.app.generated.resources.debrief_loading
import dev.counterproof.app.generated.resources.debrief_minimal
import dev.counterproof.app.generated.resources.debrief_next_case
import dev.counterproof.app.generated.resources.debrief_no_efficiency
import dev.counterproof.app.generated.resources.debrief_open_replay
import dev.counterproof.app.generated.resources.debrief_outcome_abandoned
import dev.counterproof.app.generated.resources.debrief_outcome_budget
import dev.counterproof.app.generated.resources.debrief_outcome_open
import dev.counterproof.app.generated.resources.debrief_outcome_witness
import dev.counterproof.app.generated.resources.debrief_probe
import dev.counterproof.app.generated.resources.debrief_probes
import dev.counterproof.app.generated.resources.debrief_reducible
import dev.counterproof.app.generated.resources.debrief_reference_witness
import dev.counterproof.app.generated.resources.debrief_resilience_change
import dev.counterproof.app.generated.resources.debrief_rigor_change
import dev.counterproof.app.generated.resources.debrief_rigor_delta
import dev.counterproof.app.generated.resources.debrief_rulings
import dev.counterproof.app.generated.resources.debrief_seal
import dev.counterproof.app.generated.resources.debrief_sealing
import dev.counterproof.app.generated.resources.debrief_title
import dev.counterproof.app.generated.resources.debrief_truth_hidden
import dev.counterproof.app.generated.resources.debrief_unrated
import dev.counterproof.app.generated.resources.debrief_your_witness
import dev.counterproof.app.generated.resources.rulings_matched_truth
import dev.counterproof.app.generated.resources.rulings_missed_truth
import dev.counterproof.app.presentation.components.bench.GradeChip
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.navigation.AgentRunScreenRoute
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.BoutScreenRoute
import dev.counterproof.app.presentation.navigation.CapsuleScreenRoute
import dev.counterproof.app.presentation.navigation.DistillScreenRoute
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.navigation.LocalNavigator
import dev.counterproof.app.presentation.navigation.ReplayScreenRoute
import dev.counterproof.app.presentation.navigation.rememberInspectorRouter
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** The pushed Debrief route (from the Ledger, or on Medium): toolbar with Back over [DebriefContent]. */
@Composable
fun DebriefScreen(
    viewModel: DebriefViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val router = rememberInspectorRouter()
    val onUiEvent = rememberDebriefShell(viewModel, onBack = onBack, onShowBench = { router.showBench() })
    DebriefScreen(uiState = uiState, onUiEvent = onUiEvent, windowClass = LocalAppWindowClass.current, modifier = modifier.fillMaxSize())
}

/**
 * The Debrief without a toolbar: the Compact Bench's modal sheet and the Expanded Bench's Inspector tab. [onClose]
 * dismisses the sheet before Replay or Capsule opens, and after Next case.
 */
@Composable
fun DebriefPanel(
    viewModel: DebriefViewModel,
    onClose: () -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onUiEvent = rememberDebriefShell(viewModel, onBack = onClose, onShowBench = onClose, beforeNavigate = onClose)
    DebriefContent(uiState, onUiEvent, windowClass, modifier)
}

/**
 * The shell around a [DebriefViewModel]: Back goes to [onBack]; Replay and Capsule open through the
 * [InspectorRouter][dev.counterproof.app.presentation.navigation.InspectorRouter] (the Inspector on Expanded, a pushed
 * route otherwise) after [beforeNavigate]; Next case calls [onShowBench].
 */
@Composable
internal fun rememberDebriefShell(
    viewModel: DebriefViewModel,
    onBack: () -> Unit,
    onShowBench: () -> Unit,
    beforeNavigate: () -> Unit = {},
): (DebriefUiEvent) -> Unit {
    val router = rememberInspectorRouter()
    val navigator = LocalNavigator.current
    val back by rememberUpdatedState(onBack)
    val showBench by rememberUpdatedState(onShowBench)
    val leave by rememberUpdatedState(beforeNavigate)
    LaunchedEffect(viewModel, router) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is DebriefEffect.OpenReplay -> {
                    leave()
                    router.open(ReplayScreenRoute(effect.witnessId))
                }

                is DebriefEffect.OpenCapsule -> {
                    leave()
                    router.open(CapsuleScreenRoute(effect.capsuleId))
                }

                // Distill is always pushed.
                is DebriefEffect.OpenDistill -> {
                    leave()
                    navigator.navigate(DistillScreenRoute(effect.caseId))
                }

                // A Bout is always pushed.
                is DebriefEffect.OpenBout -> {
                    leave()
                    navigator.navigate(BoutScreenRoute(effect.caseId, effect.proberId))
                }

                // The Detective's run is always pushed.
                is DebriefEffect.OpenDetective -> {
                    leave()
                    navigator.navigate(
                        AgentRunScreenRoute(runId = "", caseId = effect.caseId, witnessId = effect.witnessId, agentKind = AgentKind.DETECTIVE.id),
                    )
                }

                DebriefEffect.ShowBench -> showBench()
            }
        }
    }
    return { event -> if (event == DebriefUiEvent.Back) back() else viewModel.onUiEvent(event) }
}

/** Pure overload for `@Preview`, store screenshots and headless UI tests. */
@Composable
fun DebriefScreen(
    uiState: DebriefUiState,
    onUiEvent: (DebriefUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = uiState.caseTitle.ifEmpty { stringResource(Res.string.debrief_title) },
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(DebriefUiEvent.Back) },
    ) {
        DebriefContent(uiState, onUiEvent, windowClass, Modifier.fillMaxSize().padding(horizontal = 12.dp))
    }
}

/**
 * The Debrief body: outcome, Rigor change and band, Efficiency, witnesses against the reference, Resilience, the
 * grade of every probe and the actions. Compact (and the narrow Inspector) is one scrolling column; Medium and
 * Expanded put the summary beside the grades.
 */
@Composable
fun DebriefContent(
    uiState: DebriefUiState,
    onUiEvent: (DebriefUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    if (uiState.loading || uiState.error != null) {
        Box(modifier.padding(vertical = 12.dp)) {
            MonoText(uiState.error ?: stringResource(Res.string.debrief_loading), style = MonoType.caption)
        }
        return
    }
    when (windowClass) {
        AppWindowClass.Compact -> Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Summary(uiState)
            Rulings(uiState)
            Grades(uiState)
            Actions(uiState, onUiEvent)
        }

        AppWindowClass.Medium, AppWindowClass.Expanded -> Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(0.45f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Summary(uiState)
                Actions(uiState, onUiEvent)
            }
            Column(Modifier.weight(0.55f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Rulings(uiState)
                Grades(uiState)
            }
        }
    }
}

@Composable
private fun ColumnScope.Summary(state: DebriefUiState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(state.caseTitle, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 2, overflow = TextOverflow.Ellipsis)
        val claim = state.claim?.name?.lowercase()?.replaceFirstChar { it.uppercase() }
        val outcome = stringResource(
            when {
                !state.finished -> Res.string.debrief_outcome_open
                state.outcome == SessionOutcome.WITNESS -> Res.string.debrief_outcome_witness
                state.outcome == SessionOutcome.BUDGET -> Res.string.debrief_outcome_budget
                else -> Res.string.debrief_outcome_abandoned
            },
        )
        MonoText(listOfNotNull(claim, state.family.ifEmpty { null }, outcome).joinToString(" · "), style = MonoType.caption, maxLines = 1)
    }
    RigorBlock(state)
    EfficiencyBlock(state)
    WitnessBlock(state)
    if (state.resilienceBefore != null && state.resilienceAfter != null) {
        MonoText(stringResource(Res.string.debrief_resilience_change, state.resilienceBefore, state.resilienceAfter), style = MonoType.caption)
    }
}

@Composable
private fun RigorBlock(state: DebriefUiState) {
    val before = state.ratingBefore
    val after = state.ratingAfter
    Card(Modifier.semantics(mergeDescendants = true) { contentDescription = "Rigor change" }) {
        if (before != null && after != null) {
            Text(stringResource(Res.string.debrief_rigor_change, before.text, after.text), style = MonoType.value.copy(color = BenchTokens.TextPrimary))
            val delta = state.rigorDelta ?: 0
            val sign = if (delta >= 0) "+$delta" else "$delta"
            MonoText(stringResource(Res.string.debrief_rigor_delta, sign, after.band), style = MonoType.caption)
        } else {
            MonoText(stringResource(Res.string.debrief_unrated), style = MonoType.caption)
        }
    }
}

@Composable
private fun EfficiencyBlock(state: DebriefUiState) {
    Card(Modifier.semantics(mergeDescendants = true) { contentDescription = "Efficiency" }) {
        val efficiency = state.efficiency
        if (efficiency != null) {
            Text(stringResource(Res.string.debrief_efficiency, efficiency), style = MonoType.value.copy(color = BenchTokens.TextPrimary))
            MonoText(stringResource(Res.string.debrief_probes, state.validProbes, state.totalProbes, state.parProbes), style = MonoType.caption)
        } else {
            MonoText(stringResource(Res.string.debrief_no_efficiency), style = MonoType.caption)
        }
    }
}

@Composable
private fun WitnessBlock(state: DebriefUiState) {
    val mine = state.yourWitness ?: return
    Card(Modifier.semantics(mergeDescendants = true) { contentDescription = "Witnesses" }) {
        val minimal = if (state.yourWitnessMinimal) " · " + stringResource(Res.string.debrief_minimal) else ""
        MonoText(
            stringResource(Res.string.debrief_your_witness, mine) + " · " + stringResource(Res.string.debrief_elements, state.yourWitnessElements ?: 0) + minimal,
            style = MonoType.value.copy(color = BenchTokens.TextPrimary),
            maxLines = 2,
        )
        state.referenceWitness?.let { ref ->
            MonoText(
                stringResource(Res.string.debrief_reference_witness, ref) + " · " + stringResource(Res.string.debrief_elements, state.referenceElements ?: 0),
                style = MonoType.caption,
                maxLines = 2,
            )
        }
        state.witnessComparison?.let { c ->
            MonoText(
                stringResource(
                    when (c) {
                        WitnessComparison.Smaller -> Res.string.debrief_compare_smaller
                        WitnessComparison.Equal -> Res.string.debrief_compare_equal
                        WitnessComparison.Larger -> Res.string.debrief_compare_larger
                    },
                ),
                style = MonoType.caption,
            )
        }
    }
}

@Composable
private fun Grades(state: DebriefUiState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MonoText(stringResource(Res.string.debrief_grades), style = MonoType.caption)
        state.attempts.forEach { a ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(BenchTokens.SurfaceRaised, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Probe ${a.ordinal}"
                        stateDescription = a.grade?.name ?: "ungraded"
                    },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoText(stringResource(Res.string.debrief_probe, a.ordinal), style = MonoType.caption, maxLines = 1)
                GradeChip(a.grade)
                Column(Modifier.weight(1f)) {
                    MonoText(a.probeText, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1)
                    val details = buildList {
                        add("${(a.proximity * 100).roundToInt()}%")
                        a.reducibleBy?.let { add(reducibleText(it)) }
                    }
                    MonoText(details.joinToString(" · "), style = MonoType.caption, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Arbitrate sessions: each ruling with its representative, the vote, any guard flag and, once the case is closed and
 * only for cases with stored truth, whether it matched.
 */
@Composable
private fun Rulings(state: DebriefUiState) {
    if (state.rulings.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MonoText(stringResource(Res.string.debrief_rulings, state.rulings.size), style = MonoType.caption)
        state.rulings.forEachIndexed { i, r ->
            val truth = r.matchedTruth?.let { stringResource(if (it) Res.string.rulings_matched_truth else Res.string.rulings_missed_truth) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(BenchTokens.SurfaceRaised, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Ruling ${i + 1}"
                        stateDescription = listOfNotNull(r.decision, truth).joinToString(" · ")
                    },
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                MonoText(r.representative, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 2)
                MonoText(r.partition + " · " + r.decision + (if (r.struckLanes.isNotEmpty()) " · struck " + r.struckLanes.joinToString(", ") { "L$it" } else ""), style = MonoType.caption, maxLines = 2)
                r.guardTexts.forEach { MonoText("⚠ $it", style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 1) }
                truth?.let { MonoText(it, style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 1) }
            }
        }
        if (!state.caseClosed) MonoText(stringResource(Res.string.debrief_truth_hidden), style = MonoType.caption, maxLines = 2)
    }
}

@Composable
private fun reducibleText(fraction: Float): String = stringResource(Res.string.debrief_reducible, "${(fraction * 100).roundToInt()}%")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(state: DebriefUiState, onUiEvent: (DebriefUiEvent) -> Unit) {
    val touch = Modifier.heightIn(min = BenchTokens.MinTouch)
    state.message?.let { MonoText(it, style = MonoType.caption.copy(color = BenchTokens.TextPrimary)) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            onClick = { onUiEvent(DebriefUiEvent.Seal) },
            enabled = state.canSeal,
            modifier = touch,
            colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
        ) {
            Text(stringResource(if (state.sealing) Res.string.debrief_sealing else Res.string.debrief_seal), style = MonoType.value, color = BenchTokens.Surface)
        }
        OutlinedButton(onClick = { onUiEvent(DebriefUiEvent.OpenReplay) }, enabled = state.canReplay, modifier = touch) {
            Text(stringResource(Res.string.debrief_open_replay), style = MonoType.value, color = BenchTokens.TextPrimary)
        }
        OutlinedButton(onClick = { onUiEvent(DebriefUiEvent.NextCase) }, enabled = state.caseId != null, modifier = touch) {
            Text(stringResource(Res.string.debrief_next_case), style = MonoType.value, color = BenchTokens.TextPrimary)
        }
        OutlinedButton(onClick = { onUiEvent(DebriefUiEvent.Distill) }, enabled = state.canDistill, modifier = touch) {
            Text(stringResource(Res.string.debrief_distill), style = MonoType.value, color = BenchTokens.TextPrimary)
        }
        OutlinedButton(onClick = { onUiEvent(DebriefUiEvent.StartBout) }, enabled = state.canBout, modifier = touch) {
            val label = state.boutOpponentName?.let { stringResource(Res.string.debrief_bout_vs, it) } ?: stringResource(Res.string.debrief_bout)
            Text(label, style = MonoType.value, color = if (state.canBout) BenchTokens.TextPrimary else BenchTokens.TextMuted)
        }
        OutlinedButton(onClick = { onUiEvent(DebriefUiEvent.AskDetective) }, enabled = state.canAskDetective, modifier = touch) {
            Text(
                stringResource(Res.string.debrief_ask_detective),
                style = MonoType.value,
                color = if (state.canAskDetective) BenchTokens.TextPrimary else BenchTokens.TextMuted,
            )
        }
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

@Preview
@Composable
private fun DebriefScreenCompactPreview() {
    AppTheme(isDarkMode = true) {
        DebriefScreen(uiState = DebriefPreviewData.concluded, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun DebriefScreenAbandonedPreview() {
    AppTheme(isDarkMode = true) {
        DebriefScreen(uiState = DebriefPreviewData.abandoned, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "04-debrief")
@Composable
private fun DebriefStoreScreenshot_Phone_en() {
    AppTheme(isDarkMode = true) {
        DebriefScreen(uiState = DebriefPreviewData.concluded, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "04-debrief")
@Composable
private fun DebriefStoreScreenshot_Tablet_en() {
    AppTheme(isDarkMode = true) {
        DebriefScreen(uiState = DebriefPreviewData.concluded, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
