package dev.counterproof.app.data.corpus

import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AgentRun
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * Turns a bundled `AgentRecording` file (blueprint Section 6.2) into an [AgentRun] row. The data layer never imports
 * `ai/`, so it reads only the recording's header fields here; the full text is stored unchanged as
 * [AgentRun.recordingJson] for the agent runner to decode.
 */
object BundledAgentRuns {
    @Serializable
    private data class Header(
        val format: Int = 0,
        val agent: String = "",
        val caseId: String = "",
        val provider: String = "",
        val model: String = "",
        val turns: List<TurnTokens> = emptyList(),
        val toolResults: List<JsonElement> = emptyList(),
        val deidentified: Boolean = false,
        /** Optional: a recording may name how it ended; otherwise the agent's success outcome is assumed. */
        val outcome: String? = null,
    )

    @Serializable
    private data class TurnTokens(val inputTokens: Int? = null, val outputTokens: Int? = null)

    private val json = Json { ignoreUnknownKeys = true }

    /** The bundled row for [file] holding [text]; throws [IllegalArgumentException] with the reason when it is not a recording. */
    fun decode(file: String, text: String, installedAt: Long): AgentRun {
        val header = try {
            json.decodeFromString(Header.serializer(), text)
        } catch (e: IllegalArgumentException) {
            // SerializationException is an IllegalArgumentException.
            throw IllegalArgumentException("not an agent recording: ${e.message}")
        }
        require(header.format >= 1) { "not an agent recording: no format" }
        val kind = requireNotNull(AgentKind.fromId(header.agent)) { "unknown agent '${header.agent}'" }
        require(header.caseId.isNotBlank()) { "the recording names no case" }
        require(header.turns.isNotEmpty()) { "the recording has no model turns" }
        val outcome = header.outcome?.let { name -> AgentOutcome.entries.firstOrNull { it.name == name.uppercase() } }
            ?: AgentOutcome.successOf(kind)
        return AgentRun(
            id = AgentRun.bundledId(file),
            caseId = header.caseId,
            agentKind = kind,
            provider = header.provider.ifBlank { "replay" },
            model = header.model,
            recordingJson = text,
            outcome = outcome,
            llmCalls = header.turns.size,
            toolCalls = header.toolResults.size,
            inputTokens = header.turns.mapNotNull { it.inputTokens }.takeIf { it.isNotEmpty() }?.sum(),
            outputTokens = header.turns.mapNotNull { it.outputTokens }.takeIf { it.isNotEmpty() }?.sum(),
            durationMs = 0,
            bundled = true,
            deidentified = header.deidentified,
            replayVerified = null,
            startedAt = installedAt,
        )
    }
}
