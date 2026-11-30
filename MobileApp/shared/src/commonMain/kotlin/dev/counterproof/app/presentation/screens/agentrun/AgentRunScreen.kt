package dev.counterproof.app.presentation.screens.agentrun

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.domain.model.AgentDetectiveReport
import dev.counterproof.app.domain.model.AgentEvidenceItem
import dev.counterproof.app.domain.model.AgentSubmittedVariant
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.agent_run_bundled
import dev.counterproof.app.generated.resources.agent_run_calls
import dev.counterproof.app.generated.resources.agent_run_checking
import dev.counterproof.app.generated.resources.agent_run_deidentified
import dev.counterproof.app.generated.resources.agent_run_details_hide
import dev.counterproof.app.generated.resources.agent_run_details_show
import dev.counterproof.app.generated.resources.agent_run_evidence_row
import dev.counterproof.app.generated.resources.agent_run_export
import dev.counterproof.app.generated.resources.agent_run_finished
import dev.counterproof.app.generated.resources.agent_run_finished_verified
import dev.counterproof.app.generated.resources.agent_run_graph_title
import dev.counterproof.app.generated.resources.agent_run_live_recorded
import dev.counterproof.app.generated.resources.agent_run_loading
import dev.counterproof.app.generated.resources.agent_run_mode_live
import dev.counterproof.app.generated.resources.agent_run_mode_replay
import dev.counterproof.app.generated.resources.agent_run_mode_stored
import dev.counterproof.app.generated.resources.agent_run_mode_verified
import dev.counterproof.app.generated.resources.agent_run_not_replayed
import dev.counterproof.app.generated.resources.agent_run_open_witness
import dev.counterproof.app.generated.resources.agent_run_probe_found
import dev.counterproof.app.generated.resources.agent_run_probes_empty
import dev.counterproof.app.generated.resources.agent_run_probes_summary
import dev.counterproof.app.generated.resources.agent_run_probes_title
import dev.counterproof.app.generated.resources.agent_run_raw_hide
import dev.counterproof.app.generated.resources.agent_run_raw_show
import dev.counterproof.app.generated.resources.agent_run_replay
import dev.counterproof.app.generated.resources.agent_run_report_evidence
import dev.counterproof.app.generated.resources.agent_run_report_fix
import dev.counterproof.app.generated.resources.agent_run_report_root_line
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
import dev.counterproof.app.generated.resources.agent_run_transcript_meta
import dev.counterproof.app.generated.resources.agent_run_transcript_title
import dev.counterproof.app.generated.resources.agent_run_turn
import dev.counterproof.app.generated.resources.agent_run_variants_title
import dev.counterproof.app.generated.resources.agent_run_verified_last
import dev.counterproof.app.generated.resources.solve_back
import dev.counterproof.app.generated.resources.title_screen_agent_run
import dev.counterproof.app.presentation.audio.AiStage
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.components.agent.AgentTranscriptFormatter
import dev.counterproof.app.presentation.components.agent.FoundryVariantCard
import dev.counterproof.app.presentation.components.agent.StrategyGraphNodes
import dev.counterproof.app.presentation.components.agent.StrategyGraphView
import dev.counterproof.app.presentation.components.agent.ToolCallTone
import dev.counterproof.app.presentation.components.agent.rememberAgentProse
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.PageGuideButton
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor
import dev.counterproof.app.presentation.components.studio.AccentCard
import dev.counterproof.app.presentation.components.studio.ClosenessBar
import dev.counterproof.app.presentation.components.studio.ColumnDivider
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.Overline
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.components.studio.StudioBackButton
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.components.studio.dividerBottom
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.screens.lab.Pill
import dev.counterproof.app.presentation.screens.lab.agentLabel
import dev.counterproof.app.presentation.screens.lab.outcomeLabel
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.util.StoreDevice
import dev.counterproof.app.util.StoreScreenshot
import dev.counterproof.app.util.UiMessage
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.writeString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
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

    /** The opt-in `Raw ▾` disclosure of tool call [ordinal]. */
    fun raw(ordinal: Int): String = "agent_run_raw_$ordinal"

    /** The `Details ▾` disclosure of the error notice. */
    const val ERROR_DETAILS = "agent_run_error_details"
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
    val sound = LocalStudioSound.current
    LaunchedEffect(viewModel, sound) {
        // The node on screen when the run opens is not a transition: only later moves sound.
        viewModel.uiState.map { it.activeNode }.distinctUntilChanged().drop(1).collect { node ->
            aiStageOf(node)?.let(sound::aiTelemetry)
        }
    }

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
 * Pure overload for `@Preview`, the `10-agent` store screenshot and headless UI tests: the Clean Agent Run (North Star
 * Frame 9). A 56 dp header (`←` · `<Agent> · <Puzzle>` · model / replay pill · `Export JSON` · one warm-white
 * `Open Counterexample`), then on Medium / Expanded a ~44% left column (calm error notice, the Koog strategy graph,
 * the deterministic replay bar and the inputs tried) beside a ~56% transcript of formatted model turns and tool-call
 * cards (each with an opt-in `Raw ▾`). Compact is one scrolling column.
 */
