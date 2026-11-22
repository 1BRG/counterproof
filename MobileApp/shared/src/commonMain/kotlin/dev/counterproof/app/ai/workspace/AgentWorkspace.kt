package dev.counterproof.app.ai.workspace

import ai.koog.prompt.message.Message
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.executor.AgentRecording
import dev.counterproof.app.ai.executor.AssistantCodec
import dev.counterproof.app.ai.executor.RecordedDetectiveReport
import dev.counterproof.app.ai.executor.RecordedEvidenceItem
import dev.counterproof.app.ai.executor.RecordedFoundrySeed
import dev.counterproof.app.ai.executor.RecordedToolResult
import dev.counterproof.app.ai.executor.RecordedTurn
import dev.counterproof.app.ai.executor.RecordedVariant
import dev.counterproof.app.domain.model.AgentDetectiveReport
import dev.counterproof.app.domain.model.AgentEvidenceItem
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.proximity.GaugeSession
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RecordedRun
import dev.counterproof.app.engine.run.RunOutcome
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

/**
 * The Detective's accepted report (set by `submit_report`). Lines are those a person sees on the Bench and in Replay
 * (the lane's source with `//@target` directives removed), whatever view the agent was shown.
 */
data class DetectiveReport(
    val lane: Int,
    val rootCauseLine: Int,
    val summary: String,
    val evidence: List<EvidenceItem>,
    val suggestedFix: String,
)

/** The serialised copy of this report, embedded in the run's recording. */
fun DetectiveReport.toRecorded(): RecordedDetectiveReport = RecordedDetectiveReport(
    lane = lane,
    rootCauseLine = rootCauseLine,
    summary = summary,
    evidence = evidence.map { RecordedEvidenceItem(it.step, it.line, it.claim) },
    suggestedFix = suggestedFix,
)

/** The plain domain copy of this report, for events and the run screen. */
fun DetectiveReport.toAgentReport(): AgentDetectiveReport = AgentDetectiveReport(
    lane = lane,
    rootCauseLine = rootCauseLine,
    summary = summary,
    evidence = evidence.map { AgentEvidenceItem(it.step, it.line, it.claim) },
    suggestedFix = suggestedFix,
)

/** A Foundry variant accepted by `submit_variant`, compiled into the workspace case as lane [lane]. */
data class SubmittedVariant(val label: String, val source: String, val rationale: String, val lane: Int)

/**
 * A Foundry candidate `compile_kite` reported OK but that is not submitted yet. [signature] is its `solve` signature as
 * printed; [compiled] is the draft case of every submitted lane plus this one (labelled [DRAFT_LABEL]) that `run_probe`
 * runs until the candidate is submitted, or null when no lane is left for it (seven already submitted).
 */
data class StagedVariant(val source: String, val signature: String, val returnType: KiteType, val compiled: CompiledCase?) {
    companion object {
        const val DRAFT_LABEL = "draft"
    }
}

/**
 * The state one agent run works on (blueprint Section 6.2): the case, the budget, the optional [deidentifier], what the
 * tools found, and the recording. Every tool goes through [tool], which enforces the budget, never lets an exception
 * escape, caps the output, and either records the result ([WorkspaceMode.Live]) or checks it against the recording at
 * the same ordinal ([WorkspaceMode.Replay]). A mismatch never stops a replay; it marks the recording [stale].
 */
