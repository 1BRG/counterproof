package dev.counterproof.app.presentation.screens.tunnel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.bots.SaboteurPhase
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.mode_stress
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.generated.resources.solve_save_proof
import dev.counterproof.app.generated.resources.tunnel_autohunt_hint
import dev.counterproof.app.generated.resources.tunnel_badge
import dev.counterproof.app.generated.resources.tunnel_budget
import dev.counterproof.app.generated.resources.tunnel_budget_broken
import dev.counterproof.app.generated.resources.tunnel_budget_legend
import dev.counterproof.app.generated.resources.tunnel_closed
import dev.counterproof.app.generated.resources.tunnel_exceeded_at
import dev.counterproof.app.generated.resources.tunnel_families
import dev.counterproof.app.generated.resources.tunnel_fits
import dev.counterproof.app.generated.resources.tunnel_fitted
import dev.counterproof.app.generated.resources.tunnel_fitted_above
import dev.counterproof.app.generated.resources.tunnel_hit_trap
import dev.counterproof.app.generated.resources.tunnel_hit_trap_limit
import dev.counterproof.app.generated.resources.tunnel_loading
import dev.counterproof.app.generated.resources.tunnel_needs_points
import dev.counterproof.app.generated.resources.tunnel_no_budget
import dev.counterproof.app.generated.resources.tunnel_not_swept
import dev.counterproof.app.generated.resources.tunnel_patterns_hint
import dev.counterproof.app.generated.resources.tunnel_plot_overline
import dev.counterproof.app.generated.resources.tunnel_run_family
import dev.counterproof.app.generated.resources.tunnel_run_sweep
import dev.counterproof.app.generated.resources.tunnel_saboteur
import dev.counterproof.app.generated.resources.tunnel_saboteur_climb
import dev.counterproof.app.generated.resources.tunnel_saboteur_climbed
import dev.counterproof.app.generated.resources.tunnel_saboteur_done
import dev.counterproof.app.generated.resources.tunnel_saboteur_found
import dev.counterproof.app.generated.resources.tunnel_saboteur_leader
import dev.counterproof.app.generated.resources.tunnel_saboteur_none
import dev.counterproof.app.generated.resources.tunnel_saboteur_peak
import dev.counterproof.app.generated.resources.tunnel_saboteur_race
import dev.counterproof.app.generated.resources.tunnel_saboteur_report
import dev.counterproof.app.generated.resources.tunnel_saboteur_status
import dev.counterproof.app.generated.resources.tunnel_saboteur_stopped
import dev.counterproof.app.generated.resources.tunnel_seal_hint
import dev.counterproof.app.generated.resources.tunnel_sealing
import dev.counterproof.app.generated.resources.tunnel_stop
import dev.counterproof.app.generated.resources.tunnel_title
import dev.counterproof.app.generated.resources.tunnel_took_steps
import dev.counterproof.app.generated.resources.tunnel_within_budget
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.AccentCard
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.SpecCard
import dev.counterproof.app.presentation.components.studio.StatusDot
import dev.counterproof.app.presentation.components.studio.StudioPushedScaffold
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.components.tunnel.TunnelHoverReadout
import dev.counterproof.app.presentation.components.tunnel.TunnelSeriesUi
import dev.counterproof.app.presentation.components.tunnel.WindTunnelPlot
import dev.counterproof.app.presentation.components.tunnel.seriesColor
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource

/** The pushed Stress Test route (Compact and Medium): `←` top bar over [TunnelContent]. */
@Composable
fun TunnelScreen(
    viewModel: TunnelViewModel,
    onBack: () -> Unit,
    onOpenCapsule: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onUiEvent = rememberTunnelShell(viewModel, onBack, onOpenCapsule)
    TunnelScreen(uiState = uiState, onUiEvent = onUiEvent, windowClass = LocalAppWindowClass.current, modifier = modifier.fillMaxSize())
}

/**
 * The Tunnel inside the Expanded Bench Inspector: the same content without a toolbar, as one column for the narrow
 * pane. Leaving the screen cancels the sweep in flight, so nothing sweeps unseen.
 */
