package dev.counterproof.app.presentation.screens.debrief

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.debrief_ask_detective
import dev.counterproof.app.generated.resources.debrief_badge_skipped
import dev.counterproof.app.generated.resources.debrief_compare_larger
import dev.counterproof.app.generated.resources.debrief_counterexample_overline
import dev.counterproof.app.generated.resources.debrief_distill
import dev.counterproof.app.generated.resources.debrief_efficiency
import dev.counterproof.app.generated.resources.debrief_elements
import dev.counterproof.app.generated.resources.debrief_grades
import dev.counterproof.app.generated.resources.debrief_headline_found
import dev.counterproof.app.generated.resources.debrief_headline_summary
import dev.counterproof.app.generated.resources.debrief_loading
import dev.counterproof.app.generated.resources.debrief_matches_optimal
import dev.counterproof.app.generated.resources.debrief_minimal
import dev.counterproof.app.generated.resources.debrief_next_case
import dev.counterproof.app.generated.resources.debrief_no_efficiency
import dev.counterproof.app.generated.resources.debrief_open_replay
import dev.counterproof.app.generated.resources.debrief_outcome_budget
import dev.counterproof.app.generated.resources.debrief_outcome_open
import dev.counterproof.app.generated.resources.debrief_probe
import dev.counterproof.app.generated.resources.debrief_probes
import dev.counterproof.app.generated.resources.debrief_race_bot
import dev.counterproof.app.generated.resources.debrief_rating_pill
import dev.counterproof.app.generated.resources.debrief_reducible
import dev.counterproof.app.generated.resources.debrief_reference_witness
import dev.counterproof.app.generated.resources.debrief_resilience_change
import dev.counterproof.app.generated.resources.debrief_ruled_out
import dev.counterproof.app.generated.resources.debrief_rulings
import dev.counterproof.app.generated.resources.debrief_seal
import dev.counterproof.app.generated.resources.debrief_sealing
import dev.counterproof.app.generated.resources.debrief_smaller_than_reference
import dev.counterproof.app.generated.resources.debrief_title
import dev.counterproof.app.generated.resources.debrief_truth_hidden
import dev.counterproof.app.generated.resources.debrief_try_close
import dev.counterproof.app.generated.resources.debrief_unrated
import dev.counterproof.app.generated.resources.rating_provisional
import dev.counterproof.app.generated.resources.rulings_matched_truth
import dev.counterproof.app.generated.resources.rulings_missed_truth
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.generated.resources.solve_bug_found
import dev.counterproof.app.generated.resources.solve_par
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.audio.StudioCue
import dev.counterproof.app.presentation.components.bench.gradeLabel
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.rulings.optionName
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.navigation.AgentRunScreenRoute
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.BoutScreenRoute
import dev.counterproof.app.presentation.navigation.CapsuleScreenRoute
import dev.counterproof.app.presentation.navigation.DistillScreenRoute
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.navigation.LocalNavigator
import dev.counterproof.app.presentation.navigation.ReplayScreenRoute
import dev.counterproof.app.presentation.navigation.rememberInspectorRouter
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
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
    val sound = LocalStudioSound.current
    LaunchedEffect(viewModel, sound) {
        viewModel.uiState.collect { s ->
            val before = s.ratingBefore
            val after = s.ratingAfter
            if (!s.loading && s.finished && s.sessionId.isNotEmpty() && before != null && after != null) {
                sound.playOnce("seal:${s.sessionId}", StudioCue.proofSeal(after.rating - before.rating))
            }
        }
    }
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

