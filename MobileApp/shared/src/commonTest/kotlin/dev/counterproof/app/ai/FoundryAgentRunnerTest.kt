package dev.counterproof.app.ai

import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.agents.FoundryAgent
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.ai.tools.SubmitVariantTool
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.usecase.RunAgentUseCase
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.FoundryScripts
import dev.counterproof.app.fixtures.InMemoryAgentRunDao
import dev.counterproof.app.fixtures.ScriptedFactory
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The Foundry end to end with zero network: a scripted executor stands in for the provider, Koog's real strategy graph
 * drives the five tools over a draft that starts with no lanes, and the stored recording replays on a database with no
 * case installed (like a bundled run on a fresh install), reproducing every tool result.
 */
class FoundryAgentRunnerTest {
    private class Env(scope: TestScope, budget: () -> AgentBudget = { AgentBudget() }) {
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        val db = FakeBenchDatabase()
        val runDao = InMemoryAgentRunDao()
        val settings = SettingsRepository(FakeUserPreferences(), scope.backgroundScope)
        val factory = ScriptedFactory()
        private var ids = 0
        val cases = db.caseRepository(dispatcher)
        val runs = AgentRunRepository(runDao, BackgroundExecutor(dispatcher))
        val sessions = db.sessionRepository(dispatcher, clock = { NOW }, newId = { "s${++ids}" })
        val witnesses = db.witnessRepository(dispatcher)
        val runner = AgentRunner(
            executors = factory,
            settings = settings,
            cases = cases,
            runs = runs,
            sessions = sessions,
            witnesses = witnesses,
            ratings = db.ratingRepository(dispatcher, settings),
            engine = CaseFixtures.engine,
            glicko = Glicko2(),
            engineDispatcher = dispatcher,
            isDesktop = true,
            clock = { NOW },
            newId = { "id${++ids}" },
            replayPaceMs = 0,
            budgetFactory = budget,
        )
        val useCase = RunAgentUseCase(runner, runs, witnesses, sessions)

        suspend fun useProvider(deidentify: Boolean = false) {
            settings.update { it.copy(ai = AiSettings(provider = AiProviderKind.ANTHROPIC, keys = mapOf(AiProviderKind.ANTHROPIC to KEY), deidentify = deidentify)) }
        }

        suspend fun replayOnly() {
            settings.update { it.copy(ai = AiSettings(provider = AiProviderKind.NONE)) }
        }

        suspend fun run(request: AgentRequest): List<AgentEvent> = useCase.run(request).toList()
    }

    private fun TestScope.env(budget: () -> AgentBudget = { AgentBudget() }): Env = Env(this, budget).also { runCurrent() }

    companion object {
        const val KEY = "sk-ant-api03-FOUNDRY-0123456789"
        const val NOW = 100L * 86_400_000L
        val MODEL = ModelCatalog.defaultModelId(AiProviderKind.ANTHROPIC)
    }

    @Test
    fun `a live Foundry run writes three variants, is stored with its seed and touches no case`() = runTest {
        val e = env()
        // De-identification is on, but the Foundry never de-identifies: it writes code against the person's contract.
        e.useProvider(deidentify = true)
        e.factory.script = FoundryScripts.happy()

        val live = e.run(FoundryScripts.request())
        assertEquals(AgentEvent.Started(FoundryAgent.NAME, "anthropic", MODEL, replay = false), live.first())
        val finished = assertIs<AgentEvent.Finished>(live.last())
        assertEquals(AgentOutcome.VARIANTS.name, finished.outcome)
        assertEquals(10, finished.toolCalls)
        assertEquals(1, e.factory.created.single().closed, "the live executor is closed")
        val submitted = live.filterIsInstance<AgentEvent.VariantSubmitted>()
        assertEquals(listOf(0, 1, 2), submitted.map { it.lane })
        assertEquals(listOf("Sort + merge", "In-place stack", "Strict overlap"), submitted.map { it.label })
        assertEquals(FoundryScripts.STRICT, submitted[2].source)
        val returned = live.filterIsInstance<AgentEvent.ToolReturned>()
        assertTrue(returned.first { it.tool == "compile_kite" }.preview.startsWith("OK: fun solve(intervals: List<Interval>)"))
        assertTrue(returned.filter { it.tool == "run_probe" }.all { "draft" in it.preview }, "staged candidates are probed before submitting")
        assertEquals(3, returned.count { it.tool == SubmitVariantTool.NAME && it.preview.startsWith(SubmitVariantTool.ACCEPTED) })

        val run = assertNotNull(e.runs.get(finished.runId).getOrThrow())
        assertEquals(AgentKind.FOUNDRY, run.agentKind)
        assertEquals(FoundryAgent.DRAFT_CASE_ID, run.caseId)
        assertEquals(AgentOutcome.VARIANTS, run.outcome)
        assertEquals(11, run.llmCalls)
        assertFalse(run.deidentified)
        assertFalse(KEY in run.recordingJson)
        val recording = AgentRecordingJson.decode(run.recordingJson)
        assertEquals(FoundryAgent.input(3), recording.input)
        val seed = assertNotNull(recording.foundrySeed)
        assertEquals(FoundryScripts.STATEMENT, seed.statement)
        assertEquals(FoundryScripts.SCHEMA, seed.schema)
        assertEquals(FoundryScripts.CONTRACT, seed.contractSource)
        assertEquals(3, seed.count)
        assertEquals(FoundryScripts.RETURN_TYPE, seed.returnType)
        assertEquals(listOf("Sort + merge", "In-place stack", "Strict overlap"), assertNotNull(recording.variants).map { it.label })

        // Nothing a person owns moves: no case installed, no session, no witness.
        assertTrue(e.cases.getAll().getOrThrow().isEmpty())
        assertTrue(e.db.sessions.value.isEmpty())
        assertTrue(e.db.witnesses.value.isEmpty())

        // The plain read model carries the variants and the seed.
        val detail = assertNotNull(e.useCase.loadRunDetail(run.id).getOrThrow())
        assertEquals(listOf(0, 1, 2), detail.variants.map { it.lane })
        assertEquals(FoundryScripts.SORT_MERGE, detail.variants[0].source)
        assertEquals(FoundryScripts.TITLE, assertNotNull(detail.foundrySeed).title)
        assertEquals(null, detail.witnessId)
    }