@Composable
fun TunnelPanel(
    viewModel: TunnelViewModel,
    onOpenCapsule: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onUiEvent = rememberTunnelShell(viewModel, onBack = {}, onOpenCapsule = onOpenCapsule)
    DisposableEffect(viewModel) { onDispose { viewModel.cancelSweep() } }
    TunnelContent(uiState, onUiEvent, AppWindowClass.Compact, modifier.fillMaxSize().padding(24.dp), showSpec = false)
}

/** Back, the capsule effect and the snackbar messages around a [TunnelViewModel]. */
@Composable
private fun rememberTunnelShell(viewModel: TunnelViewModel, onBack: () -> Unit, onOpenCapsule: (String) -> Unit): (TunnelUiEvent) -> Unit {
    val back by rememberUpdatedState(onBack)
    val openCapsule by rememberUpdatedState(onOpenCapsule)
    val message = viewModel.uiState.collectAsStateWithLifecycle().value.message
    val sound = LocalStudioSound.current
    val stopRequested = remember(viewModel) { booleanArrayOf(false) }
    LaunchedEffect(viewModel, sound) {
        var wasRunning = viewModel.uiState.value.running
        viewModel.uiState.collect { s ->
            if (wasRunning && !s.running) {
                if (!stopRequested[0] && s.error == null && s.series.isNotEmpty()) sound.rulingCommit(isSweepComplete = true)
                stopRequested[0] = false
            }
            wasRunning = s.running
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is TunnelEffect.OpenCapsule -> openCapsule(effect.capsuleId)
            }
        }
    }
    LaunchedEffect(message) {
        if (message != null) {
            AppGlobalUiState.showUiMessage(UiMessage.Message(message))
            viewModel.onUiEvent(TunnelUiEvent.MessageShown)
        }
    }
    return { event ->
        when (event) {
            TunnelUiEvent.Back -> back()

            else -> {
                if (event == TunnelUiEvent.StopSweep) stopRequested[0] = true
                viewModel.onUiEvent(event)
            }
        }
    }
}

/** Test tag of the one warm-white CTA in view: `Run Sweep` / `Stop` until a proof can be saved, then `Save Proof`. */
const val TUNNEL_PRIMARY_TAG = "tunnel_primary_cta"

