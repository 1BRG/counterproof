package dev.counterproof.app.domain.usecase

import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.AgentDetectiveReport
import dev.counterproof.app.domain.model.AgentEvidenceItem
import dev.counterproof.app.domain.model.AgentFoundrySeed
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AgentRun
import dev.counterproof.app.domain.model.AgentRunDetail
import dev.counterproof.app.domain.model.AgentSubmittedVariant
import dev.counterproof.app.domain.model.AgentToolCallSummary
import dev.counterproof.app.domain.model.AgentToolResultSummary
import dev.counterproof.app.domain.model.AgentTurnSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * The only way `presentation/` reaches the Koog agents (AGENTS.md): run or replay an agent through [AgentRunner],
 * read a stored run as a plain [AgentRunDetail], and export a stored run's recording for `files/agent_runs/`. The
 * runner coordinates settings, cases, runs, sessions, witnesses and ratings with the engine; this use case keeps the
 * screens off the `ai/` layer's internals.
 */
class RunAgentUseCase(
    private val runner: AgentRunner,
    private val runs: AgentRunRepository,
    private val witnesses: WitnessRepository,
    private val sessions: SessionRepository,
) {
    /** A cold feed of the run's events; collecting it starts the run, cancelling the collection stops it. */
    fun run(request: AgentRequest): Flow<AgentEvent> = runner.run(request)

    /**
     * Run [runId] with its recording decoded into a plain transcript summary and the witness it stored, if any.
     * Null when there is no such run; a failure when its recording cannot be read.
     */
    suspend fun loadRunDetail(runId: String): Result<AgentRunDetail?> = runs.get(runId).mapCatching { run ->
        if (run == null) return@mapCatching null
        val recording = AgentRecordingJson.decodeOrNull(run.recordingJson)
            ?: throw IllegalStateException("The recording of run $runId cannot be read")
        AgentRunDetail(
            run = run,
            turns = recording.turns.mapIndexed { i, turn ->
                AgentTurnSummary(
                    index = i + 1,
                    text = turn.text,
                    toolCalls = turn.toolCalls.map { AgentToolCallSummary(it.tool, AgentWorkspace.preview(it.argsJson)) },
                )
            },
            toolResults = recording.toolResults.mapIndexed { i, result -> AgentToolResultSummary(i + 1, result.tool, result.preview) },
            finalOutput = recording.finalOutput,
            deidentified = recording.deidentified,
            witnessId = witnessIdOf(run),
            report = recording.report?.let { r ->
                AgentDetectiveReport(
                    lane = r.lane,
                    rootCauseLine = r.rootCauseLine,
                    summary = r.summary,
                    evidence = r.evidence.map { AgentEvidenceItem(it.step, it.line, it.claim) },
                    suggestedFix = r.suggestedFix,
                )
            },
            variants = recording.variants.orEmpty().map { AgentSubmittedVariant(it.lane, it.label, it.source, it.rationale) },
            foundrySeed = recording.foundrySeed?.let { AgentFoundrySeed(it.title, it.statement, it.schema, it.contractSource, it.count, it.returnType) },
        )
    }

    /**
     * The witness [run] stored or examined, or null. A Detective run examined a witness (see [detectiveWitnessOf]).
     * Otherwise only a live Adversary run that ended with a witness stores one: it is the
     * earliest witness of the run's case, created at or after the run started, by an [ActorKind.AGENT] session of an
     * Adversary (the run's own model preferred). Bundled runs and replays never store a witness.
     */
    suspend fun witnessIdOf(run: AgentRun): String? {
        if (run.agentKind == AgentKind.DETECTIVE) return detectiveWitnessOf(run)
        if (run.bundled || run.outcome != AgentOutcome.WITNESS) return null
        val exactActor = AgentRunner.actorId(run.model)
        val actorPrefix = AgentRunner.actorId("")
        return witnesses.observeByCase(run.caseId).first()
            .filter { it.createdAt >= run.startedAt && it.sessionId != null }
            .mapNotNull { witness ->
                val session = sessions.get(witness.sessionId!!).getOrNull() ?: return@mapNotNull null
                if (session.actorKind != ActorKind.AGENT || !session.actorId.startsWith(actorPrefix)) return@mapNotNull null
                Triple(witness, session.actorId == exactActor, witness.createdAt)
            }
            .minWithOrNull(compareBy<Triple<*, Boolean, Long>> { !it.second }.thenBy { it.third })
            ?.first
            ?.id
    }

    /**
     * The stored witness a Detective [run] examined: the case's newest witness whose minimal probe equals the probe the
     * recording embeds, else (older recordings without one) the case's minimal witness. Null when the case has none, as
     * on a fresh install replaying a bundled run.
     */
    private suspend fun detectiveWitnessOf(run: AgentRun): String? {
        val probe = AgentRecordingJson.decodeOrNull(run.recordingJson)?.witnessProbe
            ?: return witnesses.minimalForCase(run.caseId).getOrNull()?.id
        return witnesses.observeByCase(run.caseId).first()
            .filter { it.minimalProbe == probe }
            .maxByOrNull { it.createdAt }
            ?.id
    }

    /**
     * Run [runId]'s recording as canonical JSON (the format bundled runs ship in). Fails when the run does not exist or
     * its recording cannot be read. Recordings never contain an API key.
     */
    suspend fun exportRecordingJson(runId: String): Result<String> = runs.get(runId).mapCatching { run ->
        val stored = run ?: throw NoSuchElementException("There is no agent run $runId")
        AgentRecordingJson.encode(AgentRecordingJson.decode(stored.recordingJson))
    }
}
