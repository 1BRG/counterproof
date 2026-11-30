package dev.counterproof.app.presentation.screens.lab

import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.engine.casefile.ClaimKind

/**
 * The AI provider as the Lab shows it. [configured] is false when agents can only replay (no provider, no key for the
 * chosen cloud provider, or Ollama off desktop); [modelLabel] is the model a live run would use.
 */
data class LabProviderUi(
    val kind: AiProviderKind,
    val providerLabel: String,
    val modelLabel: String,
    val configured: Boolean,
    val deidentify: Boolean,
) {
    companion object {
        val ReplayOnly = LabProviderUi(AiProviderKind.NONE, providerLabel = "None", modelLabel = "", configured = false, deidentify = true)
    }
}

/** One stored agent run on a Lab shelf. [replayVerified] is null until the run is replayed. */
data class LabRunUi(
    val id: String,
    val agentKind: AgentKind,
    val caseId: String,
    val caseTitle: String,
    val provider: String,
    val model: String,
    val outcome: AgentOutcome,
    val llmCalls: Int,
    val toolCalls: Int,
    val replayVerified: Boolean?,
    val bundled: Boolean,
    val startedAt: Long,
)

/** A case the Adversary can be started on. */
data class LabCaseOptionUi(
    val id: String,
    val title: String,
    val claim: ClaimKind,
)

/**
 * The Lab (blueprint Section 7.1): the AI provider, the Adversary launcher, bundled and own agent runs, and tools.
 * [message] is an inline note under the launcher (cleared by [LabUiEvent.MessageShown]).
 */
data class LabUiState(
    val loading: Boolean = true,
    val provider: LabProviderUi = LabProviderUi.ReplayOnly,
    val cases: List<LabCaseOptionUi> = emptyList(),
    val selectedCaseId: String? = null,
    val bundledRuns: List<LabRunUi> = emptyList(),
    val myRuns: List<LabRunUi> = emptyList(),
    val isDesktop: Boolean = false,
    val message: String? = null,
) {
    val selectedCase: LabCaseOptionUi? get() = cases.firstOrNull { it.id == selectedCaseId }
    val canStartAdversary: Boolean get() = !loading && selectedCase != null
}

sealed interface LabUiEvent {
    data class OpenRun(val runId: String) : LabUiEvent

    data class CaseSelected(val caseId: String) : LabUiEvent

    data class StartAdversary(val caseId: String) : LabUiEvent

    data object OpenFoundry : LabUiEvent

    data object OpenSettings : LabUiEvent

    /** Switches the AI provider to the contest demo server (no key needed). */
    data object EnableDemo : LabUiEvent

    data object OpenTelemetry : LabUiEvent

    /** Desktop only: data import and the thesis export. */
    data object OpenImport : LabUiEvent

    data object MessageShown : LabUiEvent
}

/** One-shot Lab effects: navigation, and snackbar messages for tools that are not wired yet. */
sealed interface LabEffect {
    data class OpenRun(val runId: String) : LabEffect

    data class StartAdversary(val caseId: String) : LabEffect

    data object OpenSettings : LabEffect

    data object OpenFoundry : LabEffect

    data object OpenTelemetry : LabEffect

    /** Desktop only: push Import & Thesis Export. */
    data object OpenImport : LabEffect

    data class Message(val text: String) : LabEffect
}
