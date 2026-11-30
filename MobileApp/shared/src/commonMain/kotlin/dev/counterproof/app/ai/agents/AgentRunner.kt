package dev.counterproof.app.ai.agents

import ai.koog.agents.core.agent.GraphAIAgent
import dev.counterproof.app.ai.executor.AgentRecording
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.ai.executor.RecordedFoundrySeed
import dev.counterproof.app.ai.executor.RecordingPromptExecutor
import dev.counterproof.app.ai.executor.ReplayPromptExecutor
import dev.counterproof.app.ai.provider.AiProviderConfig
import dev.counterproof.app.ai.provider.ExecutorFactory
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.ai.provider.toProviderConfig
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.ai.workspace.AgentBudgetExceeded
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.Deidentifier
import dev.counterproof.app.ai.workspace.WorkspaceMode
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RatingRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AgentRun
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.debrief.Efficiency
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.extensions.nowEpochMillis
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.Uuid

/**
 * Runs and replays agents (blueprint Section 6.2) and settles what a run leaves behind.
 *
 * - [AgentRequest.Adversary]: the provider comes from Settings. With a live provider (cloud or Ollama) the executor
 *   from [ExecutorFactory] is wrapped in a [RecordingPromptExecutor] and always closed afterwards; sources are
 *   de-identified when [Deidentifier.enabledFor] says so. With no provider ([AiProviderConfig.ReplayOnly]) the newest
 *   stored or bundled Adversary run of the case is replayed instead, or the flow reports [AgentEvent.Failed].
 * - [AgentRequest.Replay]: the stored run's recording is fed back through the same Koog strategy while every tool runs
 *   live against the [BenchEngine]; the run's `replayVerified` is updated. Nothing else is written.
 * - A live run is stored as an [AgentRun] with its recording (outcome `WITNESS`, `BUDGET` or `FAILED`). When it probed
 *   or found a witness it is also played as an [ActorKind.AGENT] session under `adversary:<model>`: its witness is
 *   stored and that actor's Rigor is rated against the case's Resilience like a person's session. The person's own
 *   Rigor, the case's Resilience and the case's closed state are never touched.
 * - [AgentRequest.Detective]: the witness's minimal probe is recorded forensically, then the Detective runs live like
 *   the Adversary (or, with no provider, the newest stored Detective run of the case is replayed). The stored run embeds
 *   the probe and the accepted report; nothing is rated and no session or witness is written.
 * - [AgentRequest.Foundry]: the statement, schema and contract become a 0-lane Arbitrate draft
 *   ([BenchEngine.compileFoundryDraft]); the Foundry writes variants into it live (or, with no provider, the newest
 *   stored Foundry run is replayed, preferring one of the same statement). Sources are never de-identified: the agent
 *   authors code against the person's own contract, so its parameter names must stay. The run is stored with the seed
 *   and the accepted variants in its recording, so it replays with no case installed; nothing is rated and no case is
 *   created (the Foundry screen saves the variants as a case).
 *
 * Nothing reaches the collector as an exception except cancellation: failures become [AgentEvent.Failed] with any API
 * key stripped from the message. The flow is cold; events are buffered without limit so tools never wait for the UI.
 *
 * Telemetry: every tool call logs `agent.tool` (ordinal, tool, argument hash, ok) and every run that ends with a stored
 * verdict (live or replay) logs `agent.run`. Model replies, tool arguments and answers, and API keys are never logged.
 */
