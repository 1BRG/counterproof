package dev.counterproof.app.presentation.screens.foundry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.FoundryAgent
import dev.counterproof.app.ai.provider.AiProviderConfig
import dev.counterproof.app.ai.provider.toProviderConfig
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.domain.model.AgentFoundrySeed
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.usecase.RunAgentUseCase
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.presentation.components.agent.StrategyGraphNodes
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi
import dev.counterproof.app.presentation.screens.settings.SettingsViewModel
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.extensions.nowEpochMillis
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

/**
 * The Foundry (blueprint Section 7.1): a person describes a function (statement, parameters, return type, Kite
 * contract) and the Foundry agent writes 2 to 7 distinct variants of it, live or, with no provider, by replaying the
 * recorded Foundry run. Two or more variants save as a new Arbitrate case (`CaseSource.FOUNDRY`) that opens on the Bench
 * and in Rulings, ready to fuzz and arbitrate.
 *
 * Start checks the form, compiles the contract as a 0-lane draft ([BenchEngine.compileFoundryDraft], off the main
 * thread) and then collects [RunAgentUseCase.run]; only one run plays at a time and Stop cancels it. Save as case
 * compiles the real case with [BenchEngine.compile] (two or more lanes) before it is installed, using the request the
 * run was made from (a replay's own recorded request), never later form edits.
 */
