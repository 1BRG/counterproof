package dev.counterproof.app.presentation.screens.lab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.ai.provider.AiProviderConfig
import dev.counterproof.app.ai.provider.toProviderConfig
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentRun
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.CaseSummary
import dev.counterproof.app.presentation.screens.settings.SettingsViewModel
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The Lab (blueprint Section 7.1): the configured AI provider, the Adversary launcher with its case selector, the
 * bundled and own agent runs (newest first, with case titles), and the tools shelf.
 *
 * The selected case defaults to the case open on the Bench (when installed), else `longest-run`, else the first case;
 * a pick from the selector wins. Opening a run, starting the Adversary and opening Settings are [LabEffect]s for the
 * screen shell, as are opening the Foundry, Telemetry and (desktop only) Import & Thesis Export.
 */
class LabViewModel(
    runs: AgentRunRepository,
    private val settings: SettingsRepository,
    cases: CaseRepository,
    benchSession: BenchSessionHolder,
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
) : ViewModel() {
    private val picked = MutableStateFlow<String?>(null)
    private val note = MutableStateFlow<String?>(null)

    private val _effects = Channel<LabEffect>(Channel.BUFFERED)
    val effects: Flow<LabEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<LabUiState> = combine(
        combine(settings.settings, runs.observeAll(), cases.observeAll(), benchSession.openCaseId, picked) { app, allRuns, allCases, open, pick ->
            stateOf(app, allRuns, allCases, open, pick)
        },
        note,
    ) { state, message -> state.copy(message = message) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LabUiState(isDesktop = isDesktop))

    fun onUiEvent(event: LabUiEvent) {
        when (event) {
            is LabUiEvent.OpenRun -> _effects.trySend(LabEffect.OpenRun(event.runId))

            is LabUiEvent.CaseSelected -> {
                picked.value = event.caseId
                note.value = null
            }

            is LabUiEvent.StartAdversary -> {
                val state = uiState.value
                if (!state.loading && state.cases.any { it.id == event.caseId }) {
                    note.value = null
                    _effects.trySend(LabEffect.StartAdversary(event.caseId))
                } else {
                    note.value = PICK_A_CASE
                }
            }

            LabUiEvent.OpenSettings -> _effects.trySend(LabEffect.OpenSettings)

            // Model ids belong to one provider: the demo starts on its own (forced) model, as Settings does.
            LabUiEvent.EnableDemo -> viewModelScope.launch {
                settings.update { it.copy(ai = it.ai.copy(provider = AiProviderKind.DEMO, model = "")) }
            }

            LabUiEvent.OpenFoundry -> _effects.trySend(LabEffect.OpenFoundry)

            LabUiEvent.OpenTelemetry -> _effects.trySend(LabEffect.OpenTelemetry)

            LabUiEvent.OpenImport -> if (isDesktop) _effects.trySend(LabEffect.OpenImport)

            LabUiEvent.MessageShown -> note.value = null
        }
    }

    private fun stateOf(app: AppSettings?, allRuns: List<AgentRun>, allCases: List<CaseSummary>, open: String?, pick: String?): LabUiState {
        val options = allCases.map { LabCaseOptionUi(it.id, it.title, it.claim) }
        val ids = options.mapTo(HashSet()) { it.id }
        val selected = pick?.takeIf { it in ids }
            ?: open?.takeIf { it in ids }
            ?: DEFAULT_CASE.takeIf { it in ids }
            ?: options.firstOrNull()?.id
        val titles = allCases.associate { it.id to it.title }
        val shelf = allRuns.sortedWith(compareByDescending<AgentRun> { it.startedAt }.thenBy { it.id }).map { it.toUi(titles) }
        return LabUiState(
            loading = app == null,
            provider = app?.ai?.let { providerOf(it, isDesktop) } ?: LabProviderUi.ReplayOnly,
            cases = options,
            selectedCaseId = selected,
            bundledRuns = shelf.filter { it.bundled },
            myRuns = shelf.filterNot { it.bundled },
            isDesktop = isDesktop,
        )
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
        const val DEFAULT_CASE = "longest-run"
        const val PICK_A_CASE = "Pick a case to start the Adversary"

        /** The provider summary: configured only when a live run is possible on this platform. */
        fun providerOf(ai: AiSettings, isDesktop: Boolean): LabProviderUi {
            val config = ai.toProviderConfig(isDesktop)
            val configured = config !is AiProviderConfig.ReplayOnly
            return LabProviderUi(
                kind = ai.provider,
                providerLabel = SettingsViewModel.providerName(ai.provider),
                modelLabel = if (configured) config.modelId else "",
                configured = configured,
                deidentify = ai.deidentify,
            )
        }

        /** The run-card title of a Foundry run, whose draft case is never installed. */
        const val FOUNDRY_RUN_TITLE = "Foundry"

        private fun AgentRun.toUi(titles: Map<String, String>) = LabRunUi(
            id = id,
            agentKind = agentKind,
            caseId = caseId,
            // A Foundry run works on an unsaved draft (`foundry-draft`), not an installed case: it reads "Foundry".
            caseTitle = titles[caseId] ?: if (agentKind == AgentKind.FOUNDRY) FOUNDRY_RUN_TITLE else caseId,
            provider = provider,
            model = model,
            outcome = outcome,
            llmCalls = llmCalls,
            toolCalls = toolCalls,
            replayVerified = replayVerified,
            bundled = bundled,
            startedAt = startedAt,
        )
    }
}