/** Pure overload for `@Preview`, store screenshots and headless UI tests: `←` Results over [DebriefContent]. */
@Composable
fun DebriefScreen(
    uiState: DebriefUiState,
    onUiEvent: (DebriefUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    StudioPushedScaffold(
        title = stringResource(Res.string.debrief_title),
        onBack = { onUiEvent(DebriefUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
        guidePage = GuidePage.Results,
    ) {
        val compact = windowClass == AppWindowClass.Compact
        DebriefContent(
            uiState,
            onUiEvent,
            windowClass,
            Modifier.fillMaxSize().padding(horizontal = if (compact) 16.dp else 28.dp, vertical = if (compact) 12.dp else 20.dp),
        )
    }
}

/**
 * Results (North Star Frame 10): the `✓ Bug Found` badge and puzzle title, a celebratory serif headline, borderless
 * stat pills (efficiency, rating change with its delta, par), the minimal counterexample card, the Votes and Tries
 * breakdowns, and one warm-white `Next Puzzle` above a grid of tonal actions (only the ones this session earned).
 * Compact (and the narrow sheet) is one scrolling column; Medium and Expanded put the breakdowns beside the summary.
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
            Text(
                uiState.error ?: stringResource(Res.string.debrief_loading),
                style = CounterproofTypography.uiBody,
                color = if (uiState.error != null) CounterproofColors.error else CounterproofColors.textSecondary,
            )
        }
        return
    }
    when (windowClass) {
        // The scroll content ends above the navigation bar (zero where a host already consumed it: the pushed
        // scaffold, the Bench's Inspector), so the phone sheet's last action never sits under it.
        AppWindowClass.Compact -> Column(
            modifier.verticalScroll(rememberScrollState()).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Summary(uiState, headlineSize = 26)
            Votes(uiState)
            Tries(uiState)
            Actions(uiState, onUiEvent)
        }

        // A balanced, centred container: widescreen monitors never leave a giant empty quadrant beside the results.
        AppWindowClass.Medium, AppWindowClass.Expanded -> Box(modifier, contentAlignment = Alignment.TopCenter) {
            Row(Modifier.widthIn(max = RESULTS_MAX_WIDTH).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Column(Modifier.weight(0.52f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Summary(uiState, headlineSize = 28)
                    Actions(uiState, onUiEvent)
                }
                Column(Modifier.weight(0.48f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Votes(uiState)
                    Tries(uiState)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Summary(state: DebriefUiState, headlineSize: Int) {
    val found = state.finished && state.outcome == SessionOutcome.WITNESS
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            found -> MetaPill("✓ " + stringResource(Res.string.solve_bug_found), fill = CounterproofColors.solvedTint, ink = CounterproofColors.solved)
            !state.finished -> MetaPill(stringResource(Res.string.debrief_outcome_open))
            state.outcome == SessionOutcome.BUDGET -> MetaPill(stringResource(Res.string.debrief_outcome_budget))
            else -> MetaPill(stringResource(Res.string.debrief_badge_skipped))
        }
        Spacer(Modifier.weight(1f))
        Text(state.caseTitle, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Text(
        if (found) stringResource(Res.string.debrief_headline_found, state.totalProbes.coerceAtLeast(state.attempts.size)) else stringResource(Res.string.debrief_headline_summary),
        style = CounterproofTypography.displayHero.copy(fontSize = headlineSize.sp, lineHeight = (headlineSize + 4).sp),
        color = CounterproofColors.textPrimary,
    )
    Column(Modifier.fillMaxWidth().tourAnchor(TourAnchorId.DebriefRating), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        RatingCallout(state)
        StatPills(state)
    }
    CounterexampleCard(state)
    if (state.resilienceBefore != null && state.resilienceAfter != null) {
        Text(
            stringResource(Res.string.debrief_resilience_change, state.resilienceBefore, state.resilienceAfter),
            style = CounterproofTypography.uiCaption,
            color = CounterproofColors.textMuted,
        )
    }
}

/**
 * The rating change as a prominent callout strip right under the headline: an inset accent bar, `Rating 1500 → 1562`
 * in the card title face, `Provisional` when it is, and the delta large on the right (`+62` emerald, `−18` coral) on a
 * matching soft tint. Without a rating change it says so quietly.
 */
@Composable
private fun RatingCallout(state: DebriefUiState) {
    val before = state.ratingBefore
    val after = state.ratingAfter
    Box(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "Rating change" }) {
        if (before == null || after == null) {
            Text(stringResource(Res.string.debrief_unrated), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
            return@Box
        }
        val delta = state.rigorDelta ?: 0
        val up = delta >= 0
        val accent = if (up) CounterproofColors.solved else CounterproofColors.closenessHot
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(14.dp))
                .background(if (up) CounterproofColors.solvedTint else CounterproofColors.errorTint)
                .padding(start = 12.dp, end = 18.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(accent))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.debrief_rating_pill, before.rating, after.rating), style = CounterproofTypography.titleCard, color = CounterproofColors.textPrimary, maxLines = 1)
                if (after.provisional) {
                    MetaPill(stringResource(Res.string.rating_provisional), fill = CounterproofColors.warningTint, ink = CounterproofColors.warning, height = 22.dp)
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                if (up) "+$delta" else "−${-delta}",
                style = CounterproofTypography.titleCard.copy(fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1,
            )
        }
    }
}

