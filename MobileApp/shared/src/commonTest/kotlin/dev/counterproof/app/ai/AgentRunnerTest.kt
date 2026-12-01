package dev.counterproof.app.ai

import dev.counterproof.app.ai.AdversaryStrategyTest.Companion.happyScript
import dev.counterproof.app.ai.AdversaryStrategyTest.Companion.ints
import dev.counterproof.app.ai.AdversaryStrategyTest.Companion.readCase
import dev.counterproof.app.ai.AdversaryStrategyTest.Companion.runProbe
import dev.counterproof.app.ai.AdversaryStrategyTest.Companion.submit
import dev.counterproof.app.ai.AdversaryStrategyTest.Companion.turn
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.ai.provider.ExecutorFactory
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.ai.tools.ApplyBrushTool
import dev.counterproof.app.ai.tools.ToolJson
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.source.preferences.UserPreferences
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.usecase.RunAgentUseCase
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.InMemoryAgentRunDao
import dev.counterproof.app.fixtures.ScriptedFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The agent runner end to end with zero network: a scripted executor stands in for the provider through
 * [ExecutorFactory]'s open `create`, every tool runs the real engine and Koog's real strategy graph drives the run.
 */
class AgentRunnerTest {
    private class Env(scope: TestScope, val budget: () -> AgentBudget) {
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        val db = FakeBenchDatabase()
        val runDao = InMemoryAgentRunDao()

        // Pinned to None (replay only): a fresh install would start on the Counterproof Server.
        val settings = SettingsRepository(FakeUserPreferences(mapOf(UserPreferences.KEY_AI_PROVIDER to AiProviderKind.NONE.id)), scope.backgroundScope)
        val factory = ScriptedFactory()
        var now = DAY_100
        private var ids = 0
        val cases = db.caseRepository(dispatcher)
        val runs = AgentRunRepository(runDao, BackgroundExecutor(dispatcher))
        val sessions = db.sessionRepository(dispatcher, clock = { now }, newId = { "s${++ids}" })
        val witnesses = db.witnessRepository(dispatcher)
        val ratings = db.ratingRepository(dispatcher, settings)
        val runner = AgentRunner(
            executors = factory,
            settings = settings,
            cases = cases,
            runs = runs,
            sessions = sessions,
            witnesses = witnesses,
            ratings = ratings,
            engine = CaseFixtures.engine,
            glicko = Glicko2(),
            engineDispatcher = dispatcher,
            isDesktop = true,
            clock = { now },
            newId = { "id${++ids}" },
            replayPaceMs = 0,
            budgetFactory = budget,
        )
        val useCase = RunAgentUseCase(runner, runs, witnesses, sessions)

        suspend fun install() {
            cases.install(CaseFixtures.loadSpec(CASE), CaseSource.BUNDLED, corpusVersion = 5, sortOrder = 0, createdAt = 0).getOrThrow()
        }

        suspend fun useProvider(kind: AiProviderKind, deidentify: Boolean = false, key: String = KEY) {
            settings.update { it.copy(ai = AiSettings(provider = kind, keys = mapOf(kind to key), deidentify = deidentify)) }
        }

        suspend fun run(request: AgentRequest): List<AgentEvent> = useCase.run(request).toList()
    }

    private suspend fun TestScope.env(budget: () -> AgentBudget = { AgentBudget() }): Env = Env(this, budget).also {
        runCurrent()
        it.install()
    }

    companion object {
        const val CASE = "longest-run"
        const val KEY = "sk-ant-api03-SECRET-KEY-0123456789"
        const val DAY_100 = 100L * 86_400_000L
        val MODEL = ModelCatalog.defaultModelId(AiProviderKind.ANTHROPIC)
        val ACTOR = AgentRunner.actorId(MODEL)
    }

