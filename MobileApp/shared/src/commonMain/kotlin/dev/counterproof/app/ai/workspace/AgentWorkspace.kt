package dev.counterproof.app.ai.workspace

import ai.koog.prompt.message.Message
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.executor.AgentRecording
import dev.counterproof.app.ai.executor.AssistantCodec
import dev.counterproof.app.ai.executor.RecordedToolResult
import dev.counterproof.app.ai.executor.RecordedTurn
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RecordedRun
import dev.counterproof.app.engine.util.StableHash
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/** Whether a run talks to a live model (and records it) or replays a [recording] (and checks it). */
sealed interface WorkspaceMode {
    data object Live : WorkspaceMode

    data class Replay(val recording: AgentRecording) : WorkspaceMode
}

/** One cited fact of a Detective report: a VM [step], a source [line] and what was observed there. */
data class EvidenceItem(val step: Long, val line: Int, val claim: String)

/** The Detective's accepted report (set by `submit_report`). */
data class DetectiveReport(
    val lane: Int,
    val rootCauseLine: Int,
    val summary: String,
    val evidence: List<EvidenceItem>,
    val suggestedFix: String,
)

/** A Foundry variant accepted by `submit_variant`, compiled into the workspace case as lane [lane]. */
data class SubmittedVariant(val label: String, val source: String, val rationale: String, val lane: Int)

/**
 * The state one agent run works on (blueprint Section 6.2): the case, the budget, the optional [deidentifier], what the
 * tools found, and the recording. Every tool goes through [tool], which enforces the budget, never lets an exception
 * escape, caps the output, and either records the result ([WorkspaceMode.Live]) or checks it against the recording at
 * the same ordinal ([WorkspaceMode.Replay]). A mismatch never stops a replay; it marks the recording [stale].
 */
class AgentWorkspace(
    val engine: BenchEngine,
    var case: CompiledCase,
    val budget: AgentBudget,
    /** Null when sources are shown unchanged (Ollama, replays of plain recordings, or de-identification off). */
    val deidentifier: Deidentifier?,
    val mode: WorkspaceMode,
    private val emit: (AgentEvent) -> Unit,
) {
    var lastProbe: Probe? = null

    /** Set by `submit_witness`. */
    var acceptedWitness: Probe? = null

    /** Set by `submit_report`. */
    var report: DetectiveReport? = null
    val variants: MutableList<SubmittedVariant> = mutableListOf()

    /** Detective: the witness, recorded at Forensic level before the agent starts. */
    var forensic: RecordedRun? = null

    private val toolLock = Mutex()
    private val turns = mutableListOf<RecordedTurn>()
    private val toolResults = mutableListOf<RecordedToolResult>()

    /** Tool calls made so far (each gets the next 1-based ordinal), including over-budget ones. */
    var toolOrdinal: Int = 0
        private set

    /** Replay: tool results that matched the recording. */
    var reproducedCount: Int = 0
        private set

    /** Replay: tool results compared with the recording. */
    var totalReplayChecks: Int = 0
        private set

    /** Replay: at least one tool result differed from the recording (the engine changed since it was made). */
    var stale: Boolean = false
        private set

    /** Replay: every recorded tool result was reproduced, in order, and no extra call was made. */
    val allReproduced: Boolean
        get() {
            val recording = (mode as? WorkspaceMode.Replay)?.recording ?: return false
            return !stale && reproducedCount == totalReplayChecks && totalReplayChecks == recording.toolResults.size
        }

    val isReplay: Boolean get() = mode is WorkspaceMode.Replay

    /** The model turns recorded so far (live runs). */
    val recordedTurns: List<RecordedTurn> get() = turns.toList()

    /** The tool fingerprints recorded so far (live runs). */
    val recordedToolResults: List<RecordedToolResult> get() = toolResults.toList()

    /**
     * Runs one tool call. Over budget it answers [BUDGET_SPENT] without running [block]; a non-cancellation exception
     * becomes `ERROR: ...`; the answer is capped at [MAX_TOOL_OUTPUT] characters. Calls are serialised so ordinals are
     * deterministic.
     */
    suspend fun tool(name: String, argsJson: String, block: suspend () -> String): String = toolLock.withLock {
        val ordinal = ++toolOrdinal
        emit(AgentEvent.ToolCalled(ordinal, name, preview(argsJson)))
        val raw = if (!budget.tryToolCall()) {
            BUDGET_SPENT
        } else {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ERROR_PREFIX + (e.message ?: e::class.simpleName ?: "the tool failed")
            }
        }
        val result = truncate(raw)
        val argsHash = StableHash.hex(StableHash.fnv64(argsJson))
        val resultHash = StableHash.hex(StableHash.fnv64(result))
        val reproduced: Boolean? = when (mode) {
            WorkspaceMode.Live -> {
                toolResults += RecordedToolResult(name, argsHash, resultHash, preview(result))
                null
            }

            is WorkspaceMode.Replay -> {
                val recorded = mode.recording.toolResults.getOrNull(ordinal - 1)
                val matches = recorded != null && recorded.tool == name && recorded.resultHash == resultHash
                totalReplayChecks++
                if (matches) reproducedCount++ else stale = true
                matches
            }
        }
        emit(AgentEvent.ToolReturned(ordinal, name, preview(result), reproduced))
        result
    }

    /** Records one live model turn and reports it. */
    fun recordTurn(message: Message.Assistant) {
        val turn = AssistantCodec.encode(message)
        turns += turn
        emitTurn(turns.size, turn.text)
    }

    /** Reports model turn [index] (1-based). */
    fun emitTurn(index: Int, text: String?) {
        emit(AgentEvent.ModelTurn(index, text))
    }

    /** Reports any other event (node changes, probes) through the run's feed. */
    fun emitEvent(event: AgentEvent) {
        emit(event)
    }

    /** The recording of this (live) run so far. */
    fun buildRecording(agent: String, provider: String, model: String, input: String, finalOutput: String): AgentRecording = AgentRecording(
        agent = agent,
        caseId = case.id,
        provider = provider,
        model = model,
        vmVersion = Kite.VM_VERSION,
        input = input,
        turns = turns.toList(),
        toolResults = toolResults.toList(),
        finalOutput = finalOutput,
        deidentified = deidentifier != null,
    )

    companion object {
        const val MAX_TOOL_OUTPUT = 1_500
        const val PREVIEW_LENGTH = 120
        const val ERROR_PREFIX = "ERROR: "
        const val BUDGET_SPENT = "ERROR: tool budget spent, submit now"
        private const val ELLIPSIS = "…"

        /** [text] cut to at most [MAX_TOOL_OUTPUT] characters, ending in an ellipsis when cut. */
        fun truncate(text: String): String = if (text.length <= MAX_TOOL_OUTPUT) text else text.take(MAX_TOOL_OUTPUT - ELLIPSIS.length) + ELLIPSIS

        /** One line of at most [PREVIEW_LENGTH] characters, for events and recordings. */
        fun preview(text: String): String {
            val line = text.replace('\n', ' ').replace('\r', ' ')
            return if (line.length <= PREVIEW_LENGTH) line else line.take(PREVIEW_LENGTH - ELLIPSIS.length) + ELLIPSIS
        }
    }
}
