package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AgentRun

/** One agent run, live or bundled; see [AgentRun]. */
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

/** Unknown names (rows written by a newer build) read as [AgentKind.ADVERSARY] and [AgentOutcome.FAILED]. */
fun AgentRunEntity.toModel(): AgentRun = AgentRun(
    id = id,
    caseId = caseId,
    agentKind = Columns.enumOr(agentKind, AgentKind.ADVERSARY),
    provider = provider,
    model = model,
    recordingJson = recordingJson,
    outcome = Columns.enumOr(outcome, AgentOutcome.FAILED),
    llmCalls = llmCalls,
    toolCalls = toolCalls,
    inputTokens = inputTokens,
    outputTokens = outputTokens,
    durationMs = durationMs,
    bundled = bundled,
    deidentified = deidentified,
    replayVerified = replayVerified,
    startedAt = startedAt,
)

fun AgentRun.toEntity(): AgentRunEntity = AgentRunEntity(
    id = id,
    caseId = caseId,
    agentKind = agentKind.name,
    provider = provider,
    model = model,
    recordingJson = recordingJson,
    outcome = outcome.name,
    llmCalls = llmCalls,
    toolCalls = toolCalls,
    inputTokens = inputTokens,
    outputTokens = outputTokens,
    durationMs = durationMs,
    bundled = bundled,
    deidentified = deidentified,
    replayVerified = replayVerified,
    startedAt = startedAt,
)
