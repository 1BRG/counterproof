package dev.counterproof.app.domain.model

/** The three Koog agents. [id] is the lower-case name used in recordings (`adversary`, `detective`, `foundry`). */
enum class AgentKind {
    ADVERSARY,
    DETECTIVE,
    FOUNDRY,
    ;

    val id: String get() = name.lowercase()

    companion object {
        /** The agent named [id] (case-insensitive), or null. */
        fun fromId(id: String?): AgentKind? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

/** How an agent run ended. Stored by name in `agent_runs.outcome`. */
enum class AgentOutcome {
    /** The Adversary submitted an accepted witness. */
    WITNESS,

    /** The Detective submitted an accepted report. */
    REPORT,

    /** The Foundry submitted its variants. */
    VARIANTS,
    FAILED,

    /** The run stopped on its model-call budget. */
    BUDGET,
    ;

    companion object {
        /** The outcome a successful run of [kind] ends with. */
        fun successOf(kind: AgentKind): AgentOutcome = when (kind) {
            AgentKind.ADVERSARY -> WITNESS
            AgentKind.DETECTIVE -> REPORT
            AgentKind.FOUNDRY -> VARIANTS
        }
    }
}

/**
 * One stored agent run, live or bundled (blueprint Section 5.1 `agent_runs`). [recordingJson] is the `AgentRecording`
 * of Section 6.2, kept opaque here so the domain does not depend on the `ai/` layer; it never contains an API key.
 */
data class AgentRun(
    val id: String,
    val caseId: String,
    val agentKind: AgentKind,
    /** `openai`, `anthropic`, `google`, `openrouter`, `ollama` or `replay`. */
    val provider: String,
    val model: String,
    val recordingJson: String,
    val outcome: AgentOutcome,
    val llmCalls: Int,
    val toolCalls: Int,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val durationMs: Long,
    val bundled: Boolean,
    val deidentified: Boolean,
    /** Null until replayed; then whether every tool result was reproduced. */
    val replayVerified: Boolean? = null,
    val startedAt: Long,
) {
    override fun toString(): String = "AgentRun(id=$id, caseId=$caseId, agent=${agentKind.id}, provider=$provider, model=$model, " +
        "outcome=$outcome, llmCalls=$llmCalls, toolCalls=$toolCalls, bundled=$bundled, replayVerified=$replayVerified)"

    companion object {
        /** The row id of bundled recording [file] under `files/agent_runs/`: `bundled:<name without extension>`. */
        fun bundledId(file: String): String = "bundled:" + file.substringAfterLast('/').substringBeforeLast('.')
    }
}