    @Test
    fun `the stored run replays with no case installed and reproduces every tool result`() = runTest {
        val e = env()
        e.useProvider()
        e.factory.script = FoundryScripts.happy()
        val runId = assertIs<AgentEvent.Finished>(e.run(FoundryScripts.request()).last()).runId

        val replay = e.run(AgentRequest.Replay(runId))
        assertEquals(AgentEvent.Started(FoundryAgent.NAME, "anthropic", MODEL, replay = true), replay.first())
        assertEquals(AgentEvent.Finished(AgentOutcome.VARIANTS.name, runId, 10, 10), replay.last())
        assertTrue(replay.filterIsInstance<AgentEvent.ToolReturned>().all { it.reproduced == true })
        assertEquals(listOf(0, 1, 2), replay.filterIsInstance<AgentEvent.VariantSubmitted>().map { it.lane })
        assertEquals(true, e.runs.get(runId).getOrThrow()?.replayVerified)
        assertEquals(1, e.factory.created.size, "a replay creates no executor")
        assertTrue(e.cases.getAll().getOrThrow().isEmpty())

        // The same recording on a fresh database (a bundled run on a fresh install) replays just as well.
        val fresh = env()
        val stored = assertNotNull(e.runs.get(runId).getOrThrow()).copy(id = "bundled:foundry-merge-intervals", bundled = true, replayVerified = null)
        fresh.runs.save(stored).getOrThrow()
        val bundled = fresh.run(AgentRequest.Replay(stored.id))
        assertEquals(AgentEvent.Finished(AgentOutcome.VARIANTS.name, stored.id, 10, 10), bundled.last())
        assertEquals(3, bundled.count { it is AgentEvent.VariantSubmitted })
    }

    @Test
    fun `an early answer is nudged until every requested variant is in`() = runTest {
        val e = env()
        e.useProvider()
        e.factory.script = FoundryScripts.earlyAnswer()

        val live = e.run(FoundryScripts.request())
        assertEquals(AgentOutcome.VARIANTS.name, assertIs<AgentEvent.Finished>(live.last()).outcome)
        assertEquals(1, live.count { it == AgentEvent.NodeEntered(AgentEvent.NODE_NUDGE) })
        assertEquals(3, live.count { it is AgentEvent.VariantSubmitted })
    }

    @Test
    fun `a run that spends its model calls is stored as BUDGET with the variants it got`() = runTest {
        val e = env { AgentBudget(maxLlmCalls = 5) }
        e.useProvider()
        e.factory.script = FoundryScripts.happy()

        val live = e.run(FoundryScripts.request())
        val finished = assertIs<AgentEvent.Finished>(live.last())
        assertEquals(AgentOutcome.BUDGET.name, finished.outcome)
        val run = assertNotNull(e.runs.get(finished.runId).getOrThrow())
        assertEquals(AgentOutcome.BUDGET, run.outcome)
        assertEquals(1, AgentRecordingJson.decode(run.recordingJson).variants?.size)
    }

    @Test
    fun `with no provider the newest stored Foundry run is replayed, else the request fails`() = runTest {
        val e = env()
        e.replayOnly()
        assertEquals(AgentEvent.Failed(AgentRunner.NO_PROVIDER_FOUNDRY), e.run(FoundryScripts.request()).single())

        e.useProvider()
        e.factory.script = FoundryScripts.happy()
        val runId = assertIs<AgentEvent.Finished>(e.run(FoundryScripts.request()).last()).runId

        e.replayOnly()
        val fallback = e.run(FoundryScripts.request(statement = "Another statement entirely."))
        assertEquals(AgentEvent.Started(FoundryAgent.NAME, "anthropic", MODEL, replay = true), fallback.first())
        assertEquals(AgentEvent.Finished(AgentOutcome.VARIANTS.name, runId, 10, 10), fallback.last())
        assertEquals(1, e.factory.created.size, "replay-only creates no executor")
    }
}