@Composable
fun AgentRunScreen(
    uiState: AgentRunUiState,
    onUiEvent: (AgentRunUiEvent) -> Unit,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
) {
    val compact = windowClass == AppWindowClass.Compact
    Column(
        modifier
            .fillMaxSize()
            .background(CounterproofColors.bgCanvas)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        RunTopBar(uiState, compact, onUiEvent)
        val header = uiState.header
        when {
            uiState.loading -> CenterNote(stringResource(Res.string.agent_run_loading), isError = false)

            header == null -> CenterNote(uiState.error ?: AgentRunViewModel.NO_RUN, isError = true)

            compact -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CompactActions(uiState, header, onUiEvent)
                LeftColumn(uiState, header, onUiEvent, inputColumns = 2)
                TranscriptHeader(uiState, header)
                uiState.report?.let { ReportCard(it, onUiEvent) }
                if (uiState.variants.isNotEmpty()) VariantsCard(uiState.variants)
                Column(
                    Modifier.fillMaxWidth().tourAnchor(TourAnchorId.AgentTranscript).semantics { contentDescription = "Agent transcript" },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (uiState.transcript.isEmpty()) EmptyNote(stringResource(Res.string.agent_run_transcript_empty))
                    uiState.transcript.forEach { TranscriptItem(it) }
                    FinishedLine(uiState)
                }
            }

            else -> Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .weight(0.44f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    LeftColumn(uiState, header, onUiEvent, inputColumns = 3)
                }
                ColumnDivider()
                LazyColumn(
                    Modifier.weight(0.56f).fillMaxHeight().tourAnchor(TourAnchorId.AgentTranscript).semantics { contentDescription = "Agent transcript" },
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item { TranscriptHeader(uiState, header) }
                    uiState.report?.let { report -> item { ReportCard(report, onUiEvent) } }
                    if (uiState.variants.isNotEmpty()) item { VariantsCard(uiState.variants) }
                    if (uiState.transcript.isEmpty()) item { EmptyNote(stringResource(Res.string.agent_run_transcript_empty)) }
                    items(uiState.transcript) { TranscriptItem(it) }
                    item { FinishedLine(uiState) }
                }
            }
        }
    }
}

/** `Verified Replay`, `Replay`, `Live` or `Saved run`, for the header pill. */
@Composable
private fun modeText(state: AgentRunUiState, header: AgentRunHeaderUi): String = stringResource(
    when {
        header.isReplay && (state.replayVerified == true || (state.replayChecks > 0 && state.reproduced == state.replayChecks && !state.running)) ->
            Res.string.agent_run_mode_verified

        header.isReplay -> Res.string.agent_run_mode_replay

        header.runId == null || state.running -> Res.string.agent_run_mode_live

        else -> Res.string.agent_run_mode_stored
    },
)