class AgentWorkspace(
    val engine: BenchEngine,
    case: CompiledCase,
    val budget: AgentBudget,
    /** Null when sources are shown unchanged (Ollama, replays of plain recordings, or de-identification off). */
    val deidentifier: Deidentifier?,
    val mode: WorkspaceMode,
    private val emit: (AgentEvent) -> Unit,
) {
    /** The case the tools work on. Replacing it (the Foundry adds lanes) starts a fresh [gaugeSession] and sources. */
    var case: CompiledCase = case
        set(value) {
            field = value
            gaugeSession = engine.session(value)
            sources = null
        }

    /**
     * The coverage session `run_probe` commits to, exactly like a person's Bench session: its frontier grows across
     * probes, and sealed lanes stay unrevealed.
     */
    var gaugeSession: GaugeSession = engine.session(case)
        private set

    var lastProbe: Probe? = null

    /** Set by `submit_witness`. */
    var acceptedWitness: Probe? = null

    /** The explanation `submit_witness` was accepted with. */
    var witnessExplanation: String? = null

    /** Probes `run_probe` ran (each counts, valid or not). */
    var probesTried: Int = 0
        private set

    /** Probes `run_probe` ran that the contract accepted. */
    var validProbesTried: Int = 0
        private set

    /** The 1-based number, among [probesTried], of the first probe that split; null until one does. */
    var firstWitnessProbe: Int? = null
        private set

    /** [validProbesTried] when the first split was found; null until then. */
    var validProbesToFirstWitness: Int? = null
        private set

    /** The outcome of the most recent probe that split (`run_probe` or `submit_witness`). */
    var lastSplitOutcome: RunOutcome? = null

    /** Set by `submit_report`. */
    var report: DetectiveReport? = null
    val variants: MutableList<SubmittedVariant> = mutableListOf()

    /** Foundry: the variant count the run was asked for (0 for other agents). */
    var requestedVariants: Int = 0

    /** Foundry: the return type every variant must share (requested up front, or fixed by the first accepted one). */
    var expectedReturnType: KiteType? = null

    /** Foundry: the last candidate `compile_kite` reported OK, until `submit_variant` accepts a variant. */
    var stagedVariant: StagedVariant? = null

    /** Whether this workspace runs the Foundry (it authors lanes rather than probing given ones). */
    val isFoundry: Boolean get() = requestedVariants > 0

    /** Detective: the witness, recorded at Forensic level before the agent starts. */
    var forensic: RecordedRun? = null

    private var sources: CaseSources? = null

    private val toolLock = Mutex()
    private val turns = mutableListOf<RecordedTurn>()
    private val toolResults = mutableListOf<RecordedToolResult>()

    /** Tool calls made so far (each gets the next 1-based ordinal), including over-budget ones. */
    var toolOrdinal: Int = 0
        private set

    /**
     * Called after every tool call with its 1-based ordinal, the tool, the FNV-64 hash of its arguments (16 hex) and
     * whether it succeeded (its answer starts with neither `ERROR:` nor `REJECTED:`). The runner turns it into the
     * `agent.tool` telemetry event; arguments and answers themselves never leave the workspace.
     */
    var onToolCompleted: ((ordinal: Int, tool: String, argsHash: String, ok: Boolean) -> Unit)? = null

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
        onToolCompleted?.invoke(ordinal, name, argsHash, isOk(result))
        result
    }

    /** Counts one probe run by `run_probe` (after it ran) and remembers the first split. */
    fun recordProbe(outcome: RunOutcome) {
        probesTried++
        if (outcome.valid) validProbesTried++
        if (outcome.split != null) {
            lastSplitOutcome = outcome
            if (firstWitnessProbe == null) {
                firstWitnessProbe = probesTried
                validProbesToFirstWitness = validProbesTried
            }
        }
    }

    /** The contract as the agent sees it: directives stripped, de-identified when [deidentifier] is set. */
    val contractSource: AgentSource get() = caseSources().contract

    /** Lane [index] as the agent sees it (callers never show a sealed lane's text). */
    fun laneSource(index: Int): AgentSource = caseSources().lanes[index]

    /** The agent-facing name of the case's original [name] (unchanged without a [deidentifier]). */
    fun agentName(name: String): String = deidentifier?.toDeidentifiedName(name) ?: name

    /** The original name of agent-facing [name]; unknown names are returned unchanged. */
    fun originalName(name: String): String = deidentifier?.toOriginalName(name) ?: name

    /** Code-like engine text (gate conditions, rule messages) in agent-facing names. */
    fun agentText(text: String): String = deidentifier?.translateTextToDeidentified(text) ?: text

    private fun caseSources(): CaseSources = sources ?: CaseSources(
        contract = AgentSource.of(case.spec.contractSource, deidentifier),
        lanes = case.spec.laneSources.map { AgentSource.of(it, deidentifier) },
    ).also { sources = it }

    private class CaseSources(val contract: AgentSource, val lanes: List<AgentSource>)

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

    /**
     * The recording of this (live) run so far. A Detective passes the [witnessProbe] it examined; its accepted [report]
     * is embedded as well, so the recording replays and renders on its own. A Foundry passes its [foundrySeed]; the
     * accepted [variants] are embedded with it.
     */
    fun buildRecording(
        agent: String,
        provider: String,
        model: String,
        input: String,
        finalOutput: String,
        witnessProbe: Probe? = null,
        foundrySeed: RecordedFoundrySeed? = null,
    ): AgentRecording = AgentRecording(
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
        witnessProbe = witnessProbe,
        report = report?.toRecorded(),
        foundrySeed = foundrySeed,
        variants = foundrySeed?.let { variants.map { RecordedVariant(it.lane, it.label, it.source, it.rationale) } },
    )

    companion object {
        const val MAX_TOOL_OUTPUT = 1_500
        const val PREVIEW_LENGTH = 120
        const val ERROR_PREFIX = "ERROR: "

        /** A tool answer counts as a success unless it starts with `ERROR:` or `REJECTED:`. */
        fun isOk(result: String): Boolean = !result.startsWith("ERROR:") && !result.startsWith("REJECTED:")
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
