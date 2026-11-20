package dev.counterproof.app.presentation.screens.agentrun

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.provider.AiProviderConfig
import dev.counterproof.app.ai.provider.toProviderConfig
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AgentRun
import dev.counterproof.app.domain.model.AgentRunDetail
import dev.counterproof.app.domain.usecase.RunAgentUseCase
import dev.counterproof.app.presentation.components.agent.StrategyGraphNodes
import dev.counterproof.app.presentation.components.builder.valueText
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One agent run (blueprint Section 7.1). With a [runId] it opens the stored or bundled run (header, recorded
 * transcript, outcome, last replay verdict, its witness) ready to Replay; with an empty [runId] and a [caseId] it starts
 * the Adversary on that case at once (live when a provider is set up, else [AgentRunner][dev.counterproof.app.ai.agents.AgentRunner]
 * replays the newest stored run of the case).
 *
 * Replay and Run live collect [RunAgentUseCase.run] and fold every [AgentEvent] into the state: the strategy graph's
 * active and visited nodes, the transcript, the probes tried and the reproduction count. Only one run plays at a time;
 * Stop cancels it. When a run finishes, the stored run is re-read so Export recording (desktop) and Open witness work
 * at once.
 */
class AgentRunViewModel(
    private val runId: String,
    caseId: String?,
    private val runAgent: RunAgentUseCase,
    private val runs: AgentRunRepository,
    private val cases: CaseRepository,
    private val witnesses: WitnessRepository,
    private val settings: SettingsRepository,
    private val benchSession: BenchSessionHolder,
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
) : ViewModel() {
    private val launchCaseId: String? = caseId?.takeIf { it.isNotBlank() }

    private val _uiState = MutableStateFlow(AgentRunUiState(isDesktop = isDesktop))
    val uiState: StateFlow<AgentRunUiState> = _uiState.asStateFlow()

    private val _effects = Channel<AgentRunEffect>(Channel.BUFFERED)
    val effects: Flow<AgentRunEffect> = _effects.receiveAsFlow()

    private var job: Job? = null

    init {
        viewModelScope.launch {
            settings.settings.filterNotNull().collect { app ->
                val live = app.ai.toProviderConfig(isDesktop) !is AiProviderConfig.ReplayOnly
                _uiState.update { it.copy(canRunLive = live, reduceMotion = app.reduceMotion) }
            }
        }
        when {
            runId.isNotBlank() -> viewModelScope.launch { openStored(runId) }
            launchCaseId != null -> viewModelScope.launch { launchLive(launchCaseId) }
            else -> _uiState.update { it.copy(loading = false, error = NO_RUN) }
        }
    }

    fun onUiEvent(event: AgentRunUiEvent) {
        when (event) {
            AgentRunUiEvent.Replay -> {
                val state = _uiState.value
                val id = state.header?.runId ?: return
                if (!state.canReplay) return
                start(AgentRequest.Replay(id), live = false)
            }

            AgentRunUiEvent.RunLive -> runLive()

            AgentRunUiEvent.Stop -> stop()

            AgentRunUiEvent.ExportRecording -> export()

            is AgentRunUiEvent.RecordingExported -> _uiState.update {
                it.copy(
                    message = when {
                        event.error != null -> "Could not save the recording: ${event.error}"
                        event.fileName != null -> "Saved ${event.fileName}"
                        else -> it.message
                    },
                )
            }

            AgentRunUiEvent.OpenWitness -> openWitness()

            AgentRunUiEvent.MessageShown -> _uiState.update { it.copy(message = null) }

            // The screen shell pops the route.
            AgentRunUiEvent.Back -> Unit
        }
    }

    // region Loading

    private suspend fun openStored(id: String) {
        runAgent.loadRunDetail(id).fold(
            onSuccess = { detail ->
                if (detail == null) {
                    _uiState.update { it.copy(loading = false, error = "Agent run $id was not found.") }
                } else {
                    val title = caseTitle(detail.run.caseId)
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = null,
                            header = headerOf(detail.run, title, isReplay = false),
                            transcript = storedTranscript(detail),
                            toolCalls = detail.run.toolCalls,
                            outcome = detail.run.outcome,
                            replayVerified = detail.run.replayVerified,
                            witnessId = detail.witnessId,
                        )
                    }
                }
            },
            onFailure = { e -> _uiState.update { it.copy(loading = false, error = e.message ?: "The agent run could not be read.") } },
        )
    }

    private suspend fun launchLive(caseId: String) {
        val title = caseTitle(caseId)
        _uiState.update { it.copy(loading = false, header = blankHeader(caseId, title)) }
        start(AgentRequest.Adversary(caseId), live = true)
    }

    private suspend fun caseTitle(caseId: String): String = cases.getCase(caseId).getOrNull()?.title ?: caseId

    // endregion

    // region Running

    private fun runLive() {
        val state = _uiState.value
        if (state.running) return
        if (!state.canRunLive) {
            _effects.trySend(AgentRunEffect.Message(NEEDS_PROVIDER))
            return
        }
        val caseId = state.header?.caseId?.takeIf { it.isNotBlank() } ?: launchCaseId ?: return
        _uiState.update { s ->
            s.copy(header = blankHeader(caseId, s.header?.caseTitle ?: caseId), witnessId = null, replayVerified = null)
        }
        start(AgentRequest.Adversary(caseId), live = true)
    }

    private fun start(request: AgentRequest, live: Boolean) {
        if (_uiState.value.running) return
        _uiState.update {
            it.copy(
                running = true,
                error = null,
                activeNode = null,
                visitedNodes = emptySet(),
                transcript = emptyList(),
                probes = emptyList(),
                reproduced = 0,
                replayChecks = 0,
                toolCalls = 0,
                outcome = null,
                header = it.header?.copy(isReplay = !live),
            )
        }
        job = viewModelScope.launch {
            try {
                runAgent.run(request).collect { onAgentEvent(it) }
            } finally {
                // A flow that ended without Finished / Failed (or was stopped) is no longer running.
                _uiState.update { if (it.running) it.copy(running = false) else it }
            }
        }
    }

    private fun stop() {
        if (!_uiState.value.running) return
        job?.cancel()
        job = null
        _uiState.update { it.copy(running = false, transcript = it.transcript + AgentTranscriptItemUi.StatusNote(STOPPED, isError = false)) }
    }

    private suspend fun onAgentEvent(event: AgentEvent) {
        when (event) {
            is AgentEvent.Started -> _uiState.update { s ->
                val base = s.header ?: blankHeader(launchCaseId.orEmpty(), launchCaseId.orEmpty())
                s.copy(
                    header = base.copy(
                        agentKind = AgentKind.fromId(event.agent) ?: base.agentKind,
                        provider = event.provider,
                        model = event.model,
                        isReplay = event.replay,
                    ),
                )
            }

            is AgentEvent.NodeEntered -> _uiState.update { it.copy(activeNode = event.node, visitedNodes = it.visitedNodes + event.node) }

            is AgentEvent.ModelTurn -> {
                val text = event.text?.trim().orEmpty()
                if (text.isNotEmpty()) _uiState.update { it.copy(transcript = it.transcript + AgentTranscriptItemUi.ModelTurn(event.index, text)) }
            }

            is AgentEvent.ToolCalled -> _uiState.update {
                it.copy(
                    transcript = it.transcript + AgentTranscriptItemUi.ToolCall(event.ordinal, event.tool, event.argsPreview, null, null, pending = true),
                    toolCalls = maxOf(it.toolCalls, event.ordinal),
                )
            }

            is AgentEvent.ToolReturned -> _uiState.update { s ->
                s.copy(
                    transcript = s.transcript.map { item ->
                        if (item is AgentTranscriptItemUi.ToolCall && item.ordinal == event.ordinal && item.pending) {
                            item.copy(resultPreview = event.preview, reproduced = event.reproduced, pending = false)
                        } else {
                            item
                        }
                    },
                    replayChecks = s.replayChecks + if (event.reproduced != null) 1 else 0,
                    reproduced = s.reproduced + if (event.reproduced == true) 1 else 0,
                )
            }

            is AgentEvent.ProbeTried -> _uiState.update {
                val text = event.probe.values.joinToString(", ") { value -> valueText(value) }
                it.copy(probes = it.probes + AgentProbeUi(it.probes.size + 1, text, event.split, event.proximity.coerceIn(0f, 1f)))
            }

            is AgentEvent.Finished -> {
                val outcome = AgentOutcome.entries.firstOrNull { it.name == event.outcome } ?: AgentOutcome.FAILED
                _uiState.update {
                    it.copy(
                        running = false,
                        activeNode = StrategyGraphNodes.FINISH,
                        visitedNodes = it.visitedNodes + StrategyGraphNodes.FINISH,
                        outcome = outcome,
                        toolCalls = event.toolCalls,
                        header = it.header?.copy(runId = event.runId),
                    )
                }
                refresh(event.runId)
            }

            is AgentEvent.Failed -> _uiState.update {
                it.copy(
                    running = false,
                    error = event.message,
                    transcript = it.transcript + AgentTranscriptItemUi.StatusNote(event.message, isError = true),
                )
            }
        }
    }

    /** Re-reads the stored run after it finished: metadata, the replay verdict and its witness. */
    private suspend fun refresh(id: String) {
        val run = runs.get(id).getOrNull() ?: return
        val witnessId = runAgent.witnessIdOf(run)
        val title = caseTitle(run.caseId)
        _uiState.update { s ->
            s.copy(
                header = headerOf(run, title, isReplay = s.header?.isReplay ?: false),
                replayVerified = run.replayVerified,
                witnessId = witnessId ?: s.witnessId,
            )
        }
    }

    // endregion

    // region Export and witness

    private fun export() {
        val state = _uiState.value
        if (!state.canExport) return
        val header = state.header ?: return
        val id = header.runId ?: return
        viewModelScope.launch {
            runAgent.exportRecordingJson(id).fold(
                onSuccess = { json -> _effects.send(AgentRunEffect.SaveRecordingFile(recordingFileName(header), json)) },
                onFailure = { e -> _effects.send(AgentRunEffect.Message("Could not export the recording: ${e.message ?: e::class.simpleName}")) },
            )
        }
    }

    private fun openWitness() {
        val state = _uiState.value
        if (!state.canOpenWitness) return
        viewModelScope.launch {
            val stored = state.witnessId?.takeIf { witnesses.get(it).getOrNull() != null }
            if (stored != null) {
                _effects.send(AgentRunEffect.OpenReplay(stored))
                return@launch
            }
            val caseId = state.header?.caseId?.takeIf { it.isNotBlank() } ?: launchCaseId
            if (caseId == null) {
                _effects.send(AgentRunEffect.Message(NO_WITNESS))
            } else {
                benchSession.open(caseId)
                _effects.send(AgentRunEffect.OpenCaseOnBench(caseId))
            }
        }
    }

    // endregion

    companion object {
        const val NO_RUN = "There is no agent run to show."
        const val STOPPED = "Stopped"
        const val NEEDS_PROVIDER = "Add an API key or an Ollama model in Settings to run the agent live."
        const val NO_WITNESS = "This run has no witness to open."

        /** `adversary-longest-run-claude-sonnet-5-5`: the suggested recording file name (FileKit adds `.json`). */
        fun recordingFileName(header: AgentRunHeaderUi): String {
            val raw = listOf(header.agentKind.id, header.caseId, header.model).filter { it.isNotBlank() }.joinToString("-")
            val slug = raw.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            return slug.ifEmpty { "agent-run" }
        }

        private fun blankHeader(caseId: String, title: String) = AgentRunHeaderUi(
            runId = null,
            agentKind = AgentKind.ADVERSARY,
            caseId = caseId,
            caseTitle = title,
            provider = "",
            model = "",
            isReplay = false,
            bundled = false,
            deidentified = false,
            llmCalls = 0,
            toolCalls = 0,
            inputTokens = null,
            outputTokens = null,
            durationMs = 0L,
        )

        private fun headerOf(run: AgentRun, title: String, isReplay: Boolean) = AgentRunHeaderUi(
            runId = run.id,
            agentKind = run.agentKind,
            caseId = run.caseId,
            caseTitle = title,
            provider = run.provider,
            model = run.model,
            isReplay = isReplay,
            bundled = run.bundled,
            deidentified = run.deidentified,
            llmCalls = run.llmCalls,
            toolCalls = run.toolCalls,
            inputTokens = run.inputTokens,
            outputTokens = run.outputTokens,
            durationMs = run.durationMs,
        )

        /** The recorded transcript: each turn's text, then its tool calls with the recorded result previews. */
        fun storedTranscript(detail: AgentRunDetail): List<AgentTranscriptItemUi> {
            val items = mutableListOf<AgentTranscriptItemUi>()
            var ordinal = 0
            for (turn in detail.turns) {
                turn.text?.trim()?.takeIf { it.isNotEmpty() }?.let { items += AgentTranscriptItemUi.ModelTurn(turn.index, it) }
                for (call in turn.toolCalls) {
                    ordinal++
                    val result = detail.toolResults.getOrNull(ordinal - 1)
                    items += AgentTranscriptItemUi.ToolCall(ordinal, call.tool, call.argsPreview, result?.preview, reproduced = null, pending = false)
                }
            }
            return items
        }
    }
}