/** `95% efficiency` · `Par 6 tries`, borderless on `bgElevated` (the rating change has its own callout above). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatPills(state: DebriefUiState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val efficiency = state.efficiency
        Box(Modifier.semantics(mergeDescendants = true) { contentDescription = "Efficiency" }) {
            if (efficiency != null) {
                MetaPill(stringResource(Res.string.debrief_efficiency, efficiency), ink = CounterproofColors.textPrimary, height = 32.dp)
            } else {
                Text(stringResource(Res.string.debrief_no_efficiency), style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
            }
        }
        if (state.parProbes > 0) MetaPill(stringResource(Res.string.solve_par, state.parProbes), ink = CounterproofColors.textPrimary, height = 32.dp)
    }
    if (state.efficiency != null && state.totalProbes > 0) {
        Text(
            stringResource(Res.string.debrief_probes, state.validProbes, state.totalProbes, state.parProbes),
            style = CounterproofTypography.uiCaption,
            color = CounterproofColors.textMuted,
        )
    }
}

/** The inset `bgRail` card: `MINIMAL COUNTEREXAMPLE`, the mint comparison badge and the literal in JetBrains Mono. */
@Composable
private fun CounterexampleCard(state: DebriefUiState) {
    val mine = state.yourWitness ?: return
    Column(
        Modifier
            .fillMaxWidth()
            .tourAnchor(TourAnchorId.DebriefWitness)
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.bgRail)
            .semantics(mergeDescendants = true) { contentDescription = "Counterexample" }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Overline(stringResource(Res.string.debrief_counterexample_overline), Modifier.weight(1f))
            when (state.witnessComparison) {
                WitnessComparison.Equal -> Text(stringResource(Res.string.debrief_matches_optimal), style = CounterproofTypography.uiLabel.copy(fontSize = 12.sp), color = CounterproofColors.solved)
                WitnessComparison.Smaller -> Text(stringResource(Res.string.debrief_smaller_than_reference), style = CounterproofTypography.uiLabel.copy(fontSize = 12.sp), color = CounterproofColors.solved)
                WitnessComparison.Larger -> Text(stringResource(Res.string.debrief_compare_larger), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
                null -> Unit
            }
        }
        Text(mine, style = CounterproofTypography.codeBodyDesktop, color = CounterproofColors.textPrimary)
        val minimal = if (state.yourWitnessMinimal) " · " + stringResource(Res.string.debrief_minimal) else ""
        Text(
            stringResource(Res.string.debrief_elements, state.yourWitnessElements ?: 0) + minimal,
            style = CounterproofTypography.uiCaption,
            color = CounterproofColors.textMuted,
        )
        state.referenceWitness?.takeIf { state.witnessComparison == WitnessComparison.Larger }?.let { ref ->
            Text(stringResource(Res.string.debrief_reference_witness, ref), style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary)
        }
    }
}

/** Every committed try: `Try N`, its plain-English grade, the input and how close it came. */
@Composable
private fun Tries(state: DebriefUiState) {
    if (state.attempts.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Overline(stringResource(Res.string.debrief_grades))
        state.attempts.forEach { a ->
            val grade = gradeLabel(a.grade)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CounterproofColors.bgSurface)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Try ${a.ordinal}"
                        stateDescription = grade
                    },
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.debrief_probe, a.ordinal), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(a.probeText, style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val details = buildList {
                        add(stringResource(Res.string.debrief_try_close, (a.proximity * 100).roundToInt()))
                        a.reducibleBy?.let { add(stringResource(Res.string.debrief_reducible, "${(it * 100).roundToInt()}%")) }
                    }
                    Text(details.joinToString(" · "), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
                }
                GradePill(a.grade, grade)
            }
        }
    }
}

@Composable
private fun GradePill(grade: AttemptGrade?, label: String) {
    when {
        grade?.isWitness == true -> MetaPill(label, fill = CounterproofColors.solvedTint, ink = CounterproofColors.solved)
        grade == AttemptGrade.NearMiss -> MetaPill(label, fill = CounterproofColors.warningTint, ink = CounterproofColors.warning)
        grade == AttemptGrade.OutOfContract -> MetaPill(label, fill = CounterproofColors.errorTint, ink = CounterproofColors.error)
        else -> MetaPill(label)
    }
}

