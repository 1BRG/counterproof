package dev.counterproof.app.presentation.screens.tunnel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.bots.SaboteurPhase
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.tunnel_budget
import dev.counterproof.app.generated.resources.tunnel_closed
import dev.counterproof.app.generated.resources.tunnel_families
import dev.counterproof.app.generated.resources.tunnel_fits
import dev.counterproof.app.generated.resources.tunnel_loading
import dev.counterproof.app.generated.resources.tunnel_needs_points
import dev.counterproof.app.generated.resources.tunnel_no_budget
import dev.counterproof.app.generated.resources.tunnel_not_swept
import dev.counterproof.app.generated.resources.tunnel_over_budget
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
import dev.counterproof.app.generated.resources.tunnel_seal
import dev.counterproof.app.generated.resources.tunnel_seal_hint
import dev.counterproof.app.generated.resources.tunnel_sealing
import dev.counterproof.app.generated.resources.tunnel_stop
import dev.counterproof.app.generated.resources.tunnel_title
import dev.counterproof.app.generated.resources.tunnel_verdict
import dev.counterproof.app.generated.resources.tunnel_within_budget
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.components.tunnel.TunnelHoverReadout
import dev.counterproof.app.presentation.components.tunnel.TunnelSeriesUi
import dev.counterproof.app.presentation.components.tunnel.WindTunnelPlot
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import dev.counterproof.app.util.UiMessage
import org.jetbrains.compose.resources.stringResource

/** The pushed Tunnel route (Compact and Medium): toolbar with Back over [TunnelContent]. */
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
    TunnelContent(uiState, onUiEvent, AppWindowClass.Compact, modifier.fillMaxSize())
}

/** Back, the capsule effect and the snackbar messages around a [TunnelViewModel]. */
@Composable
private fun rememberTunnelShell(viewModel: TunnelViewModel, onBack: () -> Unit, onOpenCapsule: (String) -> Unit): (TunnelUiEvent) -> Unit {
    val back by rememberUpdatedState(onBack)
    val openCapsule by rememberUpdatedState(onOpenCapsule)
    val message = viewModel.uiState.collectAsStateWithLifecycle().value.message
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
            else -> viewModel.onUiEvent(event)
        }
    }
}

/** Pure overload for `@Preview`, store screenshots and headless UI tests. */
@Composable
fun TunnelScreen(
    uiState: TunnelUiState,
    onUiEvent: (TunnelUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = uiState.caseTitle.ifEmpty { stringResource(Res.string.tunnel_title) },
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(TunnelUiEvent.Back) },
    ) {
        TunnelContent(uiState, onUiEvent, windowClass, Modifier.fillMaxSize().padding(horizontal = 12.dp))
    }
}

/**
 * The Tunnel body (blueprint Section 7.1). Compact: one scrolling column (header and budget, families with Run / Stop /
 * Saboteur, the plot with its readout and legend, the verdict with Seal recipe). Medium and Expanded: the plot, readout
 * and legend on the left; families, the fit table and the verdict on the right.
 */