class AgentRunner(
    private val executors: ExecutorFactory,
    private val settings: SettingsRepository,
    private val cases: CaseRepository,
    private val runs: AgentRunRepository,
    private val sessions: SessionRepository,
    private val witnesses: WitnessRepository,
    private val ratings: RatingRepository,
    private val engine: BenchEngine,
    private val glicko: Glicko2,
    private val engineDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
    private val clock: () -> Long = ::nowEpochMillis,
    private val newId: () -> String = { Uuid.random().toString() },
    private val replayPaceMs: Long = ReplayPromptExecutor.DEFAULT_PACE_MS,
    private val budgetFactory: () -> AgentBudget = { AgentBudget() },
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
    /** A fresh id per execution (live or replay) for its `agent.tool` and `agent.run` events; never a stored id. */
    private val telemetryTag: () -> String = { Uuid.random().toString() },
) {
    fun run(request: AgentRequest): Flow<AgentEvent> = channelFlow {
        val sink: (AgentEvent) -> Unit = { trySend(it) }
        try {
            when (request) {
                is AgentRequest.Adversary -> adversary(request.caseId, sink)
                is AgentRequest.Replay -> replay(request.runId, sink)
                is AgentRequest.Detective -> detective(request.caseId, request.witnessId, sink)
                is AgentRequest.Foundry -> foundry(request, sink)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sink(AgentEvent.Failed(safeMessage(e, storedKeys())))
        }
    }.buffer(Channel.UNLIMITED)

    // region Replay

    private suspend fun replay(runId: String, sink: (AgentEvent) -> Unit) {
        val run = runs.get(runId).getOrThrow() ?: return sink(AgentEvent.Failed("There is no agent run $runId"))
        val recording = AgentRecordingJson.decodeOrNull(run.recordingJson)
            ?: return sink(AgentEvent.Failed("The recording of run $runId cannot be read"))
        val kind = AgentKind.fromId(recording.agent)
            ?: return sink(AgentEvent.Failed("Replaying the ${recording.agent} is not available"))
        if (kind == AgentKind.FOUNDRY) return replayFoundry(run, recording, sink)
        val spec = cases.loadSpec(recording.caseId).getOrThrow()
            ?: return sink(AgentEvent.Failed("Case ${recording.caseId} of this run is not installed"))
        val case = compile(spec) ?: return sink(AgentEvent.Failed("Case ${recording.caseId} does not compile"))
        // A Detective replays over the very witness it examined: the recording carries it (bundled runs have no stored
        // witness), else the case's minimal stored witness.
        val forensic = if (kind == AgentKind.DETECTIVE) {
            val probe = recording.witnessProbe ?: witnesses.minimalForCase(recording.caseId).getOrThrow()?.minimalProbe
                ?: return sink(AgentEvent.Failed("The recording of run $runId names no witness and case ${recording.caseId} has none stored"))
            withContext(engineDispatcher) { engine.record(case, probe) }.takeIf { it.valid }
                ?: return sink(AgentEvent.Failed(WITNESS_OUT_OF_CONTRACT))
        } else {
            null
        }
        val deidentifier = if (recording.deidentified) deidentifierFor(spec) else null
        val tag = telemetryTag()
        val ws = AgentWorkspace(engine, case, budgetFactory(), deidentifier, WorkspaceMode.Replay(recording), sink).withToolTelemetry(tag)
        ws.forensic = forensic
        val agentName = if (kind == AgentKind.DETECTIVE) DetectiveAgent.NAME else AdversaryAgent.NAME
        sink(AgentEvent.Started(agentName, recording.provider, recording.model, replay = true))

        val executor = ReplayPromptExecutor(recording, ws, replayPaceMs)
        val agent = if (kind == AgentKind.DETECTIVE) {
            DetectiveAgent.build(executor, ModelCatalog.REPLAY_MODEL, ws)
        } else {
            AdversaryAgent.build(executor, ModelCatalog.REPLAY_MODEL, ws)
        }
        val done = { if (kind == AgentKind.DETECTIVE) ws.report != null else ws.acceptedWitness != null }
        playReplay(run, recording, kind, ws, executor, agent, done, sink, tag)
    }

    /**
     * Replays a Foundry run with no case installed: the recording's seed rebuilds the 0-lane draft, and every
     * `submit_variant` adds its lane again live, so `run_probe` reproduces the same outputs.
     */
    private suspend fun replayFoundry(run: AgentRun, recording: AgentRecording, sink: (AgentEvent) -> Unit) {
        val seed = recording.foundrySeed ?: return sink(AgentEvent.Failed("The recording of run ${run.id} has no Foundry request to rebuild"))
        val case = when (val draft = compileFoundry(seed)) {
            is CompileOutcome.Failure -> return sink(AgentEvent.Failed(contractFailure(draft)))
            is CompileOutcome.Success -> draft.case
        }
        val tag = telemetryTag()
        val ws = AgentWorkspace(engine, case, budgetFactory(), deidentifier = null, mode = WorkspaceMode.Replay(recording), emit = sink).withToolTelemetry(tag)
        ws.requestedVariants = seed.count
        ws.expectedReturnType = seed.returnType
        sink(AgentEvent.Started(FoundryAgent.NAME, recording.provider, recording.model, replay = true))
        val executor = ReplayPromptExecutor(recording, ws, replayPaceMs)
        val agent = FoundryAgent.build(executor, ModelCatalog.REPLAY_MODEL, ws)
        playReplay(run, recording, AgentKind.FOUNDRY, ws, executor, agent, { ws.variants.size >= seed.count }, sink, tag)
    }

    /** Runs a replay [agent] to its end, stores the verdict on [run] and reports [AgentEvent.Finished]. */
    private suspend fun playReplay(
        run: AgentRun,
        recording: AgentRecording,
        kind: AgentKind,
        ws: AgentWorkspace,
        executor: ReplayPromptExecutor,
        agent: GraphAIAgent<String, String>,
        done: () -> Boolean,
        sink: (AgentEvent) -> Unit,
        tag: String,
    ) {
        val startedAt = clock()
        val outcome = try {
            withContext(engineDispatcher) { agent.run(recording.input) }
            if (done()) AgentOutcome.successOf(kind) else AgentOutcome.FAILED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A live run that hit its model-call budget recorded every turn it got: the replay ends by exhausting them.
            val exhausted = executor.turnsServed >= recording.turns.size
            when {
                done() -> AgentOutcome.successOf(kind)
                exhausted && run.outcome == AgentOutcome.BUDGET -> AgentOutcome.BUDGET
                else -> AgentOutcome.FAILED
            }
        }
        runs.save(run.copy(replayVerified = ws.allReproduced)).getOrThrow()
        logRun(
            run = run.copy(
                outcome = outcome,
                provider = recording.provider,
                model = recording.model,
                deidentified = recording.deidentified,
                llmCalls = recording.turns.size,
                toolCalls = ws.toolOrdinal,
                inputTokens = recording.inputTokens,
                outputTokens = recording.outputTokens,
                durationMs = (clock() - startedAt).coerceAtLeast(0L),
                replayVerified = ws.allReproduced,
            ),
            kind = kind,
            replay = true,
            tag = tag,
        )
        sink(AgentEvent.Finished(outcome.name, run.id, ws.reproducedCount, ws.toolOrdinal))
    }

    // endregion

    // region Live

    private suspend fun adversary(caseId: String, sink: (AgentEvent) -> Unit) {
        val app = settings.current()
        val config = app.ai.toProviderConfig(isDesktop)
        if (config is AiProviderConfig.ReplayOnly) {
            val stored = runs.observeByCase(caseId).first().firstOrNull { it.agentKind == AgentKind.ADVERSARY }
                ?: return sink(AgentEvent.Failed(NO_PROVIDER))
            return replay(stored.id, sink)
        }
        val spec = cases.loadSpec(caseId).getOrThrow() ?: return sink(AgentEvent.Failed("Case $caseId is not installed"))
        val case = compile(spec) ?: return sink(AgentEvent.Failed("Case $caseId does not compile"))
        val keys = storedKeys(app) + listOfNotNull(
            (config as? AiProviderConfig.Cloud)?.apiKey?.takeIf { it.isNotBlank() },
            (config as? AiProviderConfig.DemoProxy)?.clientToken?.takeIf { it.isNotBlank() },
        )
        val live = try {
            executors.create(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return sink(AgentEvent.Failed(safeMessage(e, keys)))
        } ?: return sink(AgentEvent.Failed(NO_PROVIDER))

        try {
            val deidentifier = if (Deidentifier.enabledFor(config, app.ai.deidentify)) deidentifierFor(spec) else null
            val tag = telemetryTag()
            val ws = AgentWorkspace(engine, case, budgetFactory(), deidentifier, WorkspaceMode.Live, sink).withToolTelemetry(tag)
            val startedAt = clock()
            sink(AgentEvent.Started(AdversaryAgent.NAME, config.providerId, live.model.id, replay = false))
            val agent = AdversaryAgent.build(RecordingPromptExecutor(live.executor, ws), live.model, ws)

            var finalOutput = ""
            var failure: String? = null
            val outcome = try {
                finalOutput = withContext(engineDispatcher) { agent.run(AdversaryAgent.INPUT) }
                if (ws.acceptedWitness != null) AgentOutcome.WITNESS else AgentOutcome.FAILED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when {
                    ws.acceptedWitness != null -> AgentOutcome.WITNESS

                    e.causeOf<AgentBudgetExceeded>() != null -> AgentOutcome.BUDGET

                    else -> {
                        failure = safeMessage(e, keys)
                        AgentOutcome.FAILED
                    }
                }
            }

            if (failure != null && ws.recordedTurns.isEmpty()) return sink(AgentEvent.Failed(failure))

            val recording = ws.buildRecording(AdversaryAgent.NAME, config.providerId, live.model.id, AdversaryAgent.INPUT, finalOutput)
            val run = AgentRun(
                id = newId(),
                caseId = case.id,
                agentKind = AgentKind.ADVERSARY,
                provider = config.providerId,
                model = live.model.id,
                recordingJson = AgentRecordingJson.encode(recording),
                outcome = outcome,
                llmCalls = recording.turns.size,
                toolCalls = ws.toolOrdinal,
                inputTokens = recording.inputTokens,
                outputTokens = recording.outputTokens,
                durationMs = (clock() - startedAt).coerceAtLeast(0L),
                bundled = false,
                deidentified = deidentifier != null,
                replayVerified = null,
                startedAt = startedAt,
            )
            runs.save(run).getOrThrow()
            logRun(run, AgentKind.ADVERSARY, replay = false, tag = tag)
            if (ws.probesTried > 0 || ws.acceptedWitness != null) settleSession(app, config, spec, ws, outcome)

            if (failure != null) sink(AgentEvent.Failed(failure)) else sink(AgentEvent.Finished(outcome.name, run.id, 0, ws.toolOrdinal))
        } finally {
            // Each live executor owns an HTTP client: close it on every path, cancellation included.
            live.executor.close()
        }
    }

    /**
     * The Detective on [witnessId] of [caseId]: the witness's minimal probe is recorded forensically before the agent
     * starts, then the agent explains the split with the trace tools. The run is stored with the probe and the accepted
     * report embedded in its recording; nothing is rated, and no session, witness, Rigor, Resilience or case state is
     * written. Without a provider the newest stored Detective run of the case (preferring one on the same witness) is
     * replayed instead.
     */
    private suspend fun detective(caseId: String, witnessId: String, sink: (AgentEvent) -> Unit) {
        val app = settings.current()
        val config = app.ai.toProviderConfig(isDesktop)
        val witness = witnesses.get(witnessId).getOrThrow()?.takeIf { it.caseId == caseId }
        if (config is AiProviderConfig.ReplayOnly) {
            val stored = runs.observeByCase(caseId).first().filter { it.agentKind == AgentKind.DETECTIVE }
            val sameWitness = witness?.let { w -> stored.firstOrNull { AgentRecordingJson.decodeOrNull(it.recordingJson)?.witnessProbe == w.minimalProbe } }
            val chosen = sameWitness ?: stored.firstOrNull() ?: return sink(AgentEvent.Failed(NO_PROVIDER_DETECTIVE))
            return replay(chosen.id, sink)
        }
        if (witness == null) return sink(AgentEvent.Failed("Witness $witnessId of case $caseId was not found"))
        val spec = cases.loadSpec(caseId).getOrThrow() ?: return sink(AgentEvent.Failed("Case $caseId is not installed"))
        val case = compile(spec) ?: return sink(AgentEvent.Failed("Case $caseId does not compile"))
        val probe = witness.minimalProbe
        val forensic = withContext(engineDispatcher) { engine.record(case, probe) }
        if (!forensic.valid) return sink(AgentEvent.Failed(WITNESS_OUT_OF_CONTRACT))
        val keys = storedKeys(app) + listOfNotNull(
            (config as? AiProviderConfig.Cloud)?.apiKey?.takeIf { it.isNotBlank() },
            (config as? AiProviderConfig.DemoProxy)?.clientToken?.takeIf { it.isNotBlank() },
        )
        val live = try {
            executors.create(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return sink(AgentEvent.Failed(safeMessage(e, keys)))
        } ?: return sink(AgentEvent.Failed(NO_PROVIDER_DETECTIVE))

        try {
            val deidentifier = if (Deidentifier.enabledFor(config, app.ai.deidentify)) deidentifierFor(spec) else null
            val tag = telemetryTag()
            val ws = AgentWorkspace(engine, case, budgetFactory(), deidentifier, WorkspaceMode.Live, sink).withToolTelemetry(tag)
            ws.forensic = forensic
            val startedAt = clock()
            sink(AgentEvent.Started(DetectiveAgent.NAME, config.providerId, live.model.id, replay = false))
            val agent = DetectiveAgent.build(RecordingPromptExecutor(live.executor, ws), live.model, ws)

            var finalOutput = ""
            var failure: String? = null
            val outcome = try {
                finalOutput = withContext(engineDispatcher) { agent.run(DetectiveAgent.INPUT) }
                if (ws.report != null) AgentOutcome.REPORT else AgentOutcome.FAILED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when {
                    ws.report != null -> AgentOutcome.REPORT

                    e.causeOf<AgentBudgetExceeded>() != null -> AgentOutcome.BUDGET

                    else -> {
                        failure = safeMessage(e, keys)
                        AgentOutcome.FAILED
                    }
                }
            }

            if (failure != null && ws.recordedTurns.isEmpty()) return sink(AgentEvent.Failed(failure))

            val recording = ws.buildRecording(DetectiveAgent.NAME, config.providerId, live.model.id, DetectiveAgent.INPUT, finalOutput, witnessProbe = probe)
            val run = AgentRun(
                id = newId(),
                caseId = case.id,
                agentKind = AgentKind.DETECTIVE,
                provider = config.providerId,
                model = live.model.id,
                recordingJson = AgentRecordingJson.encode(recording),
                outcome = outcome,
                llmCalls = recording.turns.size,
                toolCalls = ws.toolOrdinal,
                inputTokens = recording.inputTokens,
                outputTokens = recording.outputTokens,
                durationMs = (clock() - startedAt).coerceAtLeast(0L),
                bundled = false,
                deidentified = deidentifier != null,
                replayVerified = null,
                startedAt = startedAt,
            )
            runs.save(run).getOrThrow()
            logRun(run, AgentKind.DETECTIVE, replay = false, tag = tag)

            if (failure != null) sink(AgentEvent.Failed(failure)) else sink(AgentEvent.Finished(outcome.name, run.id, 0, ws.toolOrdinal))
        } finally {
            // Each live executor owns an HTTP client: close it on every path, cancellation included.
            live.executor.close()
        }
    }

    /**
     * The Foundry on a statement, schema and contract: a 0-lane draft the agent fills with [AgentRequest.Foundry.count]
     * variants. Sources are never de-identified (the variants are written against the person's own contract). The run is
     * stored with its seed and accepted variants; nothing is rated and no case, session or witness is written. Without a
     * provider the newest stored Foundry run (preferring one of the same statement) is replayed instead.
     */
    private suspend fun foundry(request: AgentRequest.Foundry, sink: (AgentEvent) -> Unit) {
        if (request.count !in MIN_FOUNDRY_VARIANTS..CaseCompiler.MAX_LANES) return sink(AgentEvent.Failed(FOUNDRY_COUNT))
        val seed = RecordedFoundrySeed(
            title = request.title.trim().ifEmpty { AgentRequest.Foundry.DEFAULT_TITLE },
            statement = request.statement.trim(),
            schema = request.schema,
            contractSource = request.contractSource,
            count = request.count,
            returnType = request.returnType,
        )
        val case = when (val draft = compileFoundry(seed)) {
            is CompileOutcome.Failure -> return sink(AgentEvent.Failed(contractFailure(draft)))
            is CompileOutcome.Success -> draft.case
        }
        val app = settings.current()
        val config = app.ai.toProviderConfig(isDesktop)
        if (config is AiProviderConfig.ReplayOnly) {
            val stored = runs.observeAll().first().filter { it.agentKind == AgentKind.FOUNDRY }
            val sameStatement = stored.firstOrNull { AgentRecordingJson.decodeOrNull(it.recordingJson)?.foundrySeed?.statement == seed.statement }
            val chosen = sameStatement ?: stored.firstOrNull() ?: return sink(AgentEvent.Failed(NO_PROVIDER_FOUNDRY))
            return replay(chosen.id, sink)
        }
        val keys = storedKeys(app) + listOfNotNull(
            (config as? AiProviderConfig.Cloud)?.apiKey?.takeIf { it.isNotBlank() },
            (config as? AiProviderConfig.DemoProxy)?.clientToken?.takeIf { it.isNotBlank() },
        )
        val live = try {
            executors.create(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return sink(AgentEvent.Failed(safeMessage(e, keys)))
        } ?: return sink(AgentEvent.Failed(NO_PROVIDER_FOUNDRY))

        try {
            val tag = telemetryTag()
            val ws = AgentWorkspace(engine, case, budgetFactory(), deidentifier = null, mode = WorkspaceMode.Live, emit = sink).withToolTelemetry(tag)
            ws.requestedVariants = seed.count
            ws.expectedReturnType = seed.returnType
            val startedAt = clock()
            val input = FoundryAgent.input(seed.count)
            sink(AgentEvent.Started(FoundryAgent.NAME, config.providerId, live.model.id, replay = false))
            val agent = FoundryAgent.build(RecordingPromptExecutor(live.executor, ws), live.model, ws)

            var finalOutput = ""
            var failure: String? = null
            val outcome = try {
                finalOutput = withContext(engineDispatcher) { agent.run(input) }
                if (ws.variants.size >= seed.count) AgentOutcome.VARIANTS else AgentOutcome.FAILED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when {
                    ws.variants.size >= seed.count -> AgentOutcome.VARIANTS

                    e.causeOf<AgentBudgetExceeded>() != null -> AgentOutcome.BUDGET

                    else -> {
                        failure = safeMessage(e, keys)
                        AgentOutcome.FAILED
                    }
                }
            }

            if (failure != null && ws.recordedTurns.isEmpty()) return sink(AgentEvent.Failed(failure))

            val recording = ws.buildRecording(FoundryAgent.NAME, config.providerId, live.model.id, input, finalOutput, foundrySeed = seed)
            val run = AgentRun(
                id = newId(),
                caseId = case.id,
                agentKind = AgentKind.FOUNDRY,
                provider = config.providerId,
                model = live.model.id,
                recordingJson = AgentRecordingJson.encode(recording),
                outcome = outcome,
                llmCalls = recording.turns.size,
                toolCalls = ws.toolOrdinal,
                inputTokens = recording.inputTokens,
                outputTokens = recording.outputTokens,
                durationMs = (clock() - startedAt).coerceAtLeast(0L),
                bundled = false,
                deidentified = false,
                replayVerified = null,
                startedAt = startedAt,
            )
            runs.save(run).getOrThrow()
            logRun(run, AgentKind.FOUNDRY, replay = false, tag = tag)

            if (failure != null) sink(AgentEvent.Failed(failure)) else sink(AgentEvent.Finished(outcome.name, run.id, 0, ws.toolOrdinal))
        } finally {
            // Each live executor owns an HTTP client: close it on every path, cancellation included.
            live.executor.close()
        }
    }

    /** The seed's 0-lane draft, compiled on the engine dispatcher. */
    private suspend fun compileFoundry(seed: RecordedFoundrySeed): CompileOutcome = withContext(engineDispatcher) {
        engine.compileFoundryDraft(FoundryAgent.draftSpec(seed.title, seed.statement, seed.schema, seed.contractSource))
    }

    /**
     * Plays the run as an [ActorKind.AGENT] session: probe counts, the witness, and one Glicko-2 period for
     * `adversary:<model>` against the case's Resilience (the case itself is not rated, closed or changed).
     */
    private suspend fun settleSession(app: AppSettings, config: AiProviderConfig, spec: CaseSpec, ws: AgentWorkspace, outcome: AgentOutcome) {
        val now = clock()
        val actorId = actorId(config.modelId)
        val caseId = spec.manifest.id
        val session = sessions.start(caseId, ActorKind.AGENT, actorId, app.sessionSeed, platformName()).getOrThrow()
        sessions.bumpCounts(session.id, total = ws.probesTried, valid = ws.validProbesTried).getOrThrow()

        val witness = ws.acceptedWitness
        if (witness != null) {
            val split = ws.lastSplitOutcome?.takeIf { it.probe == witness } ?: engine.run(ws.case, witness)
            witnesses.save(witnessOf(caseId, session.id, witness, split, now)).getOrThrow()
        }

        val found = witness != null
        val par = spec.manifest.parProbes.coerceAtLeast(1)
        val total = ws.firstWitnessProbe ?: ws.probesTried
        val valid = ws.validProbesToFirstWitness ?: ws.validProbesTried
        val witnessElements = witness?.let { ProbeSize.of(it).elements }
        val reference = spec.manifest.referenceWitness?.let { ProbeSize.of(it).elements } ?: witnessElements ?: 0
        val efficiency = if (found) Efficiency.of(witnessElements, reference, valid, total, par) else 0
        val score = Efficiency.ratingScore(found, valid, par, revealsUsed = 0)

        val today = now.floorDiv(MILLIS_PER_DAY)
        val latest = ratings.latest(actorId).getOrThrow()
        val before = latest?.rating ?: RatingSnapshot.Default
        val player = RatingState(before.rating, before.deviation, before.volatility, latest?.at?.floorDiv(MILLIS_PER_DAY) ?: today)
        val resilience = cases.getCase(caseId).getOrThrow()?.resilience ?: RatingSnapshot.Default
        val opponent = RatingState(resilience.rating, resilience.deviation, resilience.volatility, today)
        val after = glicko.update(player, opponent, score, today, Glicko2.MIN_DEVIATION)
        val snapshot = RatingSnapshot(after.rating, after.deviation, after.volatility)

        val sessionOutcome = when (outcome) {
            AgentOutcome.WITNESS -> SessionOutcome.WITNESS
            AgentOutcome.BUDGET -> SessionOutcome.BUDGET
            else -> SessionOutcome.ABANDONED
        }
        sessions.finish(session.id, sessionOutcome, score, efficiency, before.rating, snapshot.rating, endedAt = now).getOrThrow()
        ratings.recordRating(actorId, snapshot, session.id, now, after.lastPlayedDay).getOrThrow()
    }

    private fun witnessOf(caseId: String, sessionId: String, probe: Probe, outcome: RunOutcome, now: Long): Witness {
        val split = outcome.split
        return Witness(
            id = newId(),
            caseId = caseId,
            sessionId = sessionId,
            probe = probe,
            minimalProbe = probe,
            isMinimal = false,
            splitKind = when (split) {
                is Split.State -> SplitKind.STATE
                is Split.Cost -> SplitKind.COST
                is Split.Guarded -> SplitKind.GUARD
                is Split.Output, null -> SplitKind.OUTPUT
            },
            partitionSignature = outcome.partition.signature,
            reductionEvaluations = 0,
            createdAt = now,
        )
    }

    // endregion

    // region Telemetry

    /**
     * Logs each tool call of this workspace as `agent.tool` (never its arguments or answer, only their shape), under the
     * execution's [tag] as the envelope `session`, so its calls are told apart from those of a run that was cancelled
     * (and logged no `agent.run`), a replay or another agent on the same case.
     */
    private fun AgentWorkspace.withToolTelemetry(tag: String): AgentWorkspace = apply {
        val caseId = case.id
        onToolCompleted = { ordinal, tool, argsHash, ok ->
            telemetry.log(TelemetryEvents.AGENT_TOOL, sessionId = tag, caseId = caseId) {
                put("ordinal", ordinal)
                put("tool", tool)
                put("argsHash", argsHash)
                put("ok", ok)
            }
        }
    }

    /**
     * `agent.run` for a stored verdict: counts, tokens, outcome and timing; no model reply and no key. Its `session` is
     * the execution's [tag], the one its `agent.tool` calls carry.
     */
    private fun logRun(run: AgentRun, kind: AgentKind, replay: Boolean, tag: String) {
        telemetry.log(TelemetryEvents.AGENT_RUN, sessionId = tag, caseId = run.caseId) {
            put("agent", kind.id)
            put("provider", run.provider)
            put("model", run.model)
            put("replay", replay)
            put("deidentified", run.deidentified)
            put("llmCalls", run.llmCalls)
            put("toolCalls", run.toolCalls)
            put("inputTokens", run.inputTokens)
            put("outputTokens", run.outputTokens)
            put("outcome", run.outcome.name)
            put("durationMs", run.durationMs)
            put("replayVerified", run.replayVerified)
        }
    }

    // endregion

    private suspend fun compile(spec: CaseSpec): CompiledCase? = withContext(engineDispatcher) {
        (engine.compile(spec) as? CompileOutcome.Success)?.case
    }

    private fun platformName(): String = if (isDesktop) PLATFORM_DESKTOP else PLATFORM_ANDROID

    private suspend fun storedKeys(app: AppSettings? = null): List<String> = try {
        (app ?: settings.current()).ai.keys.values.map { it.trim() }.filter { it.isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    companion object {
        const val PLATFORM_DESKTOP = "desktop"
        const val PLATFORM_ANDROID = "android"
        const val MILLIS_PER_DAY: Long = 86_400_000L
        const val REDACTED = "••••"
        const val WITNESS_OUT_OF_CONTRACT = "The witness is Out of Contract; there is nothing to explain."
        const val NO_PROVIDER_DETECTIVE = "No AI provider is set up and this case has no recorded Detective run to replay. " +
            "Add an API key or an Ollama model in Settings."
        const val MIN_FOUNDRY_VARIANTS = 2
        const val FOUNDRY_COUNT = "The Foundry writes 2 to ${CaseCompiler.MAX_LANES} variants"
        const val NO_PROVIDER_FOUNDRY = "No AI provider is set up and there is no recorded Foundry run to replay. " +
            "Add an API key or an Ollama model in Settings."
        private const val MAX_CONTRACT_DIAGNOSTICS = 3

        /** `The contract does not compile: contract.kite:1:5: ...` with at most three diagnostics. */
        fun contractFailure(failure: CompileOutcome.Failure): String = "The contract does not compile: " + failure.diagnostics.take(MAX_CONTRACT_DIAGNOSTICS).joinToString("; ")
        const val NO_PROVIDER = "No AI provider is set up and this case has no recorded Adversary run to replay. " +
            "Add an API key or an Ollama model in Settings."

        /** The rating actor of an Adversary on [modelId]. */
        fun actorId(modelId: String): String = "adversary:$modelId"

        /** The de-identification mapping of [spec]: one mapping over the contract, then the lanes. */
        fun deidentifierFor(spec: CaseSpec): Deidentifier = Deidentifier.forSources(listOf(spec.contractSource) + spec.laneSources)

        /** [error]'s message (or its type) with every one of [keys] replaced by [REDACTED]. */
        fun safeMessage(error: Throwable, keys: List<String>): String {
            var message = error.message?.takeIf { it.isNotBlank() } ?: error::class.simpleName ?: "The agent failed"
            for (key in keys.sortedByDescending { it.length }) message = message.replace(key, REDACTED)
            return message
        }

        private inline fun <reified T : Throwable> Throwable.causeOf(): T? {
            var current: Throwable? = this
            var depth = 0
            while (current != null && depth++ < MAX_CAUSE_DEPTH) {
                if (current is T) return current
                current = current.cause
            }
            return null
        }

        private const val MAX_CAUSE_DEPTH = 16
    }
}