    @Test
    fun `a live run is stored, played as an agent session, rated, and then replayed with every tool reproduced`() = runTest {
        val e = env()
        e.useProvider(AiProviderKind.ANTHROPIC)
        e.factory.script = happyScript()
        val resilienceBefore = e.cases.getCase(CASE).getOrThrow()!!.resilience

        val live = e.run(AgentRequest.Adversary(CASE))
        assertEquals(AgentEvent.Started("adversary", "anthropic", MODEL, replay = false), live.first())
        val finished = assertIs<AgentEvent.Finished>(live.last())
        assertEquals(AgentOutcome.WITNESS.name, finished.outcome)
        assertEquals(5, finished.toolCalls)
        assertEquals(1, e.factory.created.single().closed, "the live executor is closed")
        assertTrue(live.any { it is AgentEvent.NodeEntered && it.node == "returnResults" })

        val run = assertNotNull(e.runs.get(finished.runId).getOrThrow())
        assertEquals(AgentOutcome.WITNESS, run.outcome)
        assertEquals(6, run.llmCalls)
        assertEquals(5, run.toolCalls)
        assertEquals(600, run.inputTokens)
        assertFalse(run.bundled)
        assertFalse(run.deidentified)
        assertNull(run.replayVerified)
        assertFalse(KEY in run.recordingJson, "recordings never hold the key")

        // One AGENT session with its witness and an adversary rating; the person and the case are untouched.
        val session = e.db.sessions.value.values.single()
        assertEquals(ActorKind.AGENT.name, session.actorKind)
        assertEquals(ACTOR, session.actorId)
        assertEquals("WITNESS", session.outcome)
        assertEquals(2, session.probesTotal)
        assertNotNull(session.ratingAfter)
        val witness = e.db.witnesses.value.values.single()
        assertEquals(session.id, witness.sessionId)
        assertEquals(CASE, witness.caseId)
        val actorRows = e.ratings.observeHistory(ACTOR).first()
        assertEquals(1, actorRows.size)
        assertTrue(actorRows.single().rating.rating > RatingSnapshot.DEFAULT_RATING, "a clean witness raises the actor's Rigor")
        assertTrue(e.ratings.observeHistory(BenchSession.ACTOR_ME).first().isEmpty())
        assertEquals(RatingSnapshot.Default, e.ratings.currentRigor())
        val caseAfter = e.cases.getCase(CASE).getOrThrow()!!
        assertNull(caseAfter.closedAt, "an agent never closes the person's case")
        assertEquals(resilienceBefore, caseAfter.resilience)

        // Replay through the use case: the same graph, every tool result reproduced, nothing duplicated.
        val replay = e.run(AgentRequest.Replay(run.id))
        assertEquals(AgentEvent.Started("adversary", "anthropic", MODEL, replay = true), replay.first())
        assertEquals(AgentEvent.Finished(AgentOutcome.WITNESS.name, run.id, 5, 5), replay.last())
        assertTrue(replay.filterIsInstance<AgentEvent.ToolReturned>().all { it.reproduced == true })
        assertEquals(true, e.runs.get(run.id).getOrThrow()?.replayVerified)
        assertEquals(1, e.runDao.rows.value.size)
        assertEquals(1, e.db.sessions.value.size)
        assertEquals(1, e.db.witnesses.value.size)
        assertEquals(1, e.ratings.observeHistory(ACTOR).first().size)
        assertEquals(1, e.factory.created.size, "a replay never builds a live executor")

        val exported = e.useCase.exportRecordingJson(run.id).getOrThrow()
        assertEquals(6, AgentRecordingJson.decode(exported).turns.size)
        assertFalse(KEY in exported)
        assertTrue(e.useCase.exportRecordingJson("missing").isFailure)
    }

    @Test
    fun `a spent model-call budget ends with a BUDGET run that also replays`() = runTest {
        val e = env(budget = { AgentBudget(maxLlmCalls = 2) })
        e.useProvider(AiProviderKind.ANTHROPIC)
        e.factory.script = happyScript()

        val live = e.run(AgentRequest.Adversary(CASE))
        val finished = assertIs<AgentEvent.Finished>(live.last())
        assertEquals(AgentOutcome.BUDGET.name, finished.outcome)
        assertEquals(1, e.factory.created.single().closed)
        val run = assertNotNull(e.runs.get(finished.runId).getOrThrow())
        assertEquals(AgentOutcome.BUDGET, run.outcome)
        assertEquals(2, run.llmCalls)
        assertEquals("BUDGET", e.db.sessions.value.values.single().outcome, "it probed once, so it was played")
        assertTrue(e.db.witnesses.value.isEmpty())

        val replay = e.run(AgentRequest.Replay(run.id))
        assertEquals(AgentEvent.Finished(AgentOutcome.BUDGET.name, run.id, 2, 2), replay.last())
        assertEquals(true, e.runs.get(run.id).getOrThrow()?.replayVerified)
    }

