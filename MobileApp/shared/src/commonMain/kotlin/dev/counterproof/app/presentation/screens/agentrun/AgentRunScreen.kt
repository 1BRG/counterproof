package dev.counterproof.app.presentation.screens.agentrun

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.model.AgentDetectiveReport
import dev.counterproof.app.domain.model.AgentEvidenceItem
import dev.counterproof.app.domain.model.AgentSubmittedVariant
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.agent_run_bundled
import dev.counterproof.app.generated.resources.agent_run_calls
import dev.counterproof.app.generated.resources.agent_run_checking
import dev.counterproof.app.generated.resources.agent_run_deidentified
import dev.counterproof.app.generated.resources.agent_run_evidence_row
import dev.counterproof.app.generated.resources.agent_run_export
import dev.counterproof.app.generated.resources.agent_run_graph_title
import dev.counterproof.app.generated.resources.agent_run_live_recorded
import dev.counterproof.app.generated.resources.agent_run_loading
import dev.counterproof.app.generated.resources.agent_run_mode_live
import dev.counterproof.app.generated.resources.agent_run_mode_replay
import dev.counterproof.app.generated.resources.agent_run_mode_stored
import dev.counterproof.app.generated.resources.agent_run_not_replayed
import dev.counterproof.app.generated.resources.agent_run_open_witness
import dev.counterproof.app.generated.resources.agent_run_outcome
import dev.counterproof.app.generated.resources.agent_run_probes_empty
import dev.counterproof.app.generated.resources.agent_run_probes_summary
import dev.counterproof.app.generated.resources.agent_run_probes_title
import dev.counterproof.app.generated.resources.agent_run_replay
import dev.counterproof.app.generated.resources.agent_run_report_evidence
import dev.counterproof.app.generated.resources.agent_run_report_fix
import dev.counterproof.app.generated.resources.agent_run_report_root_cause
import dev.counterproof.app.generated.resources.agent_run_report_title
import dev.counterproof.app.generated.resources.agent_run_run_live
import dev.counterproof.app.generated.resources.agent_run_running
import dev.counterproof.app.generated.resources.agent_run_stale_last
import dev.counterproof.app.generated.resources.agent_run_stop
import dev.counterproof.app.generated.resources.agent_run_tokens
import dev.counterproof.app.generated.resources.agent_run_tool_differs
import dev.counterproof.app.generated.resources.agent_run_tool_pending
import dev.counterproof.app.generated.resources.agent_run_tool_reproduced
import dev.counterproof.app.generated.resources.agent_run_transcript_empty
import dev.counterproof.app.generated.resources.agent_run_transcript_title
import dev.counterproof.app.generated.resources.agent_run_turn
import dev.counterproof.app.generated.resources.agent_run_variants_title
import dev.counterproof.app.generated.resources.agent_run_verified_last
import dev.counterproof.app.generated.resources.title_screen_agent_run
import dev.counterproof.app.presentation.components.agent.FoundryVariantCard
import dev.counterproof.app.presentation.components.agent.StrategyGraphView
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.lab.Pill
import dev.counterproof.app.presentation.screens.lab.agentLabel
import dev.counterproof.app.presentation.screens.lab.outcomeLabel
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import dev.counterproof.app.util.UiMessage
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.writeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Test tags of the agent run controls. */
object AgentRunTags {
    const val REPLAY = "agent_run_replay"
    const val RUN_LIVE = "agent_run_run_live"
    const val STOP = "agent_run_stop"
    const val EXPORT = "agent_run_export"
    const val OPEN_WITNESS = "agent_run_open_witness"
    const val REPORT = "agent_run_report"
    const val VARIANTS = "agent_run_variants"

    /** The evidence row citing [step]. */
    fun evidence(step: Long): String = "agent_run_evidence_$step"
}

/**
 * The pushed agent run route. The shell wires FileKit's saver for Export recording (`.json`), the view model's
 * effects ([onOpenReplay] for a stored witness, at a Detective evidence step when one is given; [onShowBench] when the
 * case was opened on the Bench instead) and messages as snackbars.
 */
