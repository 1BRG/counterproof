package dev.counterproof.app.presentation

import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.RunAgentUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.MINIMAL
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.RAW
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.useCaseEnv
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.DetectiveScripts
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.InMemoryAgentRunDao
import dev.counterproof.app.fixtures.ScriptedFactory
import dev.counterproof.app.presentation.screens.agentrun.AgentRunEffect
import dev.counterproof.app.presentation.screens.agentrun.AgentRunUiEvent
import dev.counterproof.app.presentation.screens.agentrun.AgentRunUiState
import dev.counterproof.app.presentation.screens.agentrun.AgentRunViewModel
import dev.counterproof.app.presentation.screens.debrief.DebriefEffect
import dev.counterproof.app.presentation.screens.debrief.DebriefUiEvent
import dev.counterproof.app.presentation.screens.debrief.DebriefViewModel
import dev.counterproof.app.presentation.screens.replay.ReplayEffect
import dev.counterproof.app.presentation.screens.replay.ReplayUiEvent
import dev.counterproof.app.presentation.screens.replay.ReplayViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The Detective's way through the screens, on the real engine and the real Koog graph with zero network: Ask
 * Detective from the Debrief and from Replay, the run screen launching the Detective and showing its verified report,
 * and an evidence link opening Replay with the playhead on the cited step.
 */
class DetectiveUiFlowTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(scope: TestScope, dispatcher: TestDispatcher) {
        val db = FakeBenchDatabase()
        val settings = SettingsRepository(FakeUserPreferences(), scope.backgroundScope)
        val factory = ScriptedFactory(DetectiveScripts.happy())
        private var ids = 0
        val cases = db.caseRepository(dispatcher)
        val runs = AgentRunRepository(InMemoryAgentRunDao(), BackgroundExecutor(dispatcher))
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
        )
        val useCase = RunAgentUseCase(runner, runs, witnesses, sessions)

        fun viewModel(runId: String = "", caseId: String? = null, witnessId: String? = null, agentKind: String? = null) = AgentRunViewModel(
            runId = runId,
            caseId = caseId,
            witnessId = witnessId,
            agentKind = agentKind,
            runAgent = useCase,
            runs = runs,
            cases = cases,
            witnesses = witnesses,
            settings = settings,
            benchSession = BenchSessionHolder(),
            isDesktop = true,
        )
    }

    private suspend fun TestScope.env(): Env {
        val e = Env(this, main)
        runCurrent()
        e.cases.install(CaseFixtures.loadSpec(DetectiveScripts.CASE), CaseSource.BUNDLED, corpusVersion = 5, sortOrder = 0, createdAt = 0).getOrThrow()
        e.witnesses.save(DetectiveScripts.witness(WITNESS)).getOrThrow()
        e.settings.update { it.copy(ai = AiSettings(provider = AiProviderKind.ANTHROPIC, keys = mapOf(AiProviderKind.ANTHROPIC to "sk-test"))) }
        return e
    }

    private fun <T> TestScope.collect(flow: kotlinx.coroutines.flow.Flow<T>): MutableList<T> {
        val list = mutableListOf<T>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.toList(list) }
        return list
    }

    /** Koog's strategy hops to Dispatchers.Default, so runs finish off the test thread: wait on the state itself. */
    private suspend fun AgentRunViewModel.awaitState(predicate: (AgentRunUiState) -> Boolean): AgentRunUiState = uiState.first(predicate)

    companion object {
        const val WITNESS = "w-detective"
        const val NOW = 100L * 86_400_000L
    }

    @Test
    fun `the run screen launches the Detective, shows its report, and an evidence link opens Replay at the step`() = runTest {
        val e = env()
        val vm = e.viewModel(caseId = DetectiveScripts.CASE, witnessId = WITNESS, agentKind = AgentKind.DETECTIVE.id)
        val effects = collect(vm.effects)
        val done = vm.awaitState { !it.running && it.outcome != null && it.header?.runId != null && it.report != null }

        val header = assertNotNull(done.header)
        assertEquals(AgentKind.DETECTIVE, header.agentKind)
        assertEquals(ModelCatalog.defaultModelId(AiProviderKind.ANTHROPIC), header.model)
        assertEquals(AgentOutcome.REPORT, done.outcome)
        assertEquals(WITNESS, done.witnessId)
        val report = assertNotNull(done.report)
        assertEquals(5, report.rootCauseLine)
        assertEquals(DetectiveScripts.SUMMARY, report.summary)
        assertEquals(listOf(3L, 4L), report.evidence.map { it.step })
        assertTrue(done.transcript.isNotEmpty())

        vm.onUiEvent(AgentRunUiEvent.OpenEvidence(4))
        advanceUntilIdle()
        assertEquals(AgentRunEffect.OpenReplay(WITNESS, 4), effects.last())

        // Reopened from the Lab: the stored report and the witness come back from the recording.
        val stored = e.viewModel(runId = assertNotNull(header.runId))
        val reopened = stored.awaitState { !it.loading }
        assertEquals(report, reopened.report)
        assertEquals(WITNESS, reopened.witnessId)

        // Once the witness is gone (a bundled run on a fresh install) the link explains instead of failing.
        e.db.witnesses.value = emptyMap()
        val storedEffects = collect(stored.effects)
        stored.onUiEvent(AgentRunUiEvent.OpenEvidence(3))
        advanceUntilIdle()
        assertEquals(AgentRunEffect.Message(AgentRunViewModel.NO_EVIDENCE_WITNESS), storedEffects.last())
    }

    @Test
    fun `a Detective launch without a witness explains itself`() = runTest {
        val e = env()
        val vm = e.viewModel(caseId = DetectiveScripts.CASE, agentKind = AgentKind.DETECTIVE.id)
        advanceUntilIdle()
        assertEquals(AgentRunViewModel.NO_DETECTIVE_WITNESS, vm.uiState.value.error)
        assertTrue(e.factory.created.isEmpty())
    }

    @Test
    fun `Replay opens at the evidence step and asks for the Detective on its witness`() = runTest {
        val e = env()
        val vm = ReplayViewModel(WITNESS, e.witnesses, e.cases, BenchEngine(), engineDispatcher = main, initialStep = 6)
        val effects = collect(vm.effects)
        advanceUntilIdle()
        val trace = assertNotNull(vm.uiState.value.trace)
        assertEquals(6L, trace.playhead)
        assertTrue(vm.uiState.value.canAskDetective)

        vm.onUiEvent(ReplayUiEvent.AskDetective)
        advanceUntilIdle()
        assertEquals(listOf<ReplayEffect>(ReplayEffect.AskDetective(DetectiveScripts.CASE, WITNESS)), effects)

        // Without an initial step Replay keeps its own default playhead.
        val plain = ReplayViewModel(WITNESS, e.witnesses, e.cases, BenchEngine(), engineDispatcher = main)
        advanceUntilIdle()
        assertTrue(assertNotNull(plain.uiState.value.trace).playhead != 6L)
    }

    @Test
    fun `the Debrief asks for the Detective on the session's witness`() = runTest {
        val use = useCaseEnv(main)
        val sid = use.start()
        use.attempt(sid, 1, RAW)
        use.witness(sid, RAW, MINIMAL, isMinimal = true, id = "$sid#w1")
        ConcludeSessionUseCase(use.sessions, use.witnesses, use.cases, use.ratings)(sid, SessionOutcome.WITNESS, use.now).getOrThrow()
        val sealer = SealWitnessUseCase(
            cases = use.cases,
            witnesses = use.witnesses,
            capsules = use.capsules,
            engine = use.engine,
            engineDispatcher = main,
            platform = "desktop-jvm",
            clock = { use.now },
            newId = { "cap1" },
        )
        val vm = DebriefViewModel(sid, use.sessions, use.witnesses, use.cases, use.ratings, sealer, BenchSessionHolder())
        val effects = collect(vm.effects)
        advanceUntilIdle()
        val state = vm.uiState.value
        assertTrue(state.canAskDetective)

        vm.onUiEvent(DebriefUiEvent.AskDetective)
        advanceUntilIdle()
        val open = assertIs<DebriefEffect.OpenDetective>(effects.single())
        assertEquals(DebriefEffect.OpenDetective(assertNotNull(state.caseId), "$sid#w1"), open)
    }
}