    @Test
    fun `without a provider the newest stored run is replayed, and without one the run fails cleanly`() = runTest {
        val e = env()
        val none = e.run(AgentRequest.Adversary(CASE))
        assertEquals(listOf<AgentEvent>(AgentEvent.Failed(AgentRunner.NO_PROVIDER)), none)
        assertTrue(e.factory.created.isEmpty())

        e.useProvider(AiProviderKind.OPENAI)
        e.factory.script = happyScript()
        val recorded = assertIs<AgentEvent.Finished>(e.run(AgentRequest.Adversary(CASE)).last())

        // A cloud provider without its key falls back to ReplayOnly.
        e.settings.update { it.copy(ai = it.ai.copy(keys = emptyMap())) }
        val fallback = e.run(AgentRequest.Adversary(CASE))
        assertEquals(true, (fallback.first() as AgentEvent.Started).replay)
        assertEquals(AgentEvent.Finished(AgentOutcome.WITNESS.name, recorded.runId, 5, 5), fallback.last())
        assertEquals(1, e.factory.created.size)
        assertEquals(1, e.runDao.rows.value.size)
    }

    @Test
    fun `a de-identified live run maps parameter names and its replay rebuilds the same view`() = runTest {
        val e = env()
        e.useProvider(AiProviderKind.ANTHROPIC, deidentify = true)
        val brush = ToolJson.json.encodeToString(ApplyBrushTool.Args.serializer(), ApplyBrushTool.Args("p1", "all-equal", size = 3, seed = 5))
        e.factory.script = listOf(
            turn(null, readCase()),
            turn(null, AdversaryStrategyTest.call(ApplyBrushTool.NAME, brush)),
            turn(null, runProbe(ints(5, 5))),
            turn(null, submit(ints(5, 5))),
            turn("Done."),
        )

        val live = e.run(AgentRequest.Adversary(CASE))
        val finished = assertIs<AgentEvent.Finished>(live.last())
        assertEquals(AgentOutcome.WITNESS.name, finished.outcome)
        val previews = live.filterIsInstance<AgentEvent.ToolReturned>().associate { it.tool to it.preview }
        assertTrue(previews.getValue(ApplyBrushTool.NAME).startsWith("""{"values":"""), previews.toString())
        assertTrue(previews.getValue("run_probe").startsWith("valid: yes"), previews.toString())
        val run = assertNotNull(e.runs.get(finished.runId).getOrThrow())
        assertTrue(run.deidentified)
        assertTrue(AgentRecordingJson.decode(run.recordingJson).deidentified)
        assertEquals(Probe(ProbeValue.IntArrV(listOf(5, 5))), e.db.witnesses.value.values.single().let { dev.counterproof.app.engine.probe.ProbeJson.decode(it.probeJson) })

        val replay = e.run(AgentRequest.Replay(run.id))
        assertEquals(AgentEvent.Finished(AgentOutcome.WITNESS.name, run.id, 4, 4), replay.last())
        assertEquals(true, e.runs.get(run.id).getOrThrow()?.replayVerified)
    }

    @Test
    fun `provider failures become a Failed event without the key, and the executor is still closed`() = runTest {
        val e = env()
        e.useProvider(AiProviderKind.ANTHROPIC)
        e.factory.failure = IllegalStateException("401 Unauthorized: invalid x-api-key $KEY")

        val events = e.run(AgentRequest.Adversary(CASE))
        val failed = assertIs<AgentEvent.Failed>(events.last())
        assertFalse(KEY in failed.message, failed.message)
        assertFalse(events.any { KEY in it.toString() })
        assertTrue(AgentRunner.REDACTED in failed.message, failed.message)
        assertEquals(1, e.factory.created.single().closed)
        assertTrue(e.runDao.rows.value.isEmpty(), "a run that never got a model turn is not stored")
        assertTrue(e.db.sessions.value.isEmpty())
    }

    @Test
    fun `unknown runs, unknown cases, unknown witnesses and bad Foundry requests fail cleanly`() = runTest {
        val e = env()
        assertIs<AgentEvent.Failed>(e.run(AgentRequest.Replay("nope")).single())
        e.useProvider(AiProviderKind.GOOGLE)
        assertIs<AgentEvent.Failed>(e.run(AgentRequest.Adversary("no-such-case")).single())
        assertEquals(AgentEvent.Failed("Witness w1 of case $CASE was not found"), e.run(AgentRequest.Detective(CASE, "w1")).single())
        val tooMany = AgentRequest.Foundry("Sum.", CaseFixtures.intArraySchema(), CaseFixtures.INT_ARRAY_CONTRACT, 8)
        assertEquals(AgentEvent.Failed(AgentRunner.FOUNDRY_COUNT), e.run(tooMany).single())
        val badContract = AgentRequest.Foundry("Sum.", CaseFixtures.intArraySchema(), "fun contract(b: IntArray) {\n}", 2)
        val failed = assertIs<AgentEvent.Failed>(e.run(badContract).single())
        assertTrue(failed.message.startsWith("The contract does not compile: contract.kite:"), failed.message)
        assertTrue(e.factory.created.isEmpty(), "no executor is created for a request that cannot start")
    }
}