/**
 * Compare & Vote sessions: each vote with its representative input, the decision, any Auto-Check flag and, once the
 * puzzle is solved and only for puzzles with an answer key, whether it matched.
 */
@Composable
private fun Votes(state: DebriefUiState) {
    if (state.rulings.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Overline(stringResource(Res.string.debrief_rulings, state.rulings.size))
        state.rulings.forEachIndexed { i, r ->
            val truth = r.matchedTruth?.let { stringResource(if (it) Res.string.rulings_matched_truth else Res.string.rulings_missed_truth) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CounterproofColors.bgSurface)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Vote ${i + 1}"
                        stateDescription = listOfNotNull(r.decision, truth).joinToString(" · ")
                    },
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(r.representative, style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary, maxLines = 2)
                val ruledOut = if (r.struckLanes.isEmpty()) {
                    ""
                } else {
                    " · " + stringResource(Res.string.debrief_ruled_out, r.struckLanes.map { optionName(it) }.joinToString(", "))
                }
                Text(r.decision + ruledOut, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary, maxLines = 2)
                r.guardTexts.forEach { Text("⚠ $it", style = CounterproofTypography.uiCaption, color = CounterproofColors.warning, maxLines = 2) }
                truth?.let { Text(it, style = CounterproofTypography.uiCaption, color = if (r.matchedTruth == true) CounterproofColors.solved else CounterproofColors.error, maxLines = 1) }
            }
        }
        if (!state.caseClosed) Text(stringResource(Res.string.debrief_truth_hidden), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
    }
}

/** One warm-white `Next Puzzle`, then the earned tonal actions two per row. */
@Composable
private fun Actions(state: DebriefUiState, onUiEvent: (DebriefUiEvent) -> Unit) {
    // One anchored column, spaced like the parent column it used to emit into.
    Column(Modifier.fillMaxWidth().tourAnchor(TourAnchorId.DebriefActions), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        state.message?.let { Text(it, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary) }
        PrimaryPillButton(
            text = stringResource(Res.string.debrief_next_case),
            onClick = { onUiEvent(DebriefUiEvent.NextCase) },
            enabled = state.caseId != null,
            modifier = Modifier.fillMaxWidth(),
        )
        // `Open Trace` leads the secondary actions with the accent ring: it is the natural next look after a find.
        val actions = buildList<Pair<String, DebriefUiEvent>> {
            if (state.canReplay) add(stringResource(Res.string.debrief_open_replay) to DebriefUiEvent.OpenReplay)
            if (state.canAskDetective) add(stringResource(Res.string.debrief_ask_detective) to DebriefUiEvent.AskDetective)
            if (state.witnessId != null) add(stringResource(if (state.sealing) Res.string.debrief_sealing else Res.string.debrief_seal) to DebriefUiEvent.Seal)
            if (state.canBout) add(stringResource(Res.string.debrief_race_bot) to DebriefUiEvent.StartBout)
            if (state.isArbitrate || state.canDistill) add(stringResource(Res.string.debrief_distill) to DebriefUiEvent.Distill)
        }
        actions.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, event) ->
                    TonalPillButton(
                        text = label,
                        onClick = { onUiEvent(event) },
                        modifier = Modifier.weight(1f),
                        enabled = event != DebriefUiEvent.Seal || state.canSeal,
                        selectionRing = event == DebriefUiEvent.OpenReplay,
                        height = 40.dp,
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Results never stretch wider than this on Desktop (centred). */
private val RESULTS_MAX_WIDTH = 1040.dp

@Preview
@Composable
private fun DebriefScreenCompactPreview() {
    CounterproofPreviewTheme {
        DebriefScreen(uiState = DebriefPreviewData.concluded, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun DebriefScreenAbandonedPreview() {
    CounterproofPreviewTheme {
        DebriefScreen(uiState = DebriefPreviewData.abandoned, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1376, heightDp = 900)
@Composable
private fun DebriefScreenExpandedPreview() {
    CounterproofPreviewTheme {
        DebriefScreen(uiState = DebriefPreviewData.concluded, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "04-debrief")
@Composable
private fun DebriefStoreScreenshot_Phone_en() {
    CounterproofPreviewTheme {
        DebriefScreen(uiState = DebriefPreviewData.concluded, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "04-debrief")
@Composable
private fun DebriefStoreScreenshot_Tablet_en() {
    CounterproofPreviewTheme {
        DebriefScreen(uiState = DebriefPreviewData.concluded, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