@Composable
fun AgentRunScreen(
    viewModel: AgentRunViewModel,
    onBack: () -> Unit,
    onOpenReplay: (witnessId: String, step: Long?) -> Unit,
    onShowBench: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val back by rememberUpdatedState(onBack)
    val openReplay by rememberUpdatedState(onOpenReplay)
    val showBench by rememberUpdatedState(onShowBench)
    val scope = rememberCoroutineScope()
    var pendingJson by remember { mutableStateOf<String?>(null) }

    val saver = rememberFileSaverLauncher(
        dialogSettings = FileKitDialogSettings.createDefault(),
        onResult = { file ->
            val json = pendingJson
            pendingJson = null
            if (file == null || json == null) {
                viewModel.onUiEvent(AgentRunUiEvent.RecordingExported(null))
            } else {
                scope.launch {
                    val event = try {
                        file.writeString(json)
                        AgentRunUiEvent.RecordingExported(file.name)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AgentRunUiEvent.RecordingExported(null, e.message ?: e::class.simpleName)
                    }
                    viewModel.onUiEvent(event)
                }
            }
        },
    )

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is AgentRunEffect.SaveRecordingFile -> {
                    pendingJson = effect.json
                    saver.launch(suggestedName = effect.fileName, defaultExtension = RECORDING_EXTENSION)
                }

                is AgentRunEffect.OpenReplay -> openReplay(effect.witnessId, effect.step)

                is AgentRunEffect.OpenCaseOnBench -> showBench()

                is AgentRunEffect.Message -> AppGlobalUiState.showUiMessage(UiMessage.Message(effect.text))
            }
        }
    }
    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            AppGlobalUiState.showUiMessage(UiMessage.Message(it))
            viewModel.onUiEvent(AgentRunUiEvent.MessageShown)
        }
    }

    AgentRunScreen(
        uiState = uiState,
        onUiEvent = { event ->
            if (event == AgentRunUiEvent.Back) back()
            viewModel.onUiEvent(event)
        },
        windowClass = LocalAppWindowClass.current,
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * Pure overload for `@Preview`, the `10-agent` store screenshot and headless UI tests. Compact is one scrolling column;
 * Medium and Expanded put the header, actions, a Detective's report, [StrategyGraphView], reproduction badge and probes
 * on the left and the transcript on the right.
 */
@Composable
fun AgentRunScreen(
    uiState: AgentRunUiState,
    onUiEvent: (AgentRunUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    ScreenWithToolbar(
        modifier = modifier,
        title = stringResource(Res.string.title_screen_agent_run),
        includeBottomInsets = true,
        navigationIcon = UiRes.drawable.ic_back,
        onNavigationIconClick = { onUiEvent(AgentRunUiEvent.Back) },
    ) {
        when {
            uiState.loading -> CenterNote(stringResource(Res.string.agent_run_loading), isError = false)

            uiState.header == null -> CenterNote(uiState.error ?: AgentRunViewModel.NO_RUN, isError = true)

            windowClass == AppWindowClass.Compact -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OverviewColumn(uiState, uiState.header, onUiEvent)
                SectionTitle(stringResource(Res.string.agent_run_transcript_title))
                Column(
                    Modifier.fillMaxWidth().semantics { contentDescription = "Agent transcript" },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (uiState.transcript.isEmpty()) EmptyNote(stringResource(Res.string.agent_run_transcript_empty))
                    uiState.transcript.forEach { TranscriptRow(it) }
                }
            }

            else -> Row(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    Modifier.weight(0.46f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OverviewColumn(uiState, uiState.header, onUiEvent)
                }
                Column(Modifier.weight(0.54f).fillMaxHeight()) {
                    SectionTitle(stringResource(Res.string.agent_run_transcript_title))
                    if (uiState.transcript.isEmpty()) EmptyNote(stringResource(Res.string.agent_run_transcript_empty))
                    LazyColumn(
                        Modifier.fillMaxSize().semantics { contentDescription = "Agent transcript" },
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(uiState.transcript) { TranscriptRow(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.OverviewColumn(state: AgentRunUiState, header: AgentRunHeaderUi, onUiEvent: (AgentRunUiEvent) -> Unit) {
    HeaderCard(state, header)
    ActionBar(state, onUiEvent)
    state.report?.let { DetectiveReportCard(it, onUiEvent) }
    if (state.variants.isNotEmpty()) FoundryVariantsCard(state.variants)
    SectionTitle(stringResource(Res.string.agent_run_graph_title))
    StrategyGraphView(
        activeNode = state.activeNode,
        visitedNodes = state.visitedNodes,
        running = state.running,
        reduceMotion = state.reduceMotion,
    )
    ReproductionBadge(state, header)
    ProbesStrip(state.probes)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeaderCard(state: AgentRunUiState, header: AgentRunHeaderUi) {
    val mode = stringResource(
        when {
            header.isReplay -> Res.string.agent_run_mode_replay
            header.runId == null || state.running -> Res.string.agent_run_mode_live
            else -> Res.string.agent_run_mode_stored
        },
    )
    val outcome = state.outcome?.let { outcomeLabel(it) }
    val running = stringResource(Res.string.agent_run_running)
    val status = listOfNotNull(mode, if (state.running) running else outcome).joinToString(" · ")
    Column(
        Modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(12.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = "Agent run status"
                stateDescription = status
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Pill(agentLabel(header.agentKind), LaneColors.of(0))
            Text(header.caseTitle, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val who = listOf(header.provider, header.model).filter { it.isNotBlank() }.joinToString(" · ")
        if (who.isNotEmpty()) MonoText(who, style = MonoType.value, maxLines = 1)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Pill(mode, if (header.isReplay) LaneColors.of(5) else LaneColors.of(1))
            if (header.bundled) Pill(stringResource(Res.string.agent_run_bundled), BenchTokens.TextMuted)
            if (header.deidentified) Pill(stringResource(Res.string.agent_run_deidentified), BenchTokens.Contract)
        }
        val calls = maxOf(header.toolCalls, state.toolCalls)
        val stats = buildList {
            add(stringResource(Res.string.agent_run_calls, header.llmCalls, calls))
            if (header.inputTokens != null && header.outputTokens != null) {
                add(stringResource(Res.string.agent_run_tokens, grouped(header.inputTokens), grouped(header.outputTokens)))
            }
            if (header.durationMs > 0) add(seconds(header.durationMs))
        }
        MonoText(stats.joinToString(" · "), style = MonoType.caption)
        if (state.running) {
            MonoText(running, style = MonoType.value.copy(color = LaneColors.of(0)))
        } else if (outcome != null) {
            MonoText(stringResource(Res.string.agent_run_outcome, outcome), style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        }
        state.error?.let {
            MonoText(
                it,
                style = MonoType.caption.copy(color = BenchTokens.Signal),
                modifier = Modifier.semantics {
                    contentDescription = "Agent run error"
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionBar(state: AgentRunUiState, onUiEvent: (AgentRunUiEvent) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.running) {
            Button(
                onClick = { onUiEvent(AgentRunUiEvent.Stop) },
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(AgentRunTags.STOP),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) {
                Text(stringResource(Res.string.agent_run_stop), style = MonoType.value, color = BenchTokens.Surface)
            }
        } else {
            Button(
                onClick = { onUiEvent(AgentRunUiEvent.Replay) },
                enabled = state.canReplay,
                modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(AgentRunTags.REPLAY),
                colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
            ) {
                Text(stringResource(Res.string.agent_run_replay), style = MonoType.value, color = BenchTokens.Surface)
            }
        }
        if (state.canRunLive) {
            ActionButton(stringResource(Res.string.agent_run_run_live), AgentRunTags.RUN_LIVE, enabled = !state.running) { onUiEvent(AgentRunUiEvent.RunLive) }
        }
        if (state.isDesktop) {
            ActionButton(stringResource(Res.string.agent_run_export), AgentRunTags.EXPORT, enabled = state.canExport) { onUiEvent(AgentRunUiEvent.ExportRecording) }
        }
        ActionButton(
            stringResource(Res.string.agent_run_open_witness),
            AgentRunTags.OPEN_WITNESS,
            enabled = state.canOpenWitness && !state.running,
        ) { onUiEvent(AgentRunUiEvent.OpenWitness) }
    }
}

@Composable
private fun ActionButton(text: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = BenchTokens.MinTouch).testTag(tag)) {
        Text(text, style = MonoType.value, color = if (enabled) BenchTokens.TextPrimary else BenchTokens.TextMuted)
    }
}

/**
 * A Detective's verified report: the root-cause line, the summary, the suggested fix and the evidence, each row a link
 * ([AgentRunUiEvent.OpenEvidence]) that opens the witness in Replay at the cited step.
 */
@Composable
private fun DetectiveReportCard(report: AgentDetectiveReport, onUiEvent: (AgentRunUiEvent) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, LaneColors.of(2).copy(alpha = 0.6f), shape)
            .background(BenchTokens.SurfaceRaised, shape)
            .semantics { contentDescription = "Detective report" }
            .testTag(AgentRunTags.REPORT)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SectionTitle(stringResource(Res.string.agent_run_report_title))
        MonoText(
            stringResource(Res.string.agent_run_report_root_cause, report.lane, report.rootCauseLine),
            style = MonoType.value.copy(color = LaneColors.of(1)),
            maxLines = 1,
        )
        Text(report.summary, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        MonoText(stringResource(Res.string.agent_run_report_fix), style = MonoType.caption, maxLines = 1)
        Text(report.suggestedFix, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        MonoText(stringResource(Res.string.agent_run_report_evidence), style = MonoType.caption, maxLines = 1)
        report.evidence.forEach { item -> EvidenceRow(item, onUiEvent) }
    }
}

/** A Foundry run's accepted variants, each with its source behind a show / hide toggle. */
@Composable
private fun FoundryVariantsCard(variants: List<AgentSubmittedVariant>) {
    var expanded by remember { mutableStateOf(emptySet<Int>()) }
    Column(
        Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "Foundry variants"
                stateDescription = "${variants.size} variants"
            }
            .testTag(AgentRunTags.VARIANTS),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SectionTitle(stringResource(Res.string.agent_run_variants_title, variants.size))
        variants.forEach { v ->
            FoundryVariantCard(
                lane = v.lane,
                label = v.label,
                rationale = v.rationale,
                source = v.source,
                expanded = v.lane in expanded,
                onToggle = { expanded = if (v.lane in expanded) expanded - v.lane else expanded + v.lane },
            )
        }
    }
}

@Composable
private fun EvidenceRow(item: AgentEvidenceItem, onUiEvent: (AgentRunUiEvent) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val where = stringResource(Res.string.agent_run_evidence_row, item.step, item.line)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = BenchTokens.MinTouch)
            .clip(shape)
            .border(1.dp, BenchTokens.Grid, shape)
            .clickable(role = Role.Button) { onUiEvent(AgentRunUiEvent.OpenEvidence(item.step)) }
            .semantics(mergeDescendants = true) { contentDescription = "Evidence step ${item.step}" }
            .testTag(AgentRunTags.evidence(item.step))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MonoText(where, style = MonoType.caption.copy(color = LaneColors.of(0)), maxLines = 1)
        Text(item.claim, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
    }
}

@Composable
private fun ReproductionBadge(state: AgentRunUiState, header: AgentRunHeaderUi) {
    val text = state.reproductionText ?: when {
        state.running && header.isReplay -> stringResource(Res.string.agent_run_checking)

        state.replayVerified == true -> stringResource(Res.string.agent_run_verified_last)

        state.replayVerified == false -> stringResource(Res.string.agent_run_stale_last)

        !header.isReplay && header.runId != null && !header.bundled && state.activeNode != null ->
            stringResource(Res.string.agent_run_live_recorded, maxOf(state.toolCalls, header.toolCalls))

        else -> stringResource(Res.string.agent_run_not_replayed)
    }
    val color = when {
        state.replayChecks > 0 && state.reproduced == state.replayChecks -> LaneColors.of(2)
        state.replayChecks > 0 -> LaneColors.of(1)
        state.replayVerified == true -> LaneColors.of(2)
        state.replayVerified == false -> LaneColors.of(1)
        else -> BenchTokens.TextMuted
    }
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = "Reproduction summary"
                stateDescription = text
                liveRegion = LiveRegionMode.Polite
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.width(6.dp).height(28.dp).background(color, RoundedCornerShape(3.dp)))
        Text(text, style = MonoType.value.copy(color = BenchTokens.TextPrimary, fontSize = 15.sp, lineHeight = 20.sp))
    }
}

@Composable
private fun ProbesStrip(probes: List<AgentProbeUi>) {
    val splits = probes.count { it.split }
    val summary = stringResource(Res.string.agent_run_probes_summary, probes.size, splits)
    Column(
        Modifier.fillMaxWidth().semantics {
            contentDescription = "Probes tried"
            stateDescription = summary
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SectionTitle(stringResource(Res.string.agent_run_probes_title) + if (probes.isEmpty()) "" else " · $summary")
        if (probes.isEmpty()) {
            EmptyNote(stringResource(Res.string.agent_run_probes_empty))
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                probes.forEach { ProbeChip(it) }
            }
        }
    }
}

@Composable
private fun ProbeChip(probe: AgentProbeUi) {
    val edge = if (probe.split) BenchTokens.Signal else BenchTokens.Grid
    Column(
        Modifier
            .width(112.dp)
            .border(1.dp, edge, RoundedCornerShape(8.dp))
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MonoText("#${probe.ordinal}", style = MonoType.caption.copy(color = if (probe.split) BenchTokens.Signal else BenchTokens.TextMuted), maxLines = 1)
        MonoText(probe.probeText, style = MonoType.value, maxLines = 1)
        Box(Modifier.fillMaxWidth().height(4.dp).background(BenchTokens.GaugeTrack, RoundedCornerShape(2.dp))) {
            Box(
                Modifier
                    .fillMaxWidth(probe.proximity.coerceIn(0f, 1f))
                    .height(4.dp)
                    .background(if (probe.split) BenchTokens.Signal else BenchTokens.GaugeFill, RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun TranscriptRow(item: AgentTranscriptItemUi) {
    val shape = RoundedCornerShape(8.dp)
    when (item) {
        is AgentTranscriptItemUi.ModelTurn -> Column(
            Modifier.fillMaxWidth().background(BenchTokens.SurfaceRaised, shape).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            MonoText(stringResource(Res.string.agent_run_turn, item.index), style = MonoType.caption, maxLines = 1)
            Text(item.text, style = MonoType.value.copy(color = BenchTokens.TextPrimary))
        }

        is AgentTranscriptItemUi.ToolCall -> {
            val (status, color) = when {
                item.pending -> stringResource(Res.string.agent_run_tool_pending) to LaneColors.of(0)
                item.reproduced == true -> "✓ " + stringResource(Res.string.agent_run_tool_reproduced) to LaneColors.of(2)
                item.reproduced == false -> "✗ " + stringResource(Res.string.agent_run_tool_differs) to LaneColors.of(1)
                else -> "" to BenchTokens.TextMuted
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .border(1.dp, BenchTokens.Grid, shape)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MonoText("#${item.ordinal} ${item.tool}", modifier = Modifier.weight(1f), style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1)
                    if (status.isNotEmpty()) MonoText(status, style = MonoType.caption.copy(color = color), maxLines = 1)
                }
                MonoText(item.argsPreview, style = MonoType.caption, maxLines = 2)
                item.resultPreview?.let { MonoText("→ $it", style = MonoType.caption.copy(color = BenchTokens.TextPrimary), maxLines = 3) }
            }
        }

        is AgentTranscriptItemUi.StatusNote -> MonoText(
            item.text,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            style = MonoType.caption.copy(color = if (item.isError) BenchTokens.Signal else BenchTokens.TextMuted),
        )
    }
}

@Composable
private fun CenterNote(text: String, isError: Boolean) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        MonoText(
            text,
            style = MonoType.value.copy(color = if (isError) BenchTokens.Signal else BenchTokens.TextMuted),
            modifier = Modifier.semantics { contentDescription = if (isError) "Agent run error" else "Agent run loading" },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    MonoText(text.uppercase(), modifier = Modifier.padding(top = 4.dp), style = MonoType.caption, maxLines = 1)
}

@Composable
private fun EmptyNote(text: String) {
    MonoText(text, modifier = Modifier.padding(vertical = 2.dp), style = MonoType.caption)
}

/** `18,420`: thousands separated by commas, without platform formatting. */
internal fun grouped(value: Int): String {
    val digits = kotlin.math.abs(value.toLong()).toString()
    val out = StringBuilder()
    digits.forEachIndexed { i, c ->
        if (i > 0 && (digits.length - i) % 3 == 0) out.append(',')
        out.append(c)
    }
    return if (value < 0) "-$out" else out.toString()
}

/** `48.2 s`. */
internal fun seconds(ms: Long): String = "${ms / 1000}.${(ms % 1000) / 100} s"

private const val RECORDING_EXTENSION = "json"

@Preview
@Composable
private fun AgentRunScreenCompactPreview() {
    AppTheme(isDarkMode = true) {
        AgentRunScreen(uiState = AgentRunPreviewData.replaying, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun AgentRunScreenDesktopPreview() {
    AppTheme(isDarkMode = true) {
        AgentRunScreen(uiState = AgentRunPreviewData.desktopStored, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@Composable
private fun AgentRunScreenDetectivePreview() {
    AppTheme(isDarkMode = true) {
        AgentRunScreen(uiState = AgentRunPreviewData.detectiveReport, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview
@Composable
private fun AgentRunScreenFoundryPreview() {
    AppTheme(isDarkMode = true) {
        AgentRunScreen(uiState = AgentRunPreviewData.foundryRun, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "10-agent")
@Composable
private fun AgentRunStoreScreenshot_Tablet_en() {
    AppTheme(isDarkMode = true) {
        AgentRunScreen(uiState = AgentRunPreviewData.verifiedReplay, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}