/** The status the tests and screen readers read: `Replay · Bug Found`, `Saved run · Running…`. */
@Composable
private fun statusText(state: AgentRunUiState, header: AgentRunHeaderUi): String {
    val mode = stringResource(
        when {
            header.isReplay -> Res.string.agent_run_mode_replay
            header.runId == null || state.running -> Res.string.agent_run_mode_live
            else -> Res.string.agent_run_mode_stored
        },
    )
    val outcome = state.outcome?.let { outcomeLabel(it) }
    val running = stringResource(Res.string.agent_run_running)
    return listOfNotNull(mode, if (state.running) running else outcome).joinToString(" · ")
}

@Composable
private fun ModePill(state: AgentRunUiState, header: AgentRunHeaderUi) {
    val status = statusText(state, header)
    val model = header.model.ifBlank { header.provider }
    val text = listOf(model, modeText(state, header)).filter { it.isNotBlank() }.joinToString(" · ")
    MetaPill(
        text,
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = "Agent run status"
            stateDescription = status
        },
    )
}

@Composable
private fun RunTopBar(state: AgentRunUiState, compact: Boolean, onUiEvent: (AgentRunUiEvent) -> Unit) {
    val header = state.header
    val title = header?.let { agentLabel(it.agentKind) + " · " + it.caseTitle } ?: stringResource(Res.string.title_screen_agent_run)
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (compact) 52.dp else 56.dp)
            .then(if (compact) Modifier else Modifier.dividerBottom())
            .padding(start = if (compact) 4.dp else 16.dp, end = if (compact) 12.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
    ) {
        StudioBackButton(stringResource(Res.string.solve_back), onClick = { onUiEvent(AgentRunUiEvent.Back) })
        Text(
            title,
            style = if (compact) CounterproofTypography.titlePhone else CounterproofTypography.titleDesktop,
            color = CounterproofColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (!compact && header != null) ModePill(state, header)
        Spacer(Modifier.weight(1f))
        // The page `?` leads the wide actions (Export, Open Counterexample); on Compact it sits flush right alone.
        PageGuideButton(GuidePage.AgentRun)
        if (!compact && header != null) {
            if (state.isDesktop) {
                TonalPillButton(
                    stringResource(Res.string.agent_run_export),
                    { onUiEvent(AgentRunUiEvent.ExportRecording) },
                    Modifier.testTag(AgentRunTags.EXPORT),
                    enabled = state.canExport,
                    height = 40.dp,
                )
            }
            if (state.canOpenWitness) {
                PrimaryPillButton(
                    stringResource(Res.string.agent_run_open_witness),
                    { onUiEvent(AgentRunUiEvent.OpenWitness) },
                    Modifier.testTag(AgentRunTags.OPEN_WITNESS),
                    enabled = !state.running,
                )
            }
        }
    }
}

/** Phone: the model pill, then the one warm-white `Open Counterexample` (and Export on a desktop-sized phone window). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactActions(state: AgentRunUiState, header: AgentRunHeaderUi, onUiEvent: (AgentRunUiEvent) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ModePill(state, header)
        if (header.deidentified) MetaPill(stringResource(Res.string.agent_run_deidentified))
    }
    if (state.isDesktop) {
        TonalPillButton(
            stringResource(Res.string.agent_run_export),
            { onUiEvent(AgentRunUiEvent.ExportRecording) },
            Modifier.fillMaxWidth().testTag(AgentRunTags.EXPORT),
            enabled = state.canExport,
            height = 40.dp,
        )
    }
    if (state.canOpenWitness) {
        PrimaryPillButton(
            stringResource(Res.string.agent_run_open_witness),
            { onUiEvent(AgentRunUiEvent.OpenWitness) },
            Modifier.fillMaxWidth().testTag(AgentRunTags.OPEN_WITNESS),
            enabled = !state.running,
        )
    }
}

@Composable
private fun ColumnScope.LeftColumn(state: AgentRunUiState, header: AgentRunHeaderUi, onUiEvent: (AgentRunUiEvent) -> Unit, inputColumns: Int) {
    ErrorNotice(state)
    Column(
        Modifier
            .fillMaxWidth()
            .tourAnchor(TourAnchorId.AgentGraph)
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Overline(stringResource(Res.string.agent_run_graph_title))
        StrategyGraphView(
            activeNode = state.activeNode,
            visitedNodes = state.visitedNodes,
            running = state.running,
            reduceMotion = state.reduceMotion,
        )
    }
    ReplayBar(state, header, onUiEvent)
    InputsTried(state.probes, inputColumns)
}

/**
 * A calm coral-tinted notice for the run's error or its latest error note, formatted by
 * [AgentTranscriptFormatter.formatError] (never raw JSON); the raw text sits behind `Details ▾`.
 */