/** Pure overload for `@Preview`, store screenshots and headless UI tests. */
@Composable
fun TunnelScreen(
    uiState: TunnelUiState,
    onUiEvent: (TunnelUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val budget = uiState.budget
    StudioPushedScaffold(
        title = uiState.caseTitle.ifEmpty { stringResource(Res.string.tunnel_title) },
        onBack = { onUiEvent(TunnelUiEvent.Back) },
        backLabel = stringResource(Res.string.solve_back),
        windowClass = windowClass,
        modifier = modifier,
        badge = when {
            uiState.caseTitle.isEmpty() -> null
            budget != null && windowClass != AppWindowClass.Compact -> stringResource(Res.string.tunnel_badge, budget.label)
            else -> stringResource(Res.string.mode_stress)
        },
        guidePage = GuidePage.StressTest,
    ) {
        val pad = if (windowClass == AppWindowClass.Compact) 16.dp else 24.dp
        TunnelContent(uiState, onUiEvent, windowClass, Modifier.weight(1f).fillMaxWidth().padding(horizontal = pad))
    }
}

/**
 * The Stress Test body (blueprint Section 7.1). Compact (and the Desktop side panel): one scrolling column with the
 * spec ([showSpec]), the budget, `INPUT PATTERNS` with `Run Sweep` / `Stop` and `Auto-Hunt`, the log–log chart with its
 * readout, and the budget verdict with `Save Proof`. Medium and Expanded: the spec and chart on the left; patterns, the
 * fit table and the verdict on the right. `Run Sweep` is the warm-white CTA until a proof can be saved, then `Save
 * Proof` takes over.
 */
@Composable
fun TunnelContent(
    uiState: TunnelUiState,
    onUiEvent: (TunnelUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
    showSpec: Boolean = true,
) {
    if (uiState.loading || uiState.error != null) {
        Box(modifier.padding(vertical = 12.dp)) {
            Text(
                uiState.error ?: stringResource(Res.string.tunnel_loading),
                style = CounterproofTypography.uiBody,
                color = CounterproofColors.textSecondary,
                modifier = Modifier.semantics { contentDescription = "Tunnel status" },
            )
        }
        return
    }
    when (windowClass) {
        AppWindowClass.Compact -> Column(
            modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (showSpec && uiState.statement.isNotEmpty()) SpecCard(uiState.statement, compact = true)
            Patterns(uiState, onUiEvent)
            PlotCard(uiState, onUiEvent, plotHeight = 260.dp)
            VerdictCard(uiState, onUiEvent)
            Spacer(Modifier.height(8.dp))
        }

        AppWindowClass.Medium, AppWindowClass.Expanded -> Row(modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(
                Modifier.weight(0.58f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (showSpec && uiState.statement.isNotEmpty()) SpecCard(uiState.statement, compact = false)
                PlotCard(uiState, onUiEvent, plotHeight = 320.dp)
            }
            Column(
                Modifier.weight(0.42f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Patterns(uiState, onUiEvent)
                FitTable(uiState, onUiEvent)
                VerdictCard(uiState, onUiEvent)
            }
        }
    }
}

/**
 * `INPUT PATTERNS`: the budget as plain subtitle copy (never truncated), tier-2 pattern toggles (10 dp rounded
 * rectangles with status dots: coral over budget, mint within, blue while sweeping), then the action row: `Run Sweep` /
 * `Stop` as a full pill trigger (warm-white, or tonal with the accent ring once `Save Proof` owns the primary),
 * `Auto-Hunt` with its caption, and the Auto-Hunt status strip.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Patterns(state: TunnelUiState, onUiEvent: (TunnelUiEvent) -> Unit) {
    Column(Modifier.fillMaxWidth().tourAnchor(TourAnchorId.TunnelFamilies), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Overline(stringResource(Res.string.tunnel_families), modifier = Modifier.weight(1f))
            Text(stringResource(Res.string.tunnel_patterns_hint), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
        }
        BudgetRow(state)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.families.forEach { f ->
                val dot = when {
                    f.running -> CounterproofColors.buggyAccent
                    f.overBudget -> CounterproofColors.closenessHot
                    f.swept -> CounterproofColors.solved
                    else -> null
                }
                Row(
                    Modifier
                        .height(32.dp)
                        .clip(PatternToggleShape)
                        .background(if (f.selected) CounterproofColors.bgHover else CounterproofColors.bgElevated)
                        .border(1.dp, if (f.selected) CounterproofColors.borderSubtle else CounterproofColors.bgElevated, PatternToggleShape)
                        .toggleable(value = f.selected, role = Role.Checkbox, onValueChange = { onUiEvent(TunnelUiEvent.FamilyToggled(f.id)) })
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Family ${f.label}"
                            stateDescription = listOfNotNull(
                                if (f.selected) "selected" else "not selected",
                                "swept".takeIf { f.swept },
                                "over budget".takeIf { f.overBudget },
                                "sweeping".takeIf { f.running },
                            ).joinToString(", ")
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dot != null) {
                        StatusDot(dot)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(f.label, style = CounterproofTypography.uiBody, color = if (f.selected) CounterproofColors.textPrimary else CounterproofColors.textSecondary, maxLines = 1)
                }
            }
        }
        FlowRow(
            Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val runText = stringResource(if (state.running) Res.string.tunnel_stop else Res.string.tunnel_run_sweep)
            val run = { onUiEvent(if (state.running) TunnelUiEvent.StopSweep else TunnelUiEvent.RunSweep) }
            val runEnabled = state.running || state.canRun
            if (state.canSeal) {
                // Save Proof owns the warm-white CTA: Run Sweep stays a clearly accented trigger, never a chip look-alike.
                TonalPillButton(runText, onClick = run, enabled = runEnabled, selectionRing = true, height = 44.dp)
            } else {
                PrimaryPillButton(runText, onClick = run, enabled = runEnabled, height = 44.dp, modifier = Modifier.testTag(TUNNEL_PRIMARY_TAG))
            }
            TonalPillButton(stringResource(Res.string.tunnel_saboteur), onClick = { onUiEvent(TunnelUiEvent.RunSaboteur) }, enabled = state.canRunSaboteur, height = 44.dp)
            Text(stringResource(Res.string.tunnel_autohunt_hint), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
        }
        state.saboteur?.let { AutoHuntStatus(it) }
    }
}

/**
 * The budget (`Budget: 64·n log n steps`) as plain subtitle copy under the header, wrapping at word boundaries instead
 * of truncating, with a coral dot once it broke, and, once solved, a quiet `Puzzle solved` badge.
 */
@Composable
private fun BudgetRow(state: TunnelUiState) {
    val budget = state.budget
    val text = if (budget != null) stringResource(Res.string.tunnel_budget, budget.label) else stringResource(Res.string.tunnel_no_budget)
    val over = state.verdict?.failed == true
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (over) StatusDot(CounterproofColors.closenessHot)
        Text(
            text,
            style = CounterproofTypography.uiBody,
            color = CounterproofColors.textSecondary,
            modifier = Modifier.weight(1f, fill = false).semantics {
                contentDescription = "Tunnel budget"
                stateDescription = text
            },
        )
        if (state.closed) {
            MetaPill(
                stringResource(Res.string.tunnel_closed),
                fill = CounterproofColors.solvedTint,
                ink = CounterproofColors.solved,
                modifier = Modifier.semantics { contentDescription = "Case closed" },
            )
        }
    }
}

/** Tier-2 toggle shape of the input pattern chips (actions stay full pills). */
private val PatternToggleShape = RoundedCornerShape(10.dp)

/** The Auto-Hunt's phase and tries while it runs; what it found (or that the budget held) after. */
@Composable
private fun AutoHuntStatus(s: TunnelSaboteurUi) {
    val phase = when {
        s.running -> stringResource(
            when (s.phase) {
                SaboteurPhase.RACE -> Res.string.tunnel_saboteur_race
                SaboteurPhase.CLIMB -> Res.string.tunnel_saboteur_climb
                SaboteurPhase.REPORT -> Res.string.tunnel_saboteur_report
            },
        )

        s.finished -> stringResource(Res.string.tunnel_saboteur_done)

        else -> stringResource(Res.string.tunnel_saboteur_stopped)
    }
    val lines = buildList {
        add(stringResource(Res.string.tunnel_saboteur_status, phase, s.probesUsed, s.maxProbes))
        val peak = KotlinTestEmitter.formatCount(s.peakFuel)
        val leader = s.leader
        add(if (leader != null) stringResource(Res.string.tunnel_saboteur_leader, leader, peak) else stringResource(Res.string.tunnel_saboteur_peak, peak))
        val n = s.breachAtN
        val fuel = s.breachFuel
        val budget = s.breachBudget
        when {
            n != null && fuel != null && budget != null && s.climbed -> add(stringResource(Res.string.tunnel_saboteur_climbed, KotlinTestEmitter.formatCount(fuel), n, KotlinTestEmitter.formatCount(budget)))
            n != null && fuel != null && budget != null -> add(stringResource(Res.string.tunnel_saboteur_found, n, KotlinTestEmitter.formatCount(fuel), KotlinTestEmitter.formatCount(budget)))
            s.finished -> add(stringResource(Res.string.tunnel_saboteur_none, s.probesUsed))
        }
    }
    val text = lines.joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CounterproofColors.bgSurface)
            .semantics(mergeDescendants = true) {
                contentDescription = "Auto-Hunt status"
                stateDescription = text
                liveRegion = LiveRegionMode.Polite
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        StatusDot(if (s.running) CounterproofColors.solved else CounterproofColors.textMuted, modifier = Modifier.padding(top = 5.dp))
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            lines.forEachIndexed { i, line ->
                Text(
                    line,
                    style = if (i == 0) CounterproofTypography.uiLabel else CounterproofTypography.uiCaption,
                    color = when {
                        i == 2 && s.found -> CounterproofColors.solved
                        i == 0 -> CounterproofColors.textPrimary
                        else -> CounterproofColors.textSecondary
                    },
                    maxLines = 2,
                )
            }
        }
    }
}

/** `STEPS VS INPUT SIZE (LOG–LOG)` with the budget legend, the plot and the hover readout on one matte card. */
@Composable
private fun PlotCard(state: TunnelUiState, onUiEvent: (TunnelUiEvent) -> Unit, plotHeight: Dp) {
    Column(
        Modifier
            .fillMaxWidth()
            .tourAnchor(TourAnchorId.TunnelPlot)
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Overline(stringResource(Res.string.tunnel_plot_overline), modifier = Modifier.weight(1f))
            state.budget?.let { budget ->
                // The budget's only label (the plot no longer writes one over its curves): `╌ Budget 64·n log n`.
                Text("╌ ", style = CounterproofTypography.uiLabel, color = CounterproofColors.closenessHot)
                Text(
                    stringResource(Res.string.tunnel_budget_legend, budget.label),
                    style = CounterproofTypography.uiCaption,
                    color = CounterproofColors.textSecondary,
                    maxLines = 1,
                )
            }
        }
        WindTunnelPlot(
            series = state.series,
            budget = state.budget,
            sizes = state.sizes,
            selectedSeriesKey = state.selectedSeriesKey,
            onHoverPoint = { onUiEvent(TunnelUiEvent.PointHovered(it)) },
            onToggleSeries = { onUiEvent(TunnelUiEvent.SeriesVisibilityToggled(it)) },
            onSelectSeries = { onUiEvent(TunnelUiEvent.SeriesSelected(it)) },
            reduceMotion = state.reduceMotion,
            plotHeight = plotHeight,
        )
        TunnelHoverReadout(state.hovered)
    }
}

