@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.data

import dev.counterproof.app.ai.AdversaryStrategyTest.Companion.happyScript
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.BoutWinner
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv.Companion.awaitClass
import dev.counterproof.app.domain.usecase.CapsuleCheck
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.RunBoutUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.domain.usecase.UseCaseTestEnv
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.useCaseEnv
import dev.counterproof.app.domain.usecase.VerifyCapsuleUseCase
import dev.counterproof.app.engine.bots.BotRoster
import dev.counterproof.app.engine.bots.GradientProber
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.InMemoryAgentRunDao
import dev.counterproof.app.fixtures.ScriptedFactory
import dev.counterproof.app.fixtures.TelemetryHarness
import dev.counterproof.app.presentation.BenchAppEnv
import dev.counterproof.app.presentation.RecordingAppUtil
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.state.RunController
import dev.counterproof.app.presentation.screens.replay.ReplayUiEvent
import dev.counterproof.app.presentation.screens.replay.ReplayViewModel
import dev.counterproof.app.presentation.screens.rulings.RulingsUiEvent
import dev.counterproof.app.presentation.screens.rulings.RulingsViewModel
import dev.counterproof.app.presentation.screens.tunnel.TunnelUiEvent
import dev.counterproof.app.presentation.screens.tunnel.TunnelViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/**
 * Every runtime event site of blueprint Section 5.4 driven through the real use cases, ViewModels and agent runner over
 * in-memory DAOs, with a real opted-in [TelemetryHarness]: the emitted types and each type's exact `data` keys.
 */
class TelemetrySitesTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun TestScope.optedIn(): TelemetryHarness {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        // The first-launch ghost is not part of these flows (and records nothing anyway).
        settings.update { it.copy(introSeen = true) }
        return TelemetryHarness(settings, backgroundScope).also { it.optInFresh() }
    }

    private fun TelemetryHarness.keysOf(type: String): Set<String> {
        val payloads = dao.payloads(type)
        assertTrue(payloads.isNotEmpty(), "no $type event in ${dao.types}")
        return payloads.map { it.keys }.distinct().single()
    }

    private fun TelemetryHarness.single(type: String): JsonObject = dao.payloads(type).single()

    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int

    private fun JsonObject.bool(key: String) = getValue(key).jsonPrimitive.boolean

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

    private fun ints(vararg xs: Int) = ProbeValue.IntArrV(xs.toList())

    @Test
    fun `the bench loop logs the case, its probes, the witness, the reduction, the conclusion, the capsule and the replay`() = runTest(timeout = 2.minutes) {
        val h = optedIn()
        val app = BenchAppEnv(main, h.settings, telemetry = h.logger)
        app.installLongestRun()
        val vm = app.newBench(reductionFrameMillis = 0)
        app.holder.open("longest-run")
        advanceUntilIdle()

        vm.onUiEvent(BenchUiEvent.ProbeChanged(0, ints(3, 9)))
        vm.onUiEvent(BenchUiEvent.ProbeChanged(0, ints(3, 9, 4)))
        vm.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        vm.onUiEvent(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)))
        vm.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        vm.onUiEvent(BenchUiEvent.SealPressed(AppWindowClass.Compact))
        advanceUntilIdle()
        h.logger.flush()

        assertEquals(
            listOf(
                TelemetryEvents.CASE_OPENED,
                TelemetryEvents.PROBE_COMMITTED,
                TelemetryEvents.PROBE_COMMITTED,
                TelemetryEvents.WITNESS_FOUND,
                TelemetryEvents.REDUCE_COMPLETED,
                TelemetryEvents.SESSION_CONCLUDED,
                TelemetryEvents.CAPSULE_SEALED,
            ),
            h.dao.types,
        )
        assertEquals(setOf("claim", "family", "resilience", "source"), h.keysOf(TelemetryEvents.CASE_OPENED))
        assertEquals("BUNDLED", h.single(TelemetryEvents.CASE_OPENED).str("source"))
        assertEquals(
            setOf("ordinal", "probe", "valid", "split", "proximity", "gateIndex", "gateCount", "targetKind", "pathSignature", "elements", "thinkMs", "viaBrush", "dragSamples"),
            h.keysOf(TelemetryEvents.PROBE_COMMITTED),
        )
        val (first, second) = h.dao.payloads(TelemetryEvents.PROBE_COMMITTED)
        assertEquals(2, first.int("dragSamples"), "both drags before the first release")
        assertEquals(1, second.int("dragSamples"))
        assertEquals(listOf(1, 2), listOf(first.int("ordinal"), second.int("ordinal")))
        assertFalse(first.bool("split"))
        assertTrue(second.bool("split"))
        assertEquals(16, first.str("pathSignature").length)
        assertEquals("""{"values":[{"type":"ints","values":[3,9,4]}]}""", first.getValue("probe").toString())

        assertEquals(setOf("probe", "splitKind", "probesTotal", "probesValid", "elapsedMs"), h.keysOf(TelemetryEvents.WITNESS_FOUND))
        assertEquals(2, h.single(TelemetryEvents.WITNESS_FOUND).int("probesTotal"))
        val reduce = h.single(TelemetryEvents.REDUCE_COMPLETED)
        assertEquals(setOf("fromElements", "toElements", "evaluations", "minimal", "acceptedByPass"), reduce.keys)
        assertEquals(listOf(9, 2), listOf(reduce.int("fromElements"), reduce.int("toElements")))
        assertTrue(reduce.bool("minimal"))
        assertTrue(reduce.getValue("acceptedByPass").jsonObject.isNotEmpty(), "accepted frames are counted per pass: $reduce")
        assertEquals(
            setOf("outcome", "score", "efficiency", "gradeCounts", "ratingBefore", "ratingAfter", "resilienceBefore", "resilienceAfter"),
            h.keysOf(TelemetryEvents.SESSION_CONCLUDED),
        )
        assertEquals("WITNESS", h.single(TelemetryEvents.SESSION_CONCLUDED).str("outcome"))
        assertEquals(setOf("hash", "originPlatform", "outcome"), h.keysOf(TelemetryEvents.CAPSULE_SEALED))
        val sealed = h.single(TelemetryEvents.CAPSULE_SEALED)
        assertEquals(32, sealed.str("hash").length)
        assertEquals("desktop-jvm", sealed.str("originPlatform"))
        assertEquals("Verified", sealed.str("outcome"))
        val sessionRows = h.dao.rows.value.filter { it.type != TelemetryEvents.CASE_OPENED }
        assertTrue(sessionRows.all { it.sessionId == "s1" && it.caseId == "longest-run" }, "session events carry the session and the case")

        // A second conclusion of the same session (idempotent) logs nothing more.
        app.concludeSession("s1", dev.counterproof.app.domain.model.SessionOutcome.WITNESS, BenchAppEnv.DAY_100).getOrThrow()
        h.logger.flush()
        assertEquals(1, h.dao.rowsOf(TelemetryEvents.SESSION_CONCLUDED).size)

        // Verification, stored and imported (a rejected import is logged too).
        val verify = VerifyCapsuleUseCase(app.capsules, app.cases, CapsuleVerifier(app.engine), main, telemetry = h.logger)
        val capsuleId = assertNotNull(vm.uiState.value.lastCapsuleId)
        assertIs<CapsuleCheck.Checked>(verify.verifyStored(capsuleId, "android").getOrThrow())
        assertIs<CapsuleCheck.Rejected>(verify.importAndVerify("not a capsule", "android").getOrThrow())
        h.logger.flush()
        val verified = h.dao.payloads(TelemetryEvents.CAPSULE_VERIFIED)
        assertEquals(listOf("Verified", VerifyCapsuleUseCase.OUTCOME_REJECTED), verified.map { it.str("outcome") })
        assertEquals(sealed.str("hash"), verified.first().str("hash"))
        assertEquals(setOf("hash", "originPlatform", "outcome"), verified.last().keys)

        // Trace Replay of the witness: logged once when it closes.
        val witnessId = assertNotNull(vm.uiState.value.witness).id
        val clock = TestTimeSource()
        val replay = ReplayViewModel(witnessId, app.witnesses, app.cases, app.engine, engineDispatcher = main, telemetry = h.logger, timeSource = clock)
        advanceUntilIdle()
        replay.onUiEvent(ReplayUiEvent.JumpToSplit)
        replay.onUiEvent(ReplayUiEvent.StepBy(1))
        replay.onUiEvent(ReplayUiEvent.Seek(0))
        replay.onUiEvent(ReplayUiEvent.ToggleSlice)
        advanceUntilIdle()
        clock += 5.seconds
        replay.onUiEvent(ReplayUiEvent.Back)
        replay.onUiEvent(ReplayUiEvent.Back)
        h.logger.flush()
        val viewed = h.single(TelemetryEvents.REPLAY_VIEWED)
        assertEquals(setOf("stepsScrubbed", "jumpedToSplit", "sliceUsed", "linesInspected", "dwellMs"), viewed.keys)
        assertEquals(2, viewed.int("stepsScrubbed"))
        assertTrue(viewed.bool("jumpedToSplit") && viewed.bool("sliceUsed"))
        assertTrue(viewed.int("linesInspected") >= 1)
        assertEquals(5_000, viewed.int("dwellMs"))
        assertEquals("longest-run", h.dao.rowsOf(TelemetryEvents.REPLAY_VIEWED).single().caseId)

        // Privacy: no lane source and no key reach the log.
        val text = h.exporter().build(onlyPending = false).text
        assertFalse("fun solve" in text, "case sources never reach telemetry")
    }

    @Test
    fun `a reveal logs the gate it revealed`() = runTest {
        val h = optedIn()
        val env = useCaseEnv(main)
        val run = RunController(
            engine = env.engine,
            case = env.case,
            sessions = env.sessions,
            witnesses = env.witnesses,
            concludeSession = ConcludeSessionUseCase(env.sessions, env.witnesses, env.cases, env.ratings),
            sessionSeed = 42,
            platform = "desktop",
            engineDispatcher = main,
            clock = { env.now },
            telemetry = h.logger,
        )
        run.reveal(lane = 1, gateIndex = 1)
        h.logger.flush()
        assertEquals(setOf("gateIndex"), h.keysOf(TelemetryEvents.REVEAL_USED))
        assertEquals(1, h.single(TelemetryEvents.REVEAL_USED).int("gateIndex"))
        assertEquals(UseCaseTestEnv.CASE_ID, h.dao.rowsOf(TelemetryEvents.REVEAL_USED).single().caseId)
    }

    @Test
    fun `arbitration logs complexity strikes, rulings with their question index, and saved suites only`() = runTest(timeout = 3.minutes) {
        val h = optedIn()
        val a = ArbitrateTestEnv(this, h.logger)
        a.install("sort-variants")
        a.install(ArbitrateTestEnv.MERGE)

        a.open("sort-variants")
        h.logger.flush()
        val strikes = h.dao.payloads(TelemetryEvents.GUARD_VIOLATION)
        assertEquals(listOf(1, 2, 3), strikes.map { it.int("lane") }, "one strike per lane the complexity guard removed")
        assertTrue(strikes.all { it.keys == setOf("guard", "lane", "recipe") })
        assertEquals("complexity", strikes.first().getValue("guard").jsonObject.getValue("type").jsonPrimitive.content)

        val session = a.open(ArbitrateTestEnv.MERGE)
        val cls = session.awaitClass { it.firstOrNull() }
        val majority = cls.partition.blocks.indexOf(cls.partition.majority())
        session.rule(cls.id, ArbitrateDecision.Block(majority), thinkMillis = 1_234).getOrThrow()
        val second = session.awaitClass { open -> open.firstOrNull() }
        session.rule(second.id, ArbitrateDecision.BothAcceptable, thinkMillis = 10).getOrThrow()
        h.logger.flush()
        val rulings = h.dao.payloads(TelemetryEvents.RULING_DECIDED)
        assertEquals(
            setOf("questionIndex", "classKey", "partition", "representative", "decision", "chosenBlock", "majorityBlock", "agreedWithMajority", "guardFlags", "matchedTruth", "thinkMs", "struckLanes"),
            rulings.first().keys,
        )
        assertEquals(listOf(1, 2), rulings.map { it.int("questionIndex") })
        assertEquals(listOf("BLOCK", "BOTH"), rulings.map { it.str("decision") })
        assertTrue(rulings.first().bool("agreedWithMajority"))
        assertFalse(rulings.last().bool("agreedWithMajority"))
        assertEquals(1_234, rulings.first().int("thinkMs"))
        assertEquals(cls.partition.signature, rulings.first().str("partition"))
        val rows = h.dao.rowsOf(TelemetryEvents.RULING_DECIDED)
        assertTrue(rows.all { it.sessionId == session.sessionId && it.caseId == ArbitrateTestEnv.MERGE })

        a.distill(ArbitrateTestEnv.MERGE, save = false).getOrThrow()
        h.logger.flush()
        assertTrue(h.dao.rowsOf(TelemetryEvents.SUITE_DISTILLED).isEmpty(), "rebuilding a matrix without saving logs nothing")
        val suite = a.distill(ArbitrateTestEnv.MERGE).getOrThrow()
        h.logger.flush()
        val distilled = h.single(TelemetryEvents.SUITE_DISTILLED)
        assertEquals(setOf("candidates", "obligations", "selected", "uncoverable"), distilled.keys)
        assertEquals(suite.suite.candidateCount, distilled.int("candidates"))
        assertEquals(suite.distilled.set.tests.size, distilled.int("selected"))
    }

    /**
     * Audit of Epic 12: a completed arbitration finished its Room session without `session.concluded`, so no Arbitrate
     * session ever reached `sessions.csv`; and `ruling.decided` did not say which lanes a NEITHER ruling with an
     * expected output struck, so the summary counted the whole class.
     */
    @Test
    fun `a completed arbitration logs session concluded once and every ruling the lanes it struck`() = runTest(timeout = 3.minutes) {
        val h = optedIn()
        val a = ArbitrateTestEnv(this, h.logger)
        a.install(ArbitrateTestEnv.ANAGRAMS)
        val session = a.open(ArbitrateTestEnv.ANAGRAMS)
        val xor = session.awaitClass { open -> open.firstOrNull { it.partition.signature == "0,1,2|3" } }
        session.rule(xor.id, ArbitrateDecision.Neither(xor.outputsByBlock[0])).getOrThrow()
        val sum = session.awaitClass { open -> open.firstOrNull { it.partition.signature == "0,1|2" } }
        assertTrue(session.rule(sum.id, ArbitrateDecision.Neither()).getOrThrow().closed)
        session.concludeIfDone()
        h.logger.flush()

        assertEquals(listOf(listOf(3), listOf(0, 1, 2)), h.dao.payloads(TelemetryEvents.RULING_DECIDED).map { r -> r.getValue("struckLanes").jsonArray.map { it.jsonPrimitive.int } })
        val concluded = h.dao.rowsOf(TelemetryEvents.SESSION_CONCLUDED).single()
        assertEquals(session.sessionId, concluded.sessionId)
        assertEquals(ArbitrateTestEnv.ANAGRAMS, concluded.caseId)
        val payload = h.single(TelemetryEvents.SESSION_CONCLUDED)
        assertEquals(setOf("outcome", "score", "efficiency", "gradeCounts", "ratingBefore", "ratingAfter", "resilienceBefore", "resilienceAfter"), payload.keys)
        assertEquals("WITNESS", payload.str("outcome"))
        assertEquals(JsonNull, payload.getValue("score"))
        assertEquals(TelemetryEvents.SESSION_CONCLUDED, h.dao.types.last(), "logged after the last ruling")
    }

    @Test
    fun `the rulings log fuzz finished with its run statistics`() = runTest(timeout = 3.minutes) {
        val h = optedIn()
        val a = ArbitrateTestEnv(this, h.logger)
        a.install(ArbitrateTestEnv.MERGE)
        val vm = RulingsViewModel(
            caseId = ArbitrateTestEnv.MERGE,
            arbitrate = a.arbitrate,
            rulings = a.rulings,
            distillSuite = a.distill,
            settings = h.settings,
            appUtil = RecordingAppUtil(),
            clock = { a.now },
            configure = { it.copy(batchSize = 64, batchesPerEpoch = 4, maxEpochs = 3) },
            isDesktop = true,
            telemetry = h.logger,
        )
        advanceUntilIdle()
        vm.onUiEvent(RulingsUiEvent.ToggleFuzz)
        advanceUntilIdle()
        h.logger.flush()

        val fuzz = h.single(TelemetryEvents.FUZZ_FINISHED)
        assertEquals(setOf("seed", "epochs", "executions", "rejected", "coverage", "classes", "reason", "workers", "wallMs"), fuzz.keys)
        assertEquals(3, fuzz.int("epochs"))
        assertEquals("MaxEpochs", fuzz.str("reason"))
        assertEquals(1, fuzz.int("workers"))
        assertEquals(42, fuzz.int("seed"), "the session seed from Settings")
        assertTrue(fuzz.int("executions") > 0 && fuzz.int("classes") > 0)
    }

    @Test
    fun `the wind tunnel logs each stored fit, the breach that found its witness and the saboteur's session`() = runTest(timeout = 3.minutes) {
        val h = optedIn()
        val db = FakeBenchDatabase()
        var now = BenchAppEnv.DAY_100
        var ids = 0
        val cases = db.caseRepository(main)
        val sessions = db.sessionRepository(main, clock = { now }, newId = { "s${++ids}" })
        val witnesses = db.witnessRepository(main)
        val ratings = db.ratingRepository(main, h.settings)
        val engine = CaseFixtures.engine
        cases.install(CaseFixtures.loadSpec(S01), CaseSource.BUNDLED, corpusVersion = 4, sortOrder = 0, createdAt = 0).getOrThrow()
        val conclude = ConcludeSessionUseCase(sessions, witnesses, cases, ratings, telemetry = h.logger)
        val vm = TunnelViewModel(
            caseId = S01,
            cases = cases,
            engine = engine,
            tunnels = db.tunnelRepository(main),
            sessions = sessions,
            witnesses = witnesses,
            concludeSession = conclude,
            sealWitness = SealWitnessUseCase(cases, witnesses, db.capsuleRepository(main), engine, main),
            settings = h.settings,
            engineDispatcher = main,
            clock = { now++ },
            newId = { "w${++ids}" },
            platform = "desktop",
            telemetry = h.logger,
        )
        advanceUntilIdle()
        vm.onUiEvent(TunnelUiEvent.RunFamily("sorted-up"))
        advanceUntilIdle()
        vm.onUiEvent(TunnelUiEvent.RunSaboteur)
        advanceUntilIdle()
        h.logger.flush()

        val fit = h.dao.payloads(TelemetryEvents.TUNNEL_FIT).first()
        assertEquals(setOf("lane", "family", "points", "best", "runnerUp", "confident", "exponent", "r2", "overBudgetAtN"), fit.keys)
        assertEquals("sorted-up", fit.str("family"))
        assertEquals("N_SQUARED", fit.str("best"))
        assertEquals(64, fit.int("overBudgetAtN"))
        val witness = h.single(TelemetryEvents.WITNESS_FOUND)
        assertEquals("COST", witness.str("splitKind"))
        assertEquals(1, witness.int("probesTotal"))
        assertEquals(1, h.dao.rowsOf(TelemetryEvents.SESSION_CONCLUDED).size, "the breach concluded one session")
        val prober = h.single(TelemetryEvents.PROBER_SESSION)
        assertEquals(setOf("prober", "seed", "probes", "found", "witnessElements"), prober.keys)
        assertEquals("saboteur", prober.str("prober"))
        assertTrue(prober.bool("found"))
        assertTrue(prober.int("probes") > 0)
    }

    @Test
    fun `a settled bout logs the prober's session and the result once`() = runTest {
        val h = optedIn()
        val env = useCaseEnv(main)
        val bouts = RunBoutUseCase(
            cases = env.cases,
            engine = env.engine,
            roster = BotRoster.default(),
            sessions = env.sessions,
            ratings = env.ratings,
            concludeSession = ConcludeSessionUseCase(env.sessions, env.witnesses, env.cases, env.ratings),
            glicko = Glicko2(),
            engineDispatcher = main,
            clock = { env.now },
            telemetry = h.logger,
        )
        val bout = bouts.prepare(UseCaseTestEnv.CASE_ID, GradientProber.ID, seed = 7).getOrThrow()
        bouts.conclude(bout, sessionId = null, BoutWinner.Prober, proberProbes = bout.probesUsed).getOrThrow()
        bouts.conclude(bout, sessionId = null, BoutWinner.Prober, proberProbes = bout.probesUsed).getOrThrow()
        h.logger.flush()

        assertEquals(listOf(TelemetryEvents.PROBER_SESSION, TelemetryEvents.BOUT_FINISHED), h.dao.types, "the second settle is a summary")
        val prober = h.single(TelemetryEvents.PROBER_SESSION)
        assertEquals(GradientProber.ID, prober.str("prober"))
        assertEquals(7, prober.int("seed"))
        assertEquals(bout.probesUsed, prober.int("probes"))
        assertEquals(bout.foundSplit, prober.bool("found"))
        val finished = h.single(TelemetryEvents.BOUT_FINISHED)
        assertEquals(setOf("opponent", "opponentRating", "humanProbes", "opponentProbes", "winner"), finished.keys)
        assertEquals("Prober", finished.str("winner"))
        assertEquals(0, finished.int("humanProbes"))
    }

    @Test
    fun `agents log every tool call and each run, live and replayed, without keys or model replies`() = runTest {
        val h = optedIn()
        val key = "sk-ant-api03-SECRET-KEY-0123456789"
        val db = FakeBenchDatabase()
        var ids = 0
        val dispatcher = StandardTestDispatcher(testScheduler)
        val cases = db.caseRepository(dispatcher)
        cases.install(CaseFixtures.loadSpec(UseCaseTestEnv.CASE_ID), CaseSource.BUNDLED, corpusVersion = 5, sortOrder = 0, createdAt = 0).getOrThrow()
        val factory = ScriptedFactory(script = happyScript())
        val runs = AgentRunRepository(InMemoryAgentRunDao(), BackgroundExecutor(dispatcher))
        val runner = AgentRunner(
            executors = factory,
            settings = h.settings,
            cases = cases,
            runs = runs,
            sessions = db.sessionRepository(dispatcher, clock = { UseCaseTestEnv.DAY_100 }, newId = { "s${++ids}" }),
            witnesses = db.witnessRepository(dispatcher),
            ratings = db.ratingRepository(dispatcher, h.settings),
            engine = CaseFixtures.engine,
            glicko = Glicko2(),
            engineDispatcher = dispatcher,
            isDesktop = true,
            clock = { UseCaseTestEnv.DAY_100 },
            newId = { "id${++ids}" },
            replayPaceMs = 0,
            telemetry = h.logger,
        )
        h.settings.update { it.copy(ai = AiSettings(provider = AiProviderKind.ANTHROPIC, keys = mapOf(AiProviderKind.ANTHROPIC to key))) }

        val live = runner.run(AgentRequest.Adversary(UseCaseTestEnv.CASE_ID)).toList()
        val runId = assertIs<AgentEvent.Finished>(live.last()).runId
        runner.run(AgentRequest.Replay(runId)).toList()
        h.logger.flush()

        val tools = h.dao.payloads(TelemetryEvents.AGENT_TOOL)
        assertEquals(setOf("ordinal", "tool", "argsHash", "ok"), tools.first().keys)
        assertEquals((1..5).toList() + (1..5).toList(), tools.map { it.int("ordinal") }, "five calls live, five in replay")
        assertEquals(listOf("read_case", "run_probe", "run_probe", "reduce_witness", "submit_witness"), tools.take(5).map { it.str("tool") })
        assertTrue(tools.all { it.bool("ok") && it.str("argsHash").length == 16 })
        assertEquals(tools.take(5).map { it.str("argsHash") }, tools.drop(5).map { it.str("argsHash") }, "a replay makes the same calls")

        val agentRuns = h.dao.payloads(TelemetryEvents.AGENT_RUN)
        assertEquals(
            setOf("agent", "provider", "model", "replay", "deidentified", "llmCalls", "toolCalls", "inputTokens", "outputTokens", "outcome", "durationMs", "replayVerified"),
            agentRuns.first().keys,
        )
        assertEquals(listOf(false, true), agentRuns.map { it.bool("replay") })
        assertEquals(listOf("WITNESS", "WITNESS"), agentRuns.map { it.str("outcome") })
        assertEquals(listOf("adversary", "adversary"), agentRuns.map { it.str("agent") })
        assertEquals(JsonPrimitive(null as Boolean?), agentRuns.first().getValue("replayVerified"))
        assertTrue(agentRuns.last().bool("replayVerified"))
        assertEquals(6, agentRuns.first().int("llmCalls"))
        // Audit of Epic 12: each execution tags its tool calls and its run with one id of its own, so the thesis
        // summary never counts a cancelled run's (or a replay's) calls toward another run.
        val toolRows = h.dao.rowsOf(TelemetryEvents.AGENT_TOOL)
        val runRows = h.dao.rowsOf(TelemetryEvents.AGENT_RUN)
        val liveTag = assertNotNull(runRows.first().sessionId)
        val replayTag = assertNotNull(runRows.last().sessionId)
        assertTrue(liveTag != replayTag, "a replay is its own execution")
        assertEquals(List(5) { liveTag } + List(5) { replayTag }, toolRows.map { it.sessionId })
        assertEquals(ModelCatalog.defaultModelId(AiProviderKind.ANTHROPIC), agentRuns.first().str("model"))

        val text = h.exporter().build(onlyPending = false).text
        assertFalse(key in text, "API keys never reach telemetry")
        assertFalse("Submitted [0, 0]" in text, "model replies never reach telemetry")
        assertFalse("Reading the case first" in text)
        assertFalse("fun solve" in text, "case sources never reach telemetry")
    }

    private companion object {
        const val S01 = "quicksort-first-pivot"
    }
}
