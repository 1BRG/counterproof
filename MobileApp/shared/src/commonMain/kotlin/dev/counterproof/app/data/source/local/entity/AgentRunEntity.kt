package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/** One agent run, live or bundled. Its domain model and mappers arrive with `AgentRunRepository` (Epic 10). */
@Entity(tableName = "agent_runs", indices = [Index("caseId")])
data class AgentRunEntity(
    @PrimaryKey val id: String,
    val caseId: String,
    /** ADVERSARY, DETECTIVE, FOUNDRY */
    val agentKind: String,
    /** openai, anthropic, google, openrouter, ollama, replay */
    val provider: String,
    val model: String,
    /** `AgentRecording`, blueprint Section 6.2. Never contains an API key. */
    val recordingJson: String,
    /** WITNESS, REPORT, VARIANTS, FAILED, BUDGET */
    val outcome: String,
    val llmCalls: Int,
    val toolCalls: Int,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val durationMs: Long,
    val bundled: Boolean,
    val deidentified: Boolean,
    val replayVerified: Boolean? = null,
    val startedAt: Long,
)