/** One row per series: its colour, pattern, points, the fit (with exponent and R²) and a tonal Run. */
@Composable
private fun FitTable(state: TunnelUiState, onUiEvent: (TunnelUiEvent) -> Unit) {
    if (state.series.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Overline(stringResource(Res.string.tunnel_fits))
        state.series.forEach { s -> FitRow(s, state, onUiEvent) }
    }
}

@Composable
private fun FitRow(s: TunnelSeriesUi, state: TunnelUiState, onUiEvent: (TunnelUiEvent) -> Unit) {
    val fit = s.fit?.describe() ?: stringResource(Res.string.tunnel_needs_points)
    val over = s.firstOverBudget?.let { " · over at n = ${it.n}" }.orEmpty()
    val text = "${s.familyLabel} · ${s.points.size} pts · $fit$over"
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CounterproofColors.bgSurface)
            .semantics(mergeDescendants = true) {
                contentDescription = "Fit ${s.familyLabel}"
                stateDescription = text
            }
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatusDot(seriesColor(s.hue), size = 8.dp)
        Text(
            text,
            modifier = Modifier.weight(1f),
            style = CounterproofTypography.uiCaption,
            color = if (s.firstOverBudget != null) CounterproofColors.closenessHot else CounterproofColors.textPrimary,
            maxLines = 2,
        )
        TonalPillButton(stringResource(Res.string.tunnel_run_family), onClick = { onUiEvent(TunnelUiEvent.RunFamily(s.family)) }, enabled = !state.running, height = 32.dp)
    }
}

