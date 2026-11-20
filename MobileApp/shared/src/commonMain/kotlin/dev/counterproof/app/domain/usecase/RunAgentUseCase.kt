package dev.counterproof.app.domain.usecase

import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.data.repository.AgentRunRepository
import kotlinx.coroutines.flow.Flow

/**
 * The only way `presentation/` reaches the Koog agents (AGENTS.md): run or replay an agent through [AgentRunner], and
 * export a stored run's recording for `files/agent_runs/`. The runner coordinates settings, cases, runs, sessions,
 * witnesses and ratings with the engine; this use case keeps the screens off the `ai/` layer's internals.
 */
class RunAgentUseCase(
    private val runner: AgentRunner,
    private val runs: AgentRunRepository,
) {
    /** A cold feed of the run's events; collecting it starts the run, cancelling the collection stops it. */
    fun run(request: AgentRequest): Flow<AgentEvent> = runner.run(request)

    /**
     * Run [runId]'s recording as canonical JSON (the format bundled runs ship in). Fails when the run does not exist or
     * its recording cannot be read. Recordings never contain an API key.
     */
    suspend fun exportRecordingJson(runId: String): Result<String> = runs.get(runId).mapCatching { run ->
        val stored = run ?: throw NoSuchElementException("There is no agent run $runId")
        AgentRecordingJson.encode(AgentRecordingJson.decode(stored.recordingJson))
    }
}