@Composable
private fun ErrorNotice(state: AgentRunUiState) {
    val raw = state.error ?: state.transcript.lastOrNull { it is AgentTranscriptItemUi.StatusNote && it.isError }?.let { (it as AgentTranscriptItemUi.StatusNote).text }
    if (raw.isNullOrBlank()) return
    val formatted = remember(raw) { AgentTranscriptFormatter.formatError(raw) }
    var open by rememberSaveable(raw) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.errorTint)
            .semantics(mergeDescendants = true) {
                contentDescription = "Agent run error"
                stateDescription = formatted.headline + " · " + formatted.summary
                liveRegion = LiveRegionMode.Polite
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(formatted.headline, style = CounterproofTypography.uiLabel, color = CounterproofColors.error, maxLines = 1)
            Text(formatted.summary, style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary, modifier = Modifier.weight(1f))
            Text(
                stringResource(if (open) Res.string.agent_run_details_hide else Res.string.agent_run_details_show),
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textSecondary,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { open = !open }
                    .testTag(AgentRunTags.ERROR_DETAILS)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        if (open) Text(formatted.details, style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary)
    }
}

@Composable
private fun ReplayBar(state: AgentRunUiState, header: AgentRunHeaderUi, onUiEvent: (AgentRunUiEvent) -> Unit) {
    val text = state.reproductionText ?: when {
        state.running && header.isReplay -> stringResource(Res.string.agent_run_checking)

        state.replayVerified == true -> stringResource(Res.string.agent_run_verified_last)

        state.replayVerified == false -> stringResource(Res.string.agent_run_stale_last)

        !header.isReplay && header.runId != null && !header.bundled && state.activeNode != null ->
            stringResource(Res.string.agent_run_live_recorded, maxOf(state.toolCalls, header.toolCalls))

        else -> stringResource(Res.string.agent_run_not_replayed)
    }
    val allGood = (state.replayChecks > 0 && state.reproduced == state.replayChecks) || (state.replayChecks == 0 && state.replayVerified == true)
    val differs = (state.replayChecks > 0 && state.reproduced < state.replayChecks && !state.running) || state.replayVerified == false
    Column(
        Modifier
            .fillMaxWidth()
            .tourAnchor(TourAnchorId.AgentReplayBar)
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.semantics(mergeDescendants = true) {
                contentDescription = "Reproduction summary"
                stateDescription = text
                liveRegion = LiveRegionMode.Polite
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                allGood -> Text("✓", style = CounterproofTypography.uiLabel, color = CounterproofColors.solved)
                differs -> Text("✗", style = CounterproofTypography.uiLabel, color = CounterproofColors.closenessHot)
            }
            Text(text, style = CounterproofTypography.uiBody, color = if (allGood) CounterproofColors.textPrimary else CounterproofColors.textSecondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.running) {
                TonalPillButton(stringResource(Res.string.agent_run_stop), { onUiEvent(AgentRunUiEvent.Stop) }, Modifier.testTag(AgentRunTags.STOP), height = 36.dp)
            } else {
                TonalPillButton(
                    stringResource(Res.string.agent_run_replay),
                    { onUiEvent(AgentRunUiEvent.Replay) },
                    Modifier.testTag(AgentRunTags.REPLAY),
                    enabled = state.canReplay,
                    height = 36.dp,
                )
            }
            if (state.canRunLive) {
                TonalPillButton(
                    stringResource(Res.string.agent_run_run_live),
                    { onUiEvent(AgentRunUiEvent.RunLive) },
                    Modifier.testTag(AgentRunTags.RUN_LIVE),
                    enabled = !state.running,
                    height = 36.dp,
                )
            }
        }
        val calls = maxOf(header.toolCalls, state.toolCalls)
        val stats = buildList {
            add(stringResource(Res.string.agent_run_calls, header.llmCalls, calls))
            if (header.inputTokens != null && header.outputTokens != null) {
                add(stringResource(Res.string.agent_run_tokens, grouped(header.inputTokens), grouped(header.outputTokens)))
            }
            if (header.durationMs > 0) add(seconds(header.durationMs))
            if (header.bundled) add(stringResource(Res.string.agent_run_bundled))
        }
        Text(stats.joinToString(" · "), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
    }
}