/**
 * The budget verdict. Breaking the budget wins a Stress Test: an inset mint bar, `✓ Budget Broken`, the fit, the
 * serif headline `Exceeded budget at n = 128`, what it took, and the warm-white `Save Proof`.
 */
@Composable
private fun VerdictCard(state: TunnelUiState, onUiEvent: (TunnelUiEvent) -> Unit) {
    val v = state.verdict
    val failed = v?.failed == true
    val headline = when {
        v == null -> stringResource(Res.string.tunnel_not_swept)
        v.failed -> stringResource(Res.string.tunnel_exceeded_at, v.overBudgetAtN ?: 0)
        else -> stringResource(Res.string.tunnel_within_budget)
    }
    val detail = v?.let { verdict ->
        val who = verdict.failingFamily.orEmpty()
        val trap = verdict.trapLabel
        val fuel = verdict.fuelAtBreak
        val allowed = verdict.budgetAtBreak
        when {
            trap != null && allowed != null -> stringResource(Res.string.tunnel_hit_trap_limit, who, trap, KotlinTestEmitter.formatCount(allowed))
            trap != null -> stringResource(Res.string.tunnel_hit_trap, who, trap)
            fuel != null && allowed != null -> stringResource(Res.string.tunnel_took_steps, who, KotlinTestEmitter.formatCount(fuel), KotlinTestEmitter.formatCount(allowed))
            else -> null
        }
    }
    val fitted = v?.fittedLabel?.let { fit ->
        // "~n^2", but a truncated fit already reads "at least n".
        val label = if (fit.startsWith("at least")) fit else "~$fit"
        val bound = state.budget?.bound?.label
        if (v.classExceeded && bound != null) stringResource(Res.string.tunnel_fitted_above, label, bound) else stringResource(Res.string.tunnel_fitted, label)
    }
    val summary = listOfNotNull(headline, detail, fitted).joinToString(" · ")
    AccentCard(
        modifier = Modifier.tourAnchor(TourAnchorId.TunnelVerdict).semantics {
            contentDescription = "Tunnel verdict"
            stateDescription = summary
            liveRegion = LiveRegionMode.Polite
        },
        accent = if (failed) CounterproofColors.solved else null,
        contentPadding = PaddingValues(start = if (failed) 14.dp else 18.dp, top = 16.dp, end = 18.dp, bottom = 18.dp),
    ) {
        if (failed || fitted != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (failed) MetaPill(stringResource(Res.string.tunnel_budget_broken), fill = CounterproofColors.solvedTint, ink = CounterproofColors.solved, height = 24.dp)
                if (fitted != null) Text(fitted, style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary, maxLines = 1)
            }
        }
        Text(
            headline,
            style = if (v == null) CounterproofTypography.uiBody else CounterproofTypography.titlePhone,
            color = if (v == null) CounterproofColors.textSecondary else CounterproofColors.textPrimary,
        )
        detail?.let { Text(it, style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary, maxLines = 2) }
        if (v?.hasRecipe == true) Text(stringResource(Res.string.tunnel_seal_hint), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 3)
        if (failed) {
            PrimaryPillButton(
                stringResource(if (state.sealing) Res.string.tunnel_sealing else Res.string.solve_save_proof),
                onClick = { onUiEvent(TunnelUiEvent.SealRecipe) },
                enabled = state.canSeal,
                modifier = Modifier.padding(top = 4.dp).then(if (state.canSeal) Modifier.testTag(TUNNEL_PRIMARY_TAG) else Modifier),
                height = 42.dp,
            )
        }
    }
}