@Composable
fun TunnelContent(
    uiState: TunnelUiState,
    onUiEvent: (TunnelUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    if (uiState.loading || uiState.error != null) {
        Box(modifier.padding(vertical = 12.dp)) {
            MonoText(
                uiState.error ?: stringResource(Res.string.tunnel_loading),
                style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
                modifier = Modifier.semantics { contentDescription = "Tunnel status" },
            )
        }
        return
    }
    when (windowClass) {
        AppWindowClass.Compact -> Column(
            modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Header(uiState)
            Families(uiState, onUiEvent)
            Plot(uiState, onUiEvent)
            VerdictCard(uiState, onUiEvent)
            Spacer(Modifier.heightIn(min = 8.dp))
        }

        AppWindowClass.Medium, AppWindowClass.Expanded -> Row(modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(
                Modifier.weight(0.6f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Header(uiState)
                Plot(uiState, onUiEvent, plotHeight = 340.dp)
            }
            Column(
                Modifier.weight(0.4f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Families(uiState, onUiEvent)
                FitTable(uiState, onUiEvent)
                VerdictCard(uiState, onUiEvent)
            }
        }
    }
}

/** The statement, the budget badge and the closed badge. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(state: TunnelUiState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.statement.isNotEmpty()) MonoText(state.statement, style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 3)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val budget = state.budget
            val text = if (budget != null) stringResource(Res.string.tunnel_budget, budget.label, state.sizeParam.orEmpty()) else stringResource(Res.string.tunnel_no_budget)
            val over = state.verdict?.failed == true
            Badge(text, if (over) BenchTokens.Signal else BenchTokens.TextMuted, "Tunnel budget")
            if (state.closed) Badge(stringResource(Res.string.tunnel_closed), BenchTokens.TextMuted, "Case closed")
        }
    }
}

@Composable
private fun Badge(text: String, outline: Color, description: String) {
    MonoText(
        text,
        modifier = Modifier
            .border(1.dp, outline, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics {
                contentDescription = description
                stateDescription = text
            },
        style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
        maxLines = 2,
    )
}

/** Family chips (toggle selection) with Run sweep / Stop, Run Saboteur and the Saboteur's status. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Families(state: TunnelUiState, onUiEvent: (TunnelUiEvent) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MonoText(stringResource(Res.string.tunnel_families), style = MonoType.caption)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.families.forEach { f ->
                val mark = when {
                    f.running -> " …"
                    f.overBudget -> " !"
                    f.swept -> " ✓"
                    else -> ""
                }
                FilterChip(
                    selected = f.selected,
                    onClick = { onUiEvent(TunnelUiEvent.FamilyToggled(f.id)) },
                    label = { Text(f.label + mark, style = MonoType.caption, color = if (f.overBudget) BenchTokens.Signal else BenchTokens.TextPrimary, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(containerColor = BenchTokens.Surface, selectedContainerColor = BenchTokens.SurfaceRaised),
                    modifier = Modifier.semantics {
                        contentDescription = "Family ${f.label}"
                        stateDescription = listOfNotNull(
                            if (f.selected) "selected" else "not selected",
                            "swept".takeIf { f.swept },
                            "over budget".takeIf { f.overBudget },
                            "sweeping".takeIf { f.running },
                        ).joinToString(", ")
                    },
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.running) {
                Button(
                    onClick = { onUiEvent(TunnelUiEvent.StopSweep) },
                    modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
                    colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.SurfaceRaised),
                ) { Text(stringResource(Res.string.tunnel_stop), style = MonoType.value, color = BenchTokens.TextPrimary) }
            } else {
                Button(
                    onClick = { onUiEvent(TunnelUiEvent.RunSweep) },
                    enabled = state.canRun,
                    modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
                    colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.TextPrimary, contentColor = BenchTokens.Surface),
                ) { Text(stringResource(Res.string.tunnel_run_sweep), style = MonoType.value) }
            }
            OutlinedButton(
                onClick = { onUiEvent(TunnelUiEvent.RunSaboteur) },
                enabled = state.canRunSaboteur,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).semantics { contentDescription = "Run Saboteur" },
            ) {
                Text(stringResource(Res.string.tunnel_saboteur), style = MonoType.value)
            }
        }
        state.saboteur?.let { SaboteurStatus(it) }
    }
}

/** The Saboteur's phase and probes while it runs; what it found (or that the budget held) after. */
@Composable
private fun SaboteurStatus(s: TunnelSaboteurUi) {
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
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = "Saboteur status"
            stateDescription = text
            liveRegion = LiveRegionMode.Polite
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        lines.forEachIndexed { i, line ->
            val color = if (i == 2 && s.found) BenchTokens.Signal else BenchTokens.TextPrimary
            MonoText(line, style = MonoType.caption.copy(color = color), maxLines = 2)
        }
    }
}

@Composable
private fun Plot(state: TunnelUiState, onUiEvent: (TunnelUiEvent) -> Unit, plotHeight: Dp = 260.dp) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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

/** One row per series: marker hue, family, points, the fit (with exponent and R²) and Run. */
@Composable
private fun FitTable(state: TunnelUiState, onUiEvent: (TunnelUiEvent) -> Unit) {
    if (state.series.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        MonoText(stringResource(Res.string.tunnel_fits), style = MonoType.caption)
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
            .heightIn(min = BenchTokens.MinTouch)
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(8.dp))
            .padding(start = 8.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Fit ${s.familyLabel}"
                stateDescription = text
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(10.dp).background(LaneColors.of(s.hue), CircleShape))
        MonoText(text, modifier = Modifier.weight(1f), style = MonoType.caption.copy(color = if (s.firstOverBudget != null) BenchTokens.Signal else BenchTokens.TextPrimary), maxLines = 2)
        TextButton(onClick = { onUiEvent(TunnelUiEvent.RunFamily(s.family)) }, enabled = !state.running) {
            Text(stringResource(Res.string.tunnel_run_family), style = MonoType.caption, color = BenchTokens.TextPrimary)
        }
    }
}

/** The verdict with Seal recipe. */
@Composable
private fun VerdictCard(state: TunnelUiState, onUiEvent: (TunnelUiEvent) -> Unit) {
    val v = state.verdict
    val headline = when {
        v == null -> stringResource(Res.string.tunnel_not_swept)
        v.failed -> stringResource(Res.string.tunnel_over_budget, v.overBudgetAtN ?: 0, v.failingFamily.orEmpty())
        else -> stringResource(Res.string.tunnel_within_budget)
    }
    val details = buildList {
        if (v != null) {
            val trap = v.trapLabel
            val fuel = v.fuelAtBreak
            val allowed = v.budgetAtBreak
            when {
                trap != null -> add("Hit the $trap" + (allowed?.let { " (budget ${KotlinTestEmitter.formatCount(it)} fuel)" } ?: ""))
                fuel != null && allowed != null -> add("${KotlinTestEmitter.formatCount(fuel)} fuel against a budget of ${KotlinTestEmitter.formatCount(allowed)}")
            }
            v.fittedLabel?.let { label ->
                val bound = state.budget?.bound?.label
                add("Fit $label" + if (v.classExceeded && bound != null) ", above $bound" else "")
            }
        }
    }
    val summary = (listOf(headline) + details).joinToString(" · ")
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, if (v?.failed == true) BenchTokens.Signal else BenchTokens.Grid, RoundedCornerShape(10.dp))
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(10.dp))
            .padding(10.dp)
            .semantics {
                contentDescription = "Tunnel verdict"
                stateDescription = summary
                liveRegion = LiveRegionMode.Polite
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MonoText(stringResource(Res.string.tunnel_verdict), style = MonoType.caption)
        MonoText(headline, style = MonoType.value.copy(color = if (v?.failed == true) BenchTokens.Signal else BenchTokens.TextPrimary), maxLines = 2)
        details.forEach { MonoText(it, style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 2) }
        if (v?.hasRecipe == true) MonoText(stringResource(Res.string.tunnel_seal_hint), style = MonoType.caption, maxLines = 3)
        if (v != null && v.failed) {
            Button(
                onClick = { onUiEvent(TunnelUiEvent.SealRecipe) },
                enabled = state.canSeal,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.Signal, contentColor = BenchTokens.Surface),
            ) {
                Text(stringResource(if (state.sealing) Res.string.tunnel_sealing else Res.string.tunnel_seal), style = MonoType.value)
            }
        }
    }
}

@Preview
@Composable
private fun TunnelScreenCompactPreview() {
    AppTheme(isDarkMode = true) {
        TunnelScreen(uiState = TunnelPreviewData.quicksort, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun TunnelScreenTrappedPreview() {
    AppTheme(isDarkMode = true) {
        TunnelScreen(uiState = TunnelPreviewData.trapped, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun TunnelScreenSaboteurPreview() {
    AppTheme(isDarkMode = true) {
        TunnelScreen(uiState = TunnelPreviewData.saboteur, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun TunnelScreenLoadingPreview() {
    AppTheme(isDarkMode = true) {
        TunnelScreen(uiState = TunnelPreviewData.loading, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.PIXEL_PHONE, locale = "en", tag = "07-tunnel")
@Composable
private fun TunnelStoreScreenshot_Phone_en() {
    AppTheme(isDarkMode = true) {
        TunnelScreen(uiState = TunnelPreviewData.quicksort, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "07-tunnel")
@Composable
private fun TunnelStoreScreenshot_Tablet_en() {
    AppTheme(isDarkMode = true) {
        TunnelScreen(uiState = TunnelPreviewData.quicksort, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