@Composable
private fun InputsTried(probes: List<AgentProbeUi>, columns: Int) {
    val splits = probes.count { it.split }
    val summary = stringResource(Res.string.agent_run_probes_summary, probes.size, splits)
    Column(
        Modifier.fillMaxWidth().tourAnchor(TourAnchorId.AgentProbes).semantics {
            contentDescription = "Inputs tried"
            stateDescription = summary
        },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Overline(stringResource(Res.string.agent_run_probes_title) + if (probes.isEmpty()) "" else " · $summary")
        if (probes.isEmpty()) {
            EmptyNote(stringResource(Res.string.agent_run_probes_empty))
        } else {
            probes.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { InputCard(it, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun InputCard(probe: AgentProbeUi, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (probe.split) CounterproofColors.solvedTint else CounterproofColors.bgSurface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (probe.split) {
            Text("✓ " + stringResource(Res.string.agent_run_probe_found, probe.ordinal), style = CounterproofTypography.uiLabel.copy(fontSize = 12.sp), color = CounterproofColors.solved, maxLines = 1)
        } else {
            Text("#${probe.ordinal}", style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
        }
        Text(probe.probeText, style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ClosenessBar(
            fraction = if (probe.split) 1f else probe.proximity,
            contentDescription = "Input ${probe.ordinal} closeness",
            modifier = Modifier.height(3.dp),
            animate = false,
        )
    }
}

@Composable
private fun TranscriptHeader(state: AgentRunUiState, header: AgentRunHeaderUi) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Overline(stringResource(Res.string.agent_run_transcript_title), Modifier.weight(1f))
        val calls = maxOf(header.toolCalls, state.toolCalls)
        val meta = if (header.durationMs > 0) {
            stringResource(Res.string.agent_run_transcript_meta, calls, seconds(header.durationMs))
        } else {
            stringResource(Res.string.agent_run_calls, header.llmCalls, calls)
        }
        Text(meta, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
    }
}

/**
 * The Explainer AI's verified report: an inset mint bar, the root-cause line, the plain summary, the suggested fix and
 * the evidence, each row a link ([AgentRunUiEvent.OpenEvidence]) that opens the counterexample's trace at that step.
 */
@Composable
private fun ReportCard(report: AgentDetectiveReport, onUiEvent: (AgentRunUiEvent) -> Unit) {
    AccentCard(
        modifier = Modifier
            .semantics { contentDescription = "AI explanation" }
            .testTag(AgentRunTags.REPORT),
        accent = CounterproofColors.solved,
        contentPadding = PaddingValues(start = 14.dp, end = 18.dp, top = 16.dp, bottom = 16.dp),
    ) {
        Overline(stringResource(Res.string.agent_run_report_title))
        Text(stringResource(Res.string.agent_run_report_root_line, report.rootCauseLine), style = CounterproofTypography.uiLabel, color = CounterproofColors.rootCause)
        Text(rememberAgentProse(report.summary), style = CounterproofTypography.bodySpecDesktop, color = CounterproofColors.textPrimary)
        Spacer(Modifier.height(4.dp))
        Overline(stringResource(Res.string.agent_run_report_fix))
        Text(rememberAgentProse(report.suggestedFix), style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary)
        Spacer(Modifier.height(4.dp))
        Overline(stringResource(Res.string.agent_run_report_evidence))
        report.evidence.forEach { item -> EvidenceRow(item, onUiEvent) }
    }
}

@Composable
private fun EvidenceRow(item: AgentEvidenceItem, onUiEvent: (AgentRunUiEvent) -> Unit) {
    val where = stringResource(Res.string.agent_run_evidence_row, item.step, item.line)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CounterproofColors.bgRail)
            .clickable(role = Role.Button) { onUiEvent(AgentRunUiEvent.OpenEvidence(item.step)) }
            .semantics(mergeDescendants = true) { contentDescription = "Evidence step ${item.step}" }
            .testTag(AgentRunTags.evidence(item.step))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(where, style = CounterproofTypography.uiCaption, color = CounterproofColors.buggyAccent, maxLines = 1)
        Text(rememberAgentProse(item.claim), style = CounterproofTypography.uiBody, color = CounterproofColors.textPrimary)
    }
}

/** A Puzzle Creator run's accepted options, each with its code behind a show / hide toggle. */
@Composable
private fun VariantsCard(variants: List<AgentSubmittedVariant>) {
    var expanded by remember { mutableStateOf(emptySet<Int>()) }
    val title = stringResource(Res.string.agent_run_variants_title, variants.size)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CounterproofColors.bgSurface)
            .semantics {
                contentDescription = "Puzzle Creator options"
                stateDescription = title
            }
            .testTag(AgentRunTags.VARIANTS)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Overline(title)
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
private fun TranscriptItem(item: AgentTranscriptItemUi) {
    when (item) {
        is AgentTranscriptItemUi.ModelTurn -> Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CounterproofColors.bgSurface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(Res.string.agent_run_turn, item.index), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1)
            val prose = rememberAgentProse(item.text)
            Text(prose, style = CounterproofTypography.bodySpecDesktop, color = CounterproofColors.textPrimary)
        }

        is AgentTranscriptItemUi.ToolCall -> ToolCallCard(item)

        is AgentTranscriptItemUi.StatusNote -> if (item.isError) {
            val formatted = remember(item.text) { AgentTranscriptFormatter.formatError(item.text) }
            Text(
                formatted.headline + " · " + formatted.summary,
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            )
        } else {
            Text(
                item.text,
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textMuted,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * A structured tool call on an inset `bgRail` card: the human title pill (`Ran Input`), the argument summary in
 * JetBrains Mono, the reproduction status and the result summary; a mint inset bar marks a call that found the bug or
 * was accepted. The recorded previews stay behind the opt-in `Raw ▾` toggle.
 */
@Composable
private fun ToolCallCard(item: AgentTranscriptItemUi.ToolCall) {
    val formatted = remember(item.tool, item.argsPreview, item.resultPreview) {
        AgentTranscriptFormatter.formatToolCall(item.tool, item.argsPreview, item.resultPreview)
    }
    var raw by rememberSaveable(item.ordinal) { mutableStateOf(false) }
    val (status, statusColor) = when {
        item.pending -> stringResource(Res.string.agent_run_tool_pending) to CounterproofColors.buggyAccent
        item.reproduced == true -> "✓ " + stringResource(Res.string.agent_run_tool_reproduced) to CounterproofColors.solved
        item.reproduced == false -> "✗ " + stringResource(Res.string.agent_run_tool_differs) to CounterproofColors.closenessHot
        else -> "" to CounterproofColors.textMuted
    }
    val tint: Color = when (formatted.tone) {
        ToolCallTone.Found -> CounterproofColors.solved
        ToolCallTone.Rejected -> CounterproofColors.error
        ToolCallTone.Neutral -> CounterproofColors.buggyAccent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.bgRail)
            .semantics(mergeDescendants = true) {
                contentDescription = "Tool call ${item.ordinal}"
                stateDescription = formatted.title + " · " + formatted.argsSummary
            },
    ) {
        if (formatted.tone == ToolCallTone.Found) {
            Box(
                Modifier
                    .padding(start = 10.dp, top = 12.dp, bottom = 12.dp)
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(CounterproofColors.solved),
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(formatted.title, tint)
                Text(
                    formatted.argsSummary,
                    style = CounterproofTypography.codeInline,
                    color = CounterproofColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (status.isNotEmpty()) Text(status, style = CounterproofTypography.uiCaption, color = statusColor, maxLines = 1)
                Text(
                    stringResource(if (raw) Res.string.agent_run_raw_hide else Res.string.agent_run_raw_show),
                    style = CounterproofTypography.uiCaption,
                    color = CounterproofColors.textMuted,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { raw = !raw }
                        .testTag(AgentRunTags.raw(item.ordinal))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            formatted.resultSummary?.let { Text(it, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary) }
            if (raw) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CounterproofColors.bgCanvas)
                        .semantics(mergeDescendants = true) { contentDescription = "Raw tool call ${item.ordinal}" }
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("#${item.ordinal} ${item.tool} ${formatted.rawArgs}", style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary)
                    formatted.rawResult?.let { Text("→ $it", style = CounterproofTypography.codeInline, color = CounterproofColors.textSecondary) }
                }
            }
        }
    }
}

@Composable
private fun FinishedLine(state: AgentRunUiState) {
    val outcome = state.outcome ?: return
    if (state.running) return
    val verified = state.replayVerified == true || (state.replayChecks > 0 && state.reproduced == state.replayChecks)
    Text(
        stringResource(if (verified) Res.string.agent_run_finished_verified else Res.string.agent_run_finished, outcomeLabel(outcome)),
        style = CounterproofTypography.uiCaption,
        color = CounterproofColors.textMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    )
}

@Composable
private fun CenterNote(text: String, isError: Boolean) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = CounterproofTypography.uiBody,
            color = if (isError) CounterproofColors.error else CounterproofColors.textSecondary,
            modifier = Modifier.semantics { contentDescription = if (isError) "Agent run error" else "Agent run loading" },
        )
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, modifier = Modifier.padding(vertical = 2.dp), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted)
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
    CounterproofPreviewTheme {
        AgentRunScreen(uiState = AgentRunPreviewData.replaying, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1376, heightDp = 900)
@Composable
private fun AgentRunScreenDesktopPreview() {
    CounterproofPreviewTheme {
        AgentRunScreen(uiState = AgentRunPreviewData.desktopStored, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@Composable
private fun AgentRunScreenDetectivePreview() {
    CounterproofPreviewTheme {
        AgentRunScreen(uiState = AgentRunPreviewData.detectiveReport, onUiEvent = {}, windowClass = AppWindowClass.Compact)
    }
}

@Preview(widthDp = 1376, heightDp = 900)
@Composable
private fun AgentRunScreenFoundryPreview() {
    CounterproofPreviewTheme {
        AgentRunScreen(uiState = AgentRunPreviewData.foundryRun, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview(widthDp = 1376, heightDp = 900)
@Composable
private fun AgentRunScreenRateLimitPreview() {
    CounterproofPreviewTheme {
        AgentRunScreen(uiState = AgentRunPreviewData.rateLimited, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

@Preview
@StoreScreenshot(device = StoreDevice.ANDROID_TABLET_10, locale = "en", tag = "10-agent")
@Composable
private fun AgentRunStoreScreenshot_Tablet_en() {
    CounterproofPreviewTheme {
        AgentRunScreen(uiState = AgentRunPreviewData.verifiedReplay, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
    }
}

/** The AI telemetry stage a strategy node sounds as; null for none. */
internal fun aiStageOf(node: String?): AiStage? = when (node) {
    StrategyGraphNodes.ASK_MODEL -> AiStage.Plan
    StrategyGraphNodes.NUDGE -> AiStage.Probe
    StrategyGraphNodes.RUN_TOOLS -> AiStage.Run
    StrategyGraphNodes.RETURN_RESULTS -> AiStage.Shrink
    StrategyGraphNodes.FINISH -> AiStage.Prove
    else -> null
}
