package dev.counterproof.app.presentation.screens.agentrun

import dev.counterproof.app.domain.model.AgentDetectiveReport
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AgentSubmittedVariant

/**
 * Who ran what: [runId] is null until a fresh live run is stored. [isReplay] is true while (or after) the run is
 * replayed through the recording.
 */
data class AgentRunHeaderUi(
    val runId: String?,
    val agentKind: AgentKind,
    val caseId: String,
    val caseTitle: String,
    val provider: String,
    val model: String,
    val isReplay: Boolean,
    val bundled: Boolean,
    val deidentified: Boolean,
    val llmCalls: Int,
    val toolCalls: Int,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val durationMs: Long,
)

/** One row of the run transcript. */
sealed interface AgentTranscriptItemUi {
    data class ModelTurn(val index: Int, val text: String) : AgentTranscriptItemUi

    /** Tool call [ordinal]: [pending] until it returns; [reproduced] is null for live and stored rows. */
    data class ToolCall(
        val ordinal: Int,
        val tool: String,
        val argsPreview: String,
        val resultPreview: String?,
        val reproduced: Boolean?,
        val pending: Boolean,
    ) : AgentTranscriptItemUi

    data class StatusNote(val text: String, val isError: Boolean) : AgentTranscriptItemUi
}

/** A probe the agent ran, with whether it split the lanes and its proximity in `[0, 1]`. */
data class AgentProbeUi(
    val ordinal: Int,
    val probeText: String,
    val split: Boolean,
    val proximity: Float,
)

/**
 * The agent run screen (blueprint Section 7.1): the header, the live Koog strategy graph ([activeNode] and
 * [visitedNodes]), the transcript, the probes tried, the reproduction check of a replay ([reproduced] of
 * [replayChecks] tool results), for the Detective its verified [report] (lines as the Bench shows them) and, for the
 * Foundry, its accepted [variants] in lane order.
 * [witnessId] is the witness the run stored (Adversary) or examined (Detective), when it is stored on this device.
 */
data class AgentRunUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val header: AgentRunHeaderUi? = null,
    val activeNode: String? = null,
    val visitedNodes: Set<String> = emptySet(),
    val transcript: List<AgentTranscriptItemUi> = emptyList(),
    val probes: List<AgentProbeUi> = emptyList(),
    val reproduced: Int = 0,
    val replayChecks: Int = 0,
    val toolCalls: Int = 0,
    val replayVerified: Boolean? = null,
    val outcome: AgentOutcome? = null,
    val running: Boolean = false,
    val canRunLive: Boolean = false,
    val witnessId: String? = null,
    val report: AgentDetectiveReport? = null,
    val variants: List<AgentSubmittedVariant> = emptyList(),
    val isDesktop: Boolean = false,
    val reduceMotion: Boolean = false,
    val message: String? = null,
) {
    val canReplay: Boolean get() = !running && header?.runId != null

    /** Recording export is desktop only (blueprint Section 7.1). */
    val canExport: Boolean get() = isDesktop && !running && header?.runId != null

    val canOpenWitness: Boolean
        get() = witnessId != null || (header?.caseId?.isNotBlank() == true && outcome == AgentOutcome.WITNESS)

    /** "12 of 12 tool results reproduced" once a replay has checked any tool result, else null. */
    val reproductionText: String? get() = if (replayChecks > 0) "$reproduced of $replayChecks tool results reproduced" else null
}

sealed interface AgentRunUiEvent {
    data object Replay : AgentRunUiEvent

    data object RunLive : AgentRunUiEvent

    data object Stop : AgentRunUiEvent

    /** Desktop only: save the recording as JSON. */
    data object ExportRecording : AgentRunUiEvent

    /** The screen shell's file saver finished: [fileName] when saved, [error] when writing failed, both null when cancelled. */
    data class RecordingExported(val fileName: String?, val error: String? = null) : AgentRunUiEvent

    data object OpenWitness : AgentRunUiEvent

    /** A Detective evidence link: open the witness in Replay with the playhead on [step]. */
    data class OpenEvidence(val step: Long) : AgentRunUiEvent

    data object MessageShown : AgentRunUiEvent

    data object Back : AgentRunUiEvent
}

sealed interface AgentRunEffect {
    /** Ask the screen shell to save [json] as `<fileName>.json`. */
    data class SaveRecordingFile(val fileName: String, val json: String) : AgentRunEffect

    /** Open [witnessId] in Replay, with the playhead on [step] when it is set (an evidence link). */
    data class OpenReplay(val witnessId: String, val step: Long? = null) : AgentRunEffect

    /** The case is now open on the Bench: show it. */
    data class OpenCaseOnBench(val caseId: String) : AgentRunEffect

    data class Message(val text: String) : AgentRunEffect
}
