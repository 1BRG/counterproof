package dev.counterproof.app.data.source.local

import dev.counterproof.app.ai.executor.AgentRecording
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.ai.executor.RecordedToolResult
import dev.counterproof.app.ai.executor.RecordedTurn
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.corpus.CorpusInstaller
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.UserDataRepository
import dev.counterproof.app.data.source.local.entity.AgentRunEntity
import dev.counterproof.app.data.source.local.entity.CapsuleEntity
import dev.counterproof.app.data.source.local.entity.DistilledSuiteEntity
import dev.counterproof.app.data.source.local.entity.RatingHistoryEntity
import dev.counterproof.app.data.source.local.entity.RulingEntity
import dev.counterproof.app.data.source.local.entity.SessionEntity
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.data.source.local.entity.TunnelRunEntity
import dev.counterproof.app.data.source.local.entity.WitnessEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AgentRun
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.LaneStatus
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.usecase.ClearUserDataUseCase
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.readBundledBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Room 3 tests for `AgentRunDao`, `AgentRunRepository`, the bundled-run install and `ClearUserDataUseCase`. */
class AgentRunDaoTest {
    private lateinit var database: AppDatabase
    private val executor = BackgroundExecutor(Dispatchers.Default)

    @BeforeTest
    fun setUp() {
        database = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() {
        database.close()
    }

    private fun run(id: String, caseId: String = "longest-run", startedAt: Long = 1, bundled: Boolean = false) = AgentRun(
        id = id,
        caseId = caseId,
        agentKind = AgentKind.ADVERSARY,
        provider = "openai",
        model = "gpt-4o",
        recordingJson = "{}",
        outcome = AgentOutcome.WITNESS,
        llmCalls = 6,
        toolCalls = 9,
        inputTokens = 1200,
        outputTokens = 300,
        durationMs = 4_000,
        bundled = bundled,
        deidentified = true,
        replayVerified = null,
        startedAt = startedAt,
    )

    private fun recordingJson(caseId: String = "longest-run") = AgentRecordingJson.encode(
        AgentRecording(
            agent = "adversary",
            caseId = caseId,
            provider = "anthropic",
            model = "claude-sonnet-4-5",
            vmVersion = Kite.VM_VERSION,
            input = "Find a witness for this case.",
            turns = listOf(RecordedTurn(text = "Reading the case.", inputTokens = 100, outputTokens = 20), RecordedTurn(text = "Done.", inputTokens = 150, outputTokens = 10)),
            toolResults = listOf(RecordedToolResult("read_case", "0000000000000001", "0000000000000002", "case longest-run")),
            finalOutput = "Done.",
        ),
    )

    @Test
    fun `agent runs round-trip through the repository, newest first`() = runTest {
        val repo = AgentRunRepository(database.agentRunDao(), executor)

        repo.save(run("a", startedAt = 10)).getOrThrow()
        repo.save(run("b", startedAt = 30, bundled = true)).getOrThrow()
        repo.save(run("c", caseId = "midpoint-overflow", startedAt = 20)).getOrThrow()

        assertEquals(run("a", startedAt = 10), repo.get("a").getOrThrow())
        assertNull(repo.get("missing").getOrThrow())
        assertEquals(listOf("b", "c", "a"), repo.observeAll().first().map { it.id })
        assertEquals(listOf("b", "a"), repo.observeByCase("longest-run").first().map { it.id })
        assertEquals(1, repo.countBundled().getOrThrow())

        repo.save(run("a", startedAt = 10).copy(replayVerified = true, outcome = AgentOutcome.BUDGET)).getOrThrow()
        assertEquals(true, repo.get("a").getOrThrow()?.replayVerified)
        assertEquals(AgentOutcome.BUDGET, repo.get("a").getOrThrow()?.outcome)
    }

    @Test
    fun `unknown enum names written by a newer build read safely`() {
        val entity = AgentRunEntity("x", "c", "CRITIC", "openai", "m", "{}", "TIMEOUT", 1, 1, null, null, 0, false, false, null, 0)

        val model = entity.toModel()

        assertEquals(AgentKind.ADVERSARY, model.agentKind)
        assertEquals(AgentOutcome.FAILED, model.outcome)
    }

    @Test
    fun `bundled agent runs install from their index and are not installed twice`() = runTest {
        val prefs = FakeUserPreferences()
        val settings = SettingsRepository(prefs, backgroundScope)
        runCurrent()
        val cases = CaseRepository(database.caseDao(), database.laneDao(), executor)
        val runs = AgentRunRepository(database.agentRunDao(), executor)
        val files = mapOf(
            "files/corpus/index.json" to """{"corpusVersion":${CaseFixtures.corpusVersion()},"cases":["longest-run"]}""",
            "files/agent_runs/index.json" to """{"runs":["adversary-longest-run.json","broken.json","missing.json"]}""",
            "files/agent_runs/adversary-longest-run.json" to recordingJson(),
            "files/agent_runs/broken.json" to """{"agent":"nobody"}""",
        )
        val readBytes: suspend (String) -> ByteArray = { path ->
            files[path]?.encodeToByteArray() ?: if (path.startsWith("files/agent_runs/")) error("no such file") else readBundledBytes(path)
        }
        val installer = CorpusInstaller(BenchEngine(), cases, settings, readBytes, clock = { 5_000L }, agentRuns = runs)

        val report = installer.install()

        assertEquals(listOf("adversary-longest-run.json"), report.agentRunsInstalled)
        assertEquals(setOf("broken.json", "missing.json"), report.agentRunsSkipped.keys)
        val stored = assertNotNull(runs.get("bundled:adversary-longest-run").getOrThrow())
        assertEquals(AgentKind.ADVERSARY, stored.agentKind)
        assertEquals(AgentOutcome.WITNESS, stored.outcome)
        assertEquals("anthropic", stored.provider)
        assertEquals(2, stored.llmCalls)
        assertEquals(1, stored.toolCalls)
        assertEquals(250, stored.inputTokens)
        assertEquals(30, stored.outputTokens)
        assertTrue(stored.bundled)
        assertNull(stored.replayVerified)
        assertEquals(5_000L, stored.startedAt)
        assertEquals("longest-run", AgentRecordingJson.decode(stored.recordingJson).caseId)

        // Up to date: the corpus is not rewritten, and an already stored run is not stored twice.
        val again = installer.install()
        assertTrue(again.upToDate)
        assertTrue(again.agentRunsInstalled.isEmpty())
        assertEquals(1, runs.countBundled().getOrThrow())
    }

    @Test
    fun `a missing or empty agent-run index installs nothing`() = runTest {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val cases = CaseRepository(database.caseDao(), database.laneDao(), executor)
        val runs = AgentRunRepository(database.agentRunDao(), executor)
        val index = """{"corpusVersion":${CaseFixtures.corpusVersion()},"cases":["longest-run"]}"""
        val readBytes: suspend (String) -> ByteArray = { path ->
            when (path) {
                CorpusInstaller.INDEX_FILE -> index.encodeToByteArray()
                CorpusInstaller.AGENT_RUN_INDEX_FILE -> """{"runs": []}""".encodeToByteArray()
                else -> readBundledBytes(path)
            }
        }

        val report = CorpusInstaller(BenchEngine(), cases, settings, readBytes, agentRuns = runs).install()
        assertTrue(report.agentRunsInstalled.isEmpty())
        assertTrue(report.agentRunsSkipped.isEmpty())
        assertEquals(0, runs.countBundled().getOrThrow())

        val withoutIndex: suspend (String) -> ByteArray = { path ->
            if (path == CorpusInstaller.AGENT_RUN_INDEX_FILE) error("not bundled") else readBytes(path)
        }
        assertEquals(null, CorpusInstaller(BenchEngine(), cases, settings, withoutIndex, agentRuns = runs).readAgentRunIndex())
    }

    @Test
    fun `delete all data wipes user rows and resets bundled progress while keeping the corpus`() = runTest {
        val prefs = FakeUserPreferences()
        val settings = SettingsRepository(prefs, backgroundScope)
        runCurrent()
        val cases = CaseRepository(database.caseDao(), database.laneDao(), executor)
        val runs = AgentRunRepository(database.agentRunDao(), executor)
        val holder = BenchSessionHolder()
        val bundledSpec = CaseFixtures.loadSpec("longest-run")
        cases.install(bundledSpec, CaseSource.BUNDLED, corpusVersion = 5, sortOrder = 0, createdAt = 1).getOrThrow()
        val base = CaseFixtures.loadSpec("midpoint-overflow")
        val importedSpec = base.copy(manifest = base.manifest.copy(id = "my-case"))
        cases.install(importedSpec, CaseSource.IMPORTED, corpusVersion = 0, sortOrder = 99, createdAt = 2).getOrThrow()

        // Progress and user rows everywhere.
        cases.markClosed("longest-run", at = 50, efficiency = 80).getOrThrow()
        cases.updateResilience("longest-run", RatingSnapshot(1234.0, 60.0, 0.07)).getOrThrow()
        val laneId = cases.getLanes("longest-run").getOrThrow().first().id
        cases.setLaneStatus(laneId, LaneStatus.STRUCK, "r1").getOrThrow()
        database.sessionDao().upsert(SessionEntity("s1", "longest-run", "HUMAN", "me", 42, "desktop-jvm", startedAt = 3))
        database.witnessDao().upsert(WitnessEntity("w1", "longest-run", "s1", "{}", "{}", isMinimal = true, splitKind = "OUTPUT", partitionSignature = "0|1", reductionEvaluations = 1, createdAt = 4))
        database.rulingDao().upsert(RulingEntity("r1", "longest-run", "s1", "k", "0|1", "{}", "{}", "STRIKE", majorityBlock = 0, guardFlagsJson = "[]", struckLanesJson = "[0]", thinkMillis = 1, decidedAt = 5))
        database.ratingHistoryDao().insert(RatingHistoryEntity(actorId = "me", rating = 1600.0, deviation = 200.0, volatility = 0.06, sessionId = "s1", at = 6))
        database.distilledSuiteDao().upsert(DistilledSuiteEntity("d1", "longest-run", "[]", 1, 1, 1, "class T", 7))
        database.tunnelRunDao().upsert(TunnelRunEntity("t1", "longest-run", 0, "random", 1, "[]", null, null, false, null, null, null, 8))
        database.telemetryEventDao().insert(TelemetryEventEntity(type = "probe.committed", at = 9, participant = "p", payloadJson = "{}"))
        database.capsuleDao().upsert(capsule("bundled:longest-run", "BUNDLED"))
        database.capsuleDao().upsert(capsule("local-1", "LOCAL"))
        runs.save(run("bundled:adversary", bundled = true)).getOrThrow()
        runs.save(run("mine")).getOrThrow()
        settings.update {
            it.copy(corpusVersion = 5, introSeen = true, ai = it.ai.copy(provider = AiProviderKind.OPENAI, keys = mapOf(AiProviderKind.OPENAI to "sk-1234567890")))
        }
        holder.open("my-case")

        val result = ClearUserDataUseCase(UserDataRepository(database.userDataDao(), executor), cases, settings, holder)().getOrThrow()

        assertEquals(1, result.userCasesRemoved)
        assertEquals(1, result.bundledCasesReset)
        // The bundled case stays, reopened, with its manifest Resilience and every lane active.
        val bundled = assertNotNull(cases.getCase("longest-run").getOrThrow())
        assertNull(bundled.closedAt)
        assertNull(bundled.bestEfficiency)
        assertEquals(RatingSnapshot(bundledSpec.manifest.resilience, CaseRepository.initialResilienceDeviation(CaseSource.BUNDLED), RatingSnapshot.DEFAULT_VOLATILITY), bundled.resilience)
        assertTrue(cases.getLanes("longest-run").getOrThrow().all { it.status == LaneStatus.ACTIVE && it.struckByRulingId == null })
        assertEquals(bundledSpec.laneSources.size, cases.getLanes("longest-run").getOrThrow().size)
        // The user's case and its lanes are gone.
        assertNull(cases.getCase("my-case").getOrThrow())
        assertTrue(cases.getLanes("my-case").getOrThrow().isEmpty())
        // Every user row is gone; bundled capsules and runs stay.
        assertNull(database.sessionDao().getById("s1"))
        assertNull(database.witnessDao().getById("w1"))
        assertTrue(database.rulingDao().getByCase("longest-run").isEmpty())
        assertNull(database.ratingHistoryDao().latest("me"))
        assertNull(database.distilledSuiteDao().getById("d1"))
        assertNull(database.tunnelRunDao().getById("t1"))
        assertTrue(database.telemetryEventDao().allOrdered().isEmpty())
        assertNotNull(database.capsuleDao().getById("bundled:longest-run"))
        assertNull(database.capsuleDao().getById("local-1"))
        assertNotNull(runs.get("bundled:adversary").getOrThrow())
        assertNull(runs.get("mine").getOrThrow())
        // Preferences are back to defaults except the installed corpus version; the Bench is empty.
        assertEquals(AppSettings.Default.copy(corpusVersion = 5), settings.current())
        assertNull(holder.focus.value)
    }

    private fun capsule(id: String, origin: String) = CapsuleEntity(
        id = id,
        caseId = "longest-run",
        witnessId = null,
        title = "Longest increasing run",
        token = "cp1.$id",
        origin = origin,
        originPlatform = "desktop-jvm",
        hashHi = 1,
        hashLo = 2,
        verifiedHere = true,
        createdAt = 10,
    )
}
