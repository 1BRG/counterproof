package dev.counterproof.app.ai

import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.agents.DetectiveAgent
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.ai.tools.SubmitReportTool
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.source.preferences.UserPreferences
import dev.counterproof.app.domain.model.AgentEvidenceItem
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.usecase.RunAgentUseCase
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.DetectiveScripts
import dev.counterproof.app.fixtures.DetectiveScripts.CASE
import dev.counterproof.app.fixtures.DetectiveScripts.turn
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.InMemoryAgentRunDao
import dev.counterproof.app.fixtures.ScriptedFactory
import kotlinx.coroutines.flow.first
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Detective end to end with zero network: a scripted executor stands in for the provider, the real engine records
 * the witness forensically, Koog's real strategy graph drives the seven tools, and the stored recording replays on its
 * own (even with no witness stored, like a bundled run on a fresh install).
 */
class DetectiveAgentRunnerTest {
    private class Env(scope: TestScope) {
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        val db = FakeBenchDatabase()
        val runDao = InMemoryAgentRunDao()

        // Pinned to None (replay only): a fresh install would start on the Counterproof Server.
        val settings = SettingsRepository(FakeUserPreferences(mapOf(UserPreferences.KEY_AI_PROVIDER to AiProviderKind.NONE.id)), scope.backgroundScope)
        val factory = ScriptedFactory()
        private var ids = 0
        val cases = db.caseRepository(dispatcher)
        val runs = AgentRunRepository(runDao, BackgroundExecutor(dispatcher))
        val sessions = db.sessionRepository(dispatcher, clock = { NOW }, newId = { "s${++ids}" })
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
            clock = { NOW },
            newId = { "id${++ids}" },
            replayPaceMs = 0,
            budgetFactory = { AgentBudget() },
        )
        val useCase = RunAgentUseCase(runner, runs, witnesses, sessions)

        suspend fun install() {
            cases.install(CaseFixtures.loadSpec(CASE), CaseSource.BUNDLED, corpusVersion = 5, sortOrder = 0, createdAt = 0).getOrThrow()
            witnesses.save(DetectiveScripts.witness(WITNESS)).getOrThrow()
        }

        suspend fun useProvider(kind: AiProviderKind = AiProviderKind.ANTHROPIC, deidentify: Boolean = false) {
            settings.update { it.copy(ai = AiSettings(provider = kind, keys = mapOf(kind to KEY), deidentify = deidentify)) }
        }