@Preview
@Composable
private fun TunnelScreenCompactPreview() {
    CounterproofPreviewTheme {
        TunnelScreen(uiState = TunnelPreviewData.quicksort, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun TunnelScreenTrappedPreview() {
    CounterproofPreviewTheme {
        TunnelScreen(uiState = TunnelPreviewData.trapped, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun TunnelScreenSaboteurPreview() {
    CounterproofPreviewTheme {
        TunnelScreen(uiState = TunnelPreviewData.saboteur, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun TunnelScreenLoadingPreview() {
    CounterproofPreviewTheme {
        TunnelScreen(uiState = TunnelPreviewData.loading, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 692, heightDp = 900)
@Composable
private fun TunnelPanelPreview() {
    CounterproofPreviewTheme {
        Box(Modifier.fillMaxSize().background(CounterproofColors.bgRail)) {
            TunnelContent(TunnelPreviewData.quicksort, {}, AppWindowClass.Compact, Modifier.fillMaxSize().padding(24.dp), showSpec = false)
        }
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "07-tunnel")
@Composable
private fun TunnelStoreScreenshot_Phone_en() {
    CounterproofPreviewTheme {
        TunnelScreen(uiState = TunnelPreviewData.quicksort, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "07-tunnel")
@Composable
private fun TunnelStoreScreenshot_Tablet_en() {
    CounterproofPreviewTheme {
        TunnelScreen(uiState = TunnelPreviewData.quicksort, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
