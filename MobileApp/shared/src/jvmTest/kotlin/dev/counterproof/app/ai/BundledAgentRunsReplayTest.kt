package dev.counterproof.app.ai

import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.agents.FoundryAgent
import dev.counterproof.app.ai.executor.AgentRecording
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.ai.provider.ExecutorFactory
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.corpus.AgentRunIndex
import dev.counterproof.app.data.corpus.BundledAgentRuns
import dev.counterproof.app.data.corpus.CorpusInstaller
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RatingRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.source.local.AppDatabase
import dev.counterproof.app.data.source.local.inMemoryDatabase
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AgentRun
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.readBundledBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * CI gate for the recordings bundled under `files/agent_runs/`: each one is clean (no key, no local path, no raw
 * provider response), self-contained for a fresh install, and replays through the real Koog strategy against the real
 * [dev.counterproof.app.engine.run.BenchEngine] with every tool call reproducing its recorded result. A VM or tool change
 * that breaks a bundled demo run fails here instead of in front of a judge.
 */
class BundledAgentRunsReplayTest {
    private lateinit var database: AppDatabase

    @BeforeTest
    fun setUp() {
        database = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() {
        database.close()
    }

    private class Env(scope: TestScope, db: AppDatabase) {
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        private val io = BackgroundExecutor(Dispatchers.Default)
        val settings = SettingsRepository(FakeUserPreferences(), scope.backgroundScope)
        val cases = CaseRepository(db.caseDao(), db.laneDao(), io)
        val runs = AgentRunRepository(db.agentRunDao(), io)
        private var ids = 0
        val runner = AgentRunner(
            executors = ExecutorFactory(),
            settings = settings,
            cases = cases,
            runs = runs,
            sessions = SessionRepository(db.sessionDao(), db.probeAttemptDao(), io, clock = { NOW }, newId = { "s${++ids}" }),
            witnesses = WitnessRepository(db.witnessDao(), io),
            ratings = RatingRepository(settings, db.ratingHistoryDao(), io),
            engine = CaseFixtures.engine,
            glicko = Glicko2(),
            engineDispatcher = dispatcher,
            isDesktop = true,
            clock = { NOW },
            newId = { "id${++ids}" },
            replayPaceMs = 0L,
        )
    }

    companion object {
        const val NOW = 100L * 86_400_000L
        const val ADVERSARY = "adversary-interval-cover-longest.json"
        const val DETECTIVE = "detective-first-occurrence.json"
        const val FOUNDRY = "foundry-merge-intervals.json"
        val FILES = listOf(ADVERSARY, DETECTIVE, FOUNDRY)

        private val leaks = listOf("AIza", "x-goog-api-key", "/Users/", "Users\\", "/home/")

        /** Serialised Koog turns carry `"rawResponse":null`; anything else there is a provider payload. */
        private val rawResponse = Regex("""rawResponse\\?":(?!null)""")

        private suspend fun read(file: String): String = readBundledBytes("${CorpusInstaller.AGENT_RUN_DIR}/$file").decodeToString()
    }

    @Test
    fun `the run index lists every bundled recording in order`() = runTest {
        val text = readBundledBytes(CorpusInstaller.AGENT_RUN_INDEX_FILE).decodeToString()
        val index = Json.decodeFromString(AgentRunIndex.serializer(), text)
        assertEquals(FILES, index.runs)
    }

    @Test
    fun `bundled recordings carry no key, local path or raw provider response`() = runTest {
        for (file in FILES) {
            val text = read(file)
            for (leak in leaks) assertFalse(leak in text, "$file contains '$leak'")
            assertNull(rawResponse.find(text), "$file contains a non-null rawResponse")
        }
    }

    @Test
    fun `the Bug Hunter run replays to a reproduced witness`() = runTest(timeout = 5.minutes) {
        val (events, recording) = replay(ADVERSARY, AgentKind.ADVERSARY)
        assertEquals("interval-cover-longest", recording.caseId)
        assertTrue(events.filterIsInstance<AgentEvent.ProbeTried>().any { it.split }, "no splitting probe was tried")
    }

    @Test
    fun `the Explainer run replays its witness and report with no witness stored`() = runTest(timeout = 5.minutes) {
        val (events, recording) = replay(DETECTIVE, AgentKind.DETECTIVE)
        assertNotNull(recording.witnessProbe, "the recording must carry its witness for a fresh install")
        val recorded = assertNotNull(recording.report, "the recording must carry its report")
        val submitted = events.filterIsInstance<AgentEvent.ReportSubmitted>().single().report
        assertEquals(recorded.rootCauseLine, submitted.rootCauseLine)
        assertEquals(recorded.summary, submitted.summary)
    }

    @Test
    fun `the Puzzle Creator run rebuilds its draft and replays every variant with no case installed`() = runTest(timeout = 5.minutes) {
        val (events, recording) = replay(FOUNDRY, AgentKind.FOUNDRY, installCase = false)
        assertEquals(FoundryAgent.DRAFT_CASE_ID, recording.caseId)
        val seed = assertNotNull(recording.foundrySeed, "the recording must carry its Foundry request")
        val variants = assertNotNull(recording.variants, "the recording must carry its variants")
        assertEquals(seed.count, variants.size)
        val submitted = events.filterIsInstance<AgentEvent.VariantSubmitted>()
        assertEquals(seed.count, submitted.size)
        assertEquals(variants.map { it.lane }, submitted.map { it.lane })
    }

    /**
     * Stores [file] as a bundled run (installing its real corpus case unless [installCase] is false), replays it and
     * checks what every replay must show: no failure, the agent's success outcome, every tool call reproduced, and the
     * run marked verified.
     */
    private suspend fun TestScope.replay(file: String, kind: AgentKind, installCase: Boolean = true): Pair<List<AgentEvent>, AgentRecording> {
        val env = Env(this, database)
        val text = read(file)
        val run = BundledAgentRuns.decode(file, text, installedAt = NOW)
        assertEquals(AgentRun.bundledId(file), run.id)
        assertEquals(kind, run.agentKind)
        assertTrue(run.bundled)
        val recording = AgentRecordingJson.decode(text)
        assertEquals(Kite.VM_VERSION, recording.vmVersion, "$file was recorded on another VM version")
        if (installCase) {
            env.cases.install(CaseFixtures.loadSpec(recording.caseId), CaseSource.BUNDLED, corpusVersion = 7, sortOrder = 0, createdAt = 0).getOrThrow()
        }
        env.runs.save(run).getOrThrow()

        val events = mutableListOf<AgentEvent>()
        launch { env.runner.run(AgentRequest.Replay(run.id)).toList(events) }.join()

        assertTrue(events.none { it is AgentEvent.Failed }, "$file failed: ${events.filterIsInstance<AgentEvent.Failed>()}")
        val finished = events.filterIsInstance<AgentEvent.Finished>().single()
        assertEquals(AgentOutcome.successOf(kind).name, finished.outcome, file)
        assertEquals(run.id, finished.runId)
        assertTrue(finished.toolCalls > 0, "$file made no tool calls")
        assertEquals(finished.toolCalls, finished.reproduced, "$file: not every tool call reproduced")
        val returned = events.filterIsInstance<AgentEvent.ToolReturned>()
        assertEquals(finished.toolCalls, returned.size)
        returned.forEach { assertEquals(true, it.reproduced, "$file: ${it.tool} #${it.ordinal} did not reproduce") }
        assertEquals(true, env.runs.get(run.id).getOrThrow()?.replayVerified, "$file: replay not stored as verified")
        return events to recording
    }
}
