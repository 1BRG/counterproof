package dev.counterproof.app.ai.executor

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.Probe
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One agent run as recorded (blueprint Section 6.2): every model turn in order and a fingerprint of every tool result,
 * so a replay feeds the same turns back through the same Koog strategy and checks that each tool reproduced its result.
 * Stored as `agent_runs.recordingJson` and bundled under `files/agent_runs/`. Never contains an API key.
 */
@Serializable
data class AgentRecording(
    val format: Int = FORMAT,
    /** `adversary`, `detective` or `foundry`. */
    val agent: String,
    val caseId: String,
    val provider: String,
    val model: String,
    val vmVersion: Int,
    /** The string passed to `agent.run`. */
    val input: String,
    /** One per model call, in order. */
    val turns: List<RecordedTurn>,
    /** One per tool call, in order. */
    val toolResults: List<RecordedToolResult>,
    val finalOutput: String,
    /** Whether sources were de-identified when this was recorded (a replay must do the same to reproduce results). */
    val deidentified: Boolean = false,
    /**
     * Detective: the witness probe the run examined, so a replay re-records exactly that input even on a fresh install
     * with no witness stored (bundled recordings). Null for other agents and older recordings.
     */
    val witnessProbe: Probe? = null,
    /** Detective: the accepted report (lines as the Bench shows them), or null. */
    val report: RecordedDetectiveReport? = null,
    /**
     * Foundry: what the run was asked to build (title, statement, schema, contract, variant count, return type), so a
     * replay rebuilds the 0-lane draft without any case installed (bundled recordings). Null for other agents.
     */
    val foundrySeed: RecordedFoundrySeed? = null,
    /** Foundry: the variants `submit_variant` accepted, in lane order. Null for other agents. */
    val variants: List<RecordedVariant>? = null,
) {
    /** Summed input tokens over turns that reported them; null when none did. */
    val inputTokens: Int? get() = turns.mapNotNull { it.inputTokens }.takeIf { it.isNotEmpty() }?.sum()

    /** Summed output tokens over turns that reported them; null when none did. */
    val outputTokens: Int? get() = turns.mapNotNull { it.outputTokens }.takeIf { it.isNotEmpty() }?.sum()

    companion object {
        const val FORMAT: Int = 1
    }
}

/** One model turn. [assistantJson] is the primary form; the other fields are always filled as the fallback. */
@Serializable
data class RecordedTurn(
    /** The serialised `Message.Assistant` (Level 1). */
    val assistantJson: String? = null,
    /** The turn's text, if any (Level 2 fallback). */
    val text: String? = null,
    val toolCalls: List<RecordedToolCall> = emptyList(),
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
)

/** The serialised mirror of a Detective's accepted report. */
@Serializable
data class RecordedDetectiveReport(
    val lane: Int,
    val rootCauseLine: Int,
    val summary: String,
    val evidence: List<RecordedEvidenceItem>,
    val suggestedFix: String,
)

/** The Foundry request a recording was made from: everything needed to rebuild its 0-lane Arbitrate draft. */
@Serializable
data class RecordedFoundrySeed(
    val title: String,
    val statement: String,
    val schema: InputSchema,
    val contractSource: String,
    val count: Int,
    val returnType: KiteType? = null,
)

/** One Foundry variant accepted as lane [lane]. */
@Serializable
data class RecordedVariant(val lane: Int, val label: String, val source: String, val rationale: String)

/** One evidence item of a [RecordedDetectiveReport]. */
@Serializable
data class RecordedEvidenceItem(val step: Long, val line: Int, val claim: String)

@Serializable
data class RecordedToolCall(val id: String, val tool: String, val argsJson: String)

/** A tool call's fingerprint: [StableHash][dev.counterproof.app.engine.util.StableHash] hex of its arguments and result. */
@Serializable
data class RecordedToolResult(val tool: String, val argsHash: String, val resultHash: String, val preview: String)

/** The one JSON configuration for recordings, stable across builds. */
object AgentRecordingJson {
    val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encode(recording: AgentRecording): String = json.encodeToString(AgentRecording.serializer(), recording)

    /** Throws [kotlinx.serialization.SerializationException] on malformed input. */
    fun decode(text: String): AgentRecording = json.decodeFromString(AgentRecording.serializer(), text)

    /** Null when [text] is not a recording. */
    fun decodeOrNull(text: String): AgentRecording? = try {
        decode(text)
    } catch (e: IllegalArgumentException) {
        // SerializationException is an IllegalArgumentException.
        null
    }
}