class FoundryViewModel(
    private val runAgent: RunAgentUseCase,
    private val cases: CaseRepository,
    private val settings: SettingsRepository,
    private val engine: BenchEngine,
    private val benchSession: BenchSessionHolder,
    private val engineDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
    private val clock: () -> Long = ::nowEpochMillis,
    private val newId: () -> String = { Uuid.random().toString() },
) : ViewModel() {
    private val _uiState = MutableStateFlow(FoundryPresets.initial)
    val uiState: StateFlow<FoundryUiState> = _uiState.asStateFlow()

    private val _effects = Channel<FoundryEffect>(Channel.BUFFERED)
    val effects: Flow<FoundryEffect> = _effects.receiveAsFlow()

    private var job: Job? = null

    /** Bumped by every start: identifies the newest run. */
    private var runToken = 0L

    /** The request the shown variants were written for (replaced by the recorded one after a replay). */
    private var runSeed: RunSeed? = null

    private data class RunSeed(val title: String, val statement: String, val schema: InputSchema, val contractSource: String)

    init {
        viewModelScope.launch {
            settings.settings.filterNotNull().collect { app ->
                val config = app.ai.toProviderConfig(isDesktop)
                val live = config !is AiProviderConfig.ReplayOnly
                val label = if (live) "${SettingsViewModel.providerName(app.ai.provider)} · ${config.modelId}" else ""
                _uiState.update { it.copy(canRunLive = live, providerLabel = label, reduceMotion = app.reduceMotion) }
            }
        }
    }

    fun onUiEvent(event: FoundryUiEvent) {
        when (event) {
            is FoundryUiEvent.PresetSelected -> edit { FoundryPresets.apply(event.preset, it) }

            is FoundryUiEvent.TitleChanged -> edit { it.copy(title = event.title, preset = FoundryPreset.Custom) }

            is FoundryUiEvent.StatementChanged -> edit { it.copy(statement = event.statement, preset = FoundryPreset.Custom) }

            FoundryUiEvent.AddParam -> edit { s ->
                if (s.params.size >= FoundryUiState.MAX_PARAMS) {
                    s
                } else {
                    s.copy(params = s.params + FoundryParamUi(freshName(s.params), FoundryParamKind.Int), preset = FoundryPreset.Custom)
                }
            }

            is FoundryUiEvent.RemoveParam -> edit { s ->
                if (s.params.size <= 1 || event.index !in s.params.indices) s else s.copy(params = s.params.filterIndexed { i, _ -> i != event.index }, preset = FoundryPreset.Custom)
            }

            is FoundryUiEvent.ParamNameChanged -> editParam(event.index) { it.copy(name = event.name) }

            is FoundryUiEvent.ParamKindChanged -> editParam(event.index) { it.copy(kind = event.kind) }

            is FoundryUiEvent.ReturnTypeChanged -> edit { it.copy(returnType = event.type, preset = FoundryPreset.Custom) }

            is FoundryUiEvent.ContractChanged -> edit { it.copy(contractSource = event.source, contractError = null, preset = FoundryPreset.Custom) }

            is FoundryUiEvent.CountChanged -> edit { it.copy(count = event.count.coerceIn(FoundryUiState.MIN_VARIANTS, FoundryUiState.MAX_VARIANTS)) }

            FoundryUiEvent.Start -> start()

            FoundryUiEvent.Stop -> stop()

            is FoundryUiEvent.ToggleVariant -> _uiState.update { s ->
                s.copy(variants = s.variants.map { if (it.lane == event.lane) it.copy(expanded = !it.expanded) else it })
            }

            FoundryUiEvent.SaveAsCase -> save()

            FoundryUiEvent.OpenSavedCase -> _uiState.value.savedCaseId?.let { _effects.trySend(FoundryEffect.OpenRulings(it)) }

            FoundryUiEvent.OpenRunDetail -> _uiState.value.runId?.takeIf { !_uiState.value.running }?.let { _effects.trySend(FoundryEffect.OpenAgentRun(it)) }

            FoundryUiEvent.MessageShown -> _uiState.update { it.copy(message = null) }

            // The screen shell pops the route.
            FoundryUiEvent.Back -> Unit
        }
    }

    /** Form edits are ignored while a run plays or a case is being saved. */
    private fun edit(transform: (FoundryUiState) -> FoundryUiState) {
        _uiState.update { if (it.running || it.saving) it else transform(it).copy(error = null) }
    }

    private fun editParam(index: Int, transform: (FoundryParamUi) -> FoundryParamUi) = edit { s ->
        if (index !in s.params.indices) s else s.copy(params = s.params.mapIndexed { i, p -> if (i == index) transform(p) else p }, preset = FoundryPreset.Custom)
    }

    // region Running

    private fun start() {
        val form = _uiState.value
        if (!form.canStart) return
        problemOf(form)?.let { problem ->
            _uiState.update { it.copy(error = problem) }
            return
        }
        val seed = RunSeed(form.title.trim(), form.statement.trim(), form.schema(), form.contractSource)
        // Running from here on, so a second Start cannot slip in while the contract compiles.
        _uiState.update { it.copy(running = true, error = null, contractError = null, message = null) }
        // Only the newest run may clear `running`: a stopped run's `finally` runs on a later dispatch, possibly after a
        // new Start in the same frame, and must not mark that new run as stopped.
        val token = ++runToken
        job = viewModelScope.launch {
            try {
                val spec = FoundryAgent.draftSpec(seed.title, seed.statement, seed.schema, seed.contractSource)
                val draft = withContext(engineDispatcher) { engine.compileFoundryDraft(spec) }
                if (draft is CompileOutcome.Failure) {
                    val diagnostics = draft.diagnostics.take(MAX_CONTRACT_DIAGNOSTICS).joinToString("\n")
                    _uiState.update { it.copy(running = false, contractError = diagnostics) }
                    return@launch
                }
                runSeed = seed
                _uiState.update {
                    it.copy(
                        activeNode = null,
                        visitedNodes = emptySet(),
                        transcript = emptyList(),
                        variants = emptyList(),
                        runId = null,
                        savedCaseId = null,
                        model = "",
                    )
                }
                val request = AgentRequest.Foundry(seed.statement, seed.schema, seed.contractSource, form.count, seed.title, form.returnType)
                runAgent.run(request).collect { onAgentEvent(it) }
            } finally {
                // A flow that ended without Finished / Failed (or was stopped) is no longer running.
                if (token == runToken) _uiState.update { if (it.running) it.copy(running = false) else it }
            }
        }
    }

    private fun stop() {
        if (!_uiState.value.running) return
        job?.cancel()
        job = null
        _uiState.update { it.copy(running = false, message = STOPPED, transcript = it.transcript + AgentTranscriptItemUi.StatusNote(STOPPED, isError = false)) }
    }

    private suspend fun onAgentEvent(event: AgentEvent) {
        when (event) {
            is AgentEvent.Started -> _uiState.update { s ->
                val note = if (event.replay) listOf(AgentTranscriptItemUi.StatusNote(REPLAYING, isError = false)) else emptyList()
                s.copy(model = event.model, transcript = s.transcript + note)
            }

            is AgentEvent.NodeEntered -> _uiState.update { it.copy(activeNode = event.node, visitedNodes = it.visitedNodes + event.node) }

            is AgentEvent.ModelTurn -> {
                val text = event.text?.trim().orEmpty()
                if (text.isNotEmpty()) _uiState.update { it.copy(transcript = it.transcript + AgentTranscriptItemUi.ModelTurn(event.index, text)) }
            }

            is AgentEvent.ToolCalled -> _uiState.update {
                it.copy(transcript = it.transcript + AgentTranscriptItemUi.ToolCall(event.ordinal, event.tool, event.argsPreview, null, null, pending = true))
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
                )
            }

            is AgentEvent.VariantSubmitted -> _uiState.update { s ->
                val variant = FoundryVariantUi(event.lane, event.label, event.rationale, event.source)
                s.copy(variants = (s.variants.filterNot { it.lane == event.lane } + variant).sortedBy { it.lane })
            }

            is AgentEvent.Finished -> {
                val outcome = AgentOutcome.entries.firstOrNull { it.name == event.outcome } ?: AgentOutcome.FAILED
                // The recorded request is adopted while the run still counts as running: Save is enabled only once the
                // request it will save is the one the variants were written for.
                adoptRecordedSeed(event.runId)
                _uiState.update {
                    it.copy(
                        running = false,
                        activeNode = StrategyGraphNodes.FINISH,
                        visitedNodes = it.visitedNodes + StrategyGraphNodes.FINISH,
                        runId = event.runId,
                        message = if (outcome == AgentOutcome.VARIANTS) "${it.variants.size} options ready" else "The Puzzle Creator stopped: ${outcome.name.lowercase()}",
                    )
                }
            }

            is AgentEvent.Failed -> _uiState.update {
                it.copy(running = false, error = event.message, transcript = it.transcript + AgentTranscriptItemUi.StatusNote(event.message, isError = true))
            }

            is AgentEvent.ProbeTried, is AgentEvent.ReportSubmitted -> Unit
        }
    }

    /**
     * After a run, the stored recording's request becomes the one Save uses. A replay (no provider) may have replayed a
     * Foundry run of another statement: the form then shows that request, so what is saved is what is shown.
     */
    private suspend fun adoptRecordedSeed(runId: String) {
        val seed = runAgent.loadRunDetail(runId).getOrNull()?.foundrySeed ?: return
        val current = runSeed
        runSeed = RunSeed(seed.title, seed.statement, seed.schema, seed.contractSource)
        if (current != null && current.statement == seed.statement && current.schema == seed.schema && current.contractSource == seed.contractSource) return
        _uiState.update { it.withSeed(seed) }
    }

    // endregion

    // region Saving

    private fun save() {
        val state = _uiState.value
        state.savedCaseId?.let {
            _effects.trySend(FoundryEffect.OpenRulings(it))
            return
        }
        if (!state.canSave) return
        val seed = runSeed ?: RunSeed(state.title.trim(), state.statement.trim(), state.schema(), state.contractSource)
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val caseId = caseIdFor(seed.title)
            val spec = FoundryAgent.draftSpec(
                title = seed.title.ifBlank { AgentRequest.Foundry.DEFAULT_TITLE },
                statement = seed.statement,
                schema = seed.schema,
                contractSource = seed.contractSource,
                lanes = state.variants.sortedBy { it.lane }.map { it.label to it.source },
                id = caseId,
            )
            val compiled = withContext(engineDispatcher) { engine.compile(spec) }
            if (compiled is CompileOutcome.Failure) {
                val reason = compiled.diagnostics.take(MAX_CONTRACT_DIAGNOSTICS).joinToString("; ")
                _uiState.update { it.copy(saving = false, error = "$CANNOT_SAVE $reason") }
                return@launch
            }
            val origin = AGENT_ORIGIN_PREFIX + state.model.ifBlank { FoundryAgent.NAME }
            cases.install(spec, CaseSource.FOUNDRY, corpusVersion = 0, sortOrder = SORT_ORDER, createdAt = clock(), laneOrigin = origin).fold(
                onSuccess = {
                    benchSession.open(caseId)
                    _uiState.update { it.copy(saving = false, savedCaseId = caseId, message = "Saved ${spec.manifest.title} as an Arbitrate case") }
                    _effects.send(FoundryEffect.OpenRulings(caseId))
                },
                onFailure = { e -> _uiState.update { it.copy(saving = false, error = "$CANNOT_SAVE ${e.message ?: e::class.simpleName}") } },
            )
        }
    }

    /** `foundry-merge-intervals-3f9a1c`: a slug of the title and six characters of a fresh id. */
    private fun caseIdFor(title: String): String {
        val slug = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(MAX_SLUG).trim('-').ifEmpty { "case" }
        val short = newId().lowercase().filter { it.isLetterOrDigit() }.take(SHORT_ID).ifEmpty { "0" }
        return "foundry-$slug-$short"
    }

    // endregion

    companion object {
        const val STOPPED = "Stopped"
        const val REPLAYING = "No AI provider is set up: replaying the recorded Foundry run."
        const val NEED_TITLE = "Give the case a title."
        const val NEED_STATEMENT = "Describe what solve must do."
        const val NEED_CONTRACT = "Write the contract: fun contract with the parameters, in order."
        const val BAD_PARAMS = "Parameter names must be distinct identifiers, such as a or intervals."
        const val CANNOT_SAVE = "The variants could not be saved as a case:"
        const val AGENT_ORIGIN_PREFIX = "AGENT:"
        const val SORT_ORDER = 1000
        private const val MAX_CONTRACT_DIAGNOSTICS = 5
        private const val MAX_SLUG = 32
        private const val SHORT_ID = 6
        private val IDENTIFIER = Regex("[A-Za-z_][A-Za-z0-9_]*")

        /** The first thing missing from the form, or null when Start may go ahead. */
        fun problemOf(state: FoundryUiState): String? {
            val names = state.params.map { it.name.trim() }
            return when {
                state.title.isBlank() -> NEED_TITLE
                state.statement.isBlank() -> NEED_STATEMENT
                names.isEmpty() || names.any { !IDENTIFIER.matches(it) } || names.toSet().size != names.size -> BAD_PARAMS
                state.contractSource.isBlank() -> NEED_CONTRACT
                else -> null
            }
        }

        private fun freshName(params: List<FoundryParamUi>): String {
            val taken = params.map { it.name }.toSet()
            return (1..FoundryUiState.MAX_PARAMS + 1).map { "p$it" }.first { it !in taken }
        }

        /** The kind that best shows a recorded schema type (bounds come from the recording, not the kind). */
        fun kindOf(type: ParamType): FoundryParamKind = when (type) {
            is ParamType.IntP -> FoundryParamKind.Int
            is ParamType.LongP -> FoundryParamKind.Long
            ParamType.BoolP -> FoundryParamKind.Boolean
            is ParamType.StrP -> FoundryParamKind.String
            is ParamType.IntArrP, is ParamType.LongArrP -> FoundryParamKind.IntArray
            is ParamType.IntervalsP -> FoundryParamKind.Intervals
            is ParamType.TreeP -> FoundryParamKind.Tree
            is ParamType.GraphP -> FoundryParamKind.Graph
        }

        private fun FoundryUiState.withSeed(seed: AgentFoundrySeed): FoundryUiState = copy(
            preset = FoundryPreset.Custom,
            title = seed.title,
            statement = seed.statement,
            params = seed.schema.params.map { FoundryParamUi(it.name, kindOf(it.type)) },
            returnType = seed.returnType ?: returnType,
            contractSource = seed.contractSource,
            count = seed.count.coerceIn(FoundryUiState.MIN_VARIANTS, FoundryUiState.MAX_VARIANTS),
        )
    }
}