        suspend fun run(request: AgentRequest): List<AgentEvent> = useCase.run(request).toList()
    }

    private suspend fun TestScope.env(): Env = Env(this).also {
        runCurrent()
        it.install()
    }

    companion object {
        const val WITNESS = "w-detective"
        const val KEY = "sk-ant-api03-DETECTIVE-0123456789"
        const val NOW = 100L * 86_400_000L
        val MODEL = ModelCatalog.defaultModelId(AiProviderKind.ANTHROPIC)
    }

    @Test
    fun `a live Detective run is stored with its witness and verified report, and touches no rating or case`() = runTest {
        val e = env()
        e.useProvider()
        e.factory.script = DetectiveScripts.happy()
        val caseBefore = e.cases.getCase(CASE).getOrThrow()!!

        val live = e.run(AgentRequest.Detective(CASE, WITNESS))
        assertEquals(AgentEvent.Started(DetectiveAgent.NAME, "anthropic", MODEL, replay = false), live.first())
        val finished = assertIs<AgentEvent.Finished>(live.last())
        assertEquals(AgentOutcome.REPORT.name, finished.outcome)
        assertEquals(5, finished.toolCalls)
        assertEquals(1, e.factory.created.single().closed, "the live executor is closed")
        val returned = live.filterIsInstance<AgentEvent.ToolReturned>().associate { it.tool to it.preview }
        assertTrue(returned.getValue("first_divergence").startsWith("first divergence of lanes 0 and 1"), returned.toString())
        assertEquals(SubmitReportTool.ACCEPTED, returned.getValue("submit_report"))
        val submitted = live.filterIsInstance<AgentEvent.ReportSubmitted>().single().report
        assertEquals(5, submitted.rootCauseLine)

        val run = assertNotNull(e.runs.get(finished.runId).getOrThrow())
        assertEquals(AgentKind.DETECTIVE, run.agentKind)
        assertEquals(AgentOutcome.REPORT, run.outcome)
        assertEquals(6, run.llmCalls)
        assertFalse(run.deidentified)
        assertFalse(KEY in run.recordingJson)
        val recording = AgentRecordingJson.decode(run.recordingJson)
        assertEquals(DetectiveScripts.WITNESS_PROBE, recording.witnessProbe)
        val stored = assertNotNull(recording.report)
        assertEquals(5, stored.rootCauseLine)
        assertEquals(listOf(3L, 4L), stored.evidence.map { it.step })

        // Nothing a person owns moves: no session, no new witness, no rating, the case untouched.
        assertTrue(e.db.sessions.value.isEmpty())
        assertEquals(setOf(WITNESS), e.db.witnesses.value.keys)
        assertTrue(e.ratings.observeHistory(BenchSession.ACTOR_ME).first().isEmpty())
        assertEquals(RatingSnapshot.Default, e.ratings.currentRigor())
        val caseAfter = e.cases.getCase(CASE).getOrThrow()!!
        assertNull(caseAfter.closedAt)
        assertEquals(caseBefore.resilience, caseAfter.resilience)

        // The plain read model carries the report and the examined witness.
        val detail = assertNotNull(e.useCase.loadRunDetail(run.id).getOrThrow())
        assertEquals(WITNESS, detail.witnessId)
        val report = assertNotNull(detail.report)
        assertEquals(DetectiveScripts.SUMMARY, report.summary)
        assertEquals(DetectiveScripts.FIX, report.suggestedFix)
        assertEquals(AgentEvidenceItem(4, 5, "a[1] = 0 and a[0] = 0, so the branch is taken"), report.evidence[1])
    }

    @Test
    fun `a de-identified Detective uses agent names and its replay rebuilds the same view`() = runTest {
        val e = env()
        e.useProvider(deidentify = true)
        e.factory.script = DetectiveScripts.happy(name = "p1[v4]")

        val live = e.run(AgentRequest.Detective(CASE, WITNESS))
        val finished = assertIs<AgentEvent.Finished>(live.last())
        assertEquals(AgentOutcome.REPORT.name, finished.outcome)
        val inspected = live.filterIsInstance<AgentEvent.ToolReturned>().first { it.tool == "inspect_value" }.preview
        assertTrue(inspected.startsWith("lane 0, step 4: p1[v4] = 0"), inspected)
        val slice = live.filterIsInstance<AgentEvent.ToolReturned>().first { it.tool == "slice" }.preview
        assertTrue("p1[0], p1[1]" in slice, slice)
        val run = assertNotNull(e.runs.get(finished.runId).getOrThrow())
        assertTrue(run.deidentified)

        val replay = e.run(AgentRequest.Replay(run.id))
        assertEquals(AgentEvent.Finished(AgentOutcome.REPORT.name, run.id, 5, 5), replay.last())
        assertEquals(true, e.runs.get(run.id).getOrThrow()?.replayVerified)
    }

    @Test
    fun `a text answer before submitting is nudged and the Detective then submits a verified report`() = runTest {
        val e = env()
        e.useProvider()
        e.factory.script = listOf(
            turn(null, DetectiveScripts.readCase()),
            turn(null, DetectiveScripts.firstDivergence()),
            turn("The bug is on line 5."),
            turn(null, DetectiveScripts.submit(rootCauseLine = 9)),
            turn(null, DetectiveScripts.slice()),
            turn(null, DetectiveScripts.submit()),
            turn("Submitted."),
        )

        val live = e.run(AgentRequest.Detective(CASE, WITNESS))
        assertTrue(live.any { it is AgentEvent.NodeEntered && it.node == AgentEvent.NODE_NUDGE }, "the plain answer is nudged")
        val rejected = live.filterIsInstance<AgentEvent.ToolReturned>().first { it.tool == "submit_report" }.preview
        assertTrue(rejected.startsWith("REJECTED: root cause line 9 is not in the causal slice"), rejected)
        val finished = assertIs<AgentEvent.Finished>(live.last())
        assertEquals(AgentOutcome.REPORT.name, finished.outcome)
        assertEquals(1, live.filterIsInstance<AgentEvent.ReportSubmitted>().size)
    }

    @Test
    fun `the recording replays every tool result on its own, with no witness stored`() = runTest {
        val e = env()
        e.useProvider()
        e.factory.script = DetectiveScripts.happy()
        val finished = assertIs<AgentEvent.Finished>(e.run(AgentRequest.Detective(CASE, WITNESS)).last())

        // A fresh install with a bundled copy of the run: no witness rows at all.
        e.db.witnesses.update { emptyMap() }
        val run = assertNotNull(e.runs.get(finished.runId).getOrThrow())
        val bundled = run.copy(id = "bundled:detective-longest-run", bundled = true, replayVerified = null)
        e.runs.save(bundled).getOrThrow()

        val replay = e.run(AgentRequest.Replay(bundled.id))
        assertEquals(AgentEvent.Started(DetectiveAgent.NAME, "anthropic", MODEL, replay = true), replay.first())
        assertEquals(AgentEvent.Finished(AgentOutcome.REPORT.name, bundled.id, 5, 5), replay.last())
        assertTrue(replay.filterIsInstance<AgentEvent.ToolReturned>().all { it.reproduced == true })
        assertEquals(5, replay.filterIsInstance<AgentEvent.ReportSubmitted>().single().report.rootCauseLine)
        assertEquals(true, e.runs.get(bundled.id).getOrThrow()?.replayVerified)
        assertEquals(1, e.factory.created.size, "a replay never builds a live executor")

        // No stored witness to link to, but the report still renders.
        val detail = assertNotNull(e.useCase.loadRunDetail(bundled.id).getOrThrow())
        assertNull(detail.witnessId)
        assertNotNull(detail.report)
    }

    @Test
    fun `without a provider a stored Detective run is replayed, and without one the request fails cleanly`() = runTest {
        val e = env()
        assertEquals(listOf<AgentEvent>(AgentEvent.Failed(AgentRunner.NO_PROVIDER_DETECTIVE)), e.run(AgentRequest.Detective(CASE, WITNESS)))
        assertTrue(e.factory.created.isEmpty())

        e.useProvider()
        e.factory.script = DetectiveScripts.happy()
        val recorded = assertIs<AgentEvent.Finished>(e.run(AgentRequest.Detective(CASE, WITNESS)).last())

        // A cloud provider without its key is ReplayOnly: the stored run on the same witness is replayed.
        e.settings.update { it.copy(ai = it.ai.copy(keys = emptyMap())) }
        val fallback = e.run(AgentRequest.Detective(CASE, WITNESS))
        assertEquals(true, (fallback.first() as AgentEvent.Started).replay)
        assertEquals(AgentEvent.Finished(AgentOutcome.REPORT.name, recorded.runId, 5, 5), fallback.last())
        assertEquals(1, e.runDao.rows.value.size)
        assertEquals(1, e.factory.created.size)
    }

    @Test
    fun `an unknown or out-of-contract witness fails before any model call`() = runTest {
        val e = env()
        e.useProvider()
        assertEquals(
            listOf<AgentEvent>(AgentEvent.Failed("Witness nope of case $CASE was not found")),
            e.run(AgentRequest.Detective(CASE, "nope")),
        )
        val outside = DetectiveScripts.witness("w-outside").copy(
            probe = dev.counterproof.app.engine.probe.Probe(dev.counterproof.app.engine.probe.ProbeValue.IntArrV(emptyList())),
            minimalProbe = dev.counterproof.app.engine.probe.Probe(dev.counterproof.app.engine.probe.ProbeValue.IntArrV(emptyList())),
        )
        e.witnesses.save(outside).getOrThrow()
        assertEquals(listOf<AgentEvent>(AgentEvent.Failed(AgentRunner.WITNESS_OUT_OF_CONTRACT)), e.run(AgentRequest.Detective(CASE, "w-outside")))
        assertTrue(e.factory.created.isEmpty())
        assertTrue(e.runDao.rows.value.isEmpty())
    }
}
