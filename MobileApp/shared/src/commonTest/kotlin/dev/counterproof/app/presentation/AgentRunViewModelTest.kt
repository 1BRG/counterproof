package dev.counterproof.app.presentation

import dev.counterproof.app.ai.AdversaryStrategyTest.Companion.happyScript
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.source.preferences.UserPreferences
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.usecase.RunAgentUseCase
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.FoundryScripts
import dev.counterproof.app.fixtures.InMemoryAgentRunDao
import dev.counterproof.app.fixtures.ScriptedFactory
import dev.counterproof.app.presentation.components.agent.StrategyGraphNodes
import dev.counterproof.app.presentation.screens.agentrun.AgentRunEffect
import dev.counterproof.app.presentation.screens.agentrun.AgentRunUiEvent
import dev.counterproof.app.presentation.screens.agentrun.AgentRunUiState
import dev.counterproof.app.presentation.screens.agentrun.AgentRunViewModel
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The agent run screen's view model over the real [RunAgentUseCase], [AgentRunner] and Koog Adversary graph, with
 * zero network: a scripted [ScriptedFactory] stands in for the provider, every tool runs the real engine.
 */
class AgentRunViewModelTest {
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
        val runDao = InMemoryAgentRunDao()

        // Pinned to None (replay only): a fresh install would start on the Counterproof Server.
        val settings = SettingsRepository(FakeUserPreferences(mapOf(UserPreferences.KEY_AI_PROVIDER to AiProviderKind.NONE.id)), scope.backgroundScope)
        val factory = ScriptedFactory()
        val holder = BenchSessionHolder()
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
        )
        val useCase = RunAgentUseCase(runner, runs, witnesses, sessions)

        fun viewModel(runId: String, caseId: String? = null, isDesktop: Boolean = true) = AgentRunViewModel(
            runId = runId,
            caseId = caseId,
            runAgent = useCase,
            runs = runs,
            cases = cases,
            witnesses = witnesses,
            settings = settings,
            benchSession = holder,
            isDesktop = isDesktop,
        )
    }

    private suspend fun TestScope.env(provider: AiProviderKind = AiProviderKind.ANTHROPIC): Env {
        val e = Env(this, main)
        runCurrent()
        e.cases.install(CaseFixtures.loadSpec(CASE), CaseSource.BUNDLED, corpusVersion = 5, sortOrder = 0, createdAt = 0).getOrThrow()
        e.settings.update { it.copy(ai = AiSettings(provider = provider, keys = mapOf(AiProviderKind.ANTHROPIC to KEY))) }
        e.factory.script = happyScript()
        return e
    }

    private fun TestScope.effectsOf(vm: AgentRunViewModel): MutableList<AgentRunEffect> {
        val effects = mutableListOf<AgentRunEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        return effects
    }

    /** Suspends until the state matches: Koog's strategy hops to Dispatchers.Default, so runs finish off the test thread. */
    private suspend fun AgentRunViewModel.awaitState(predicate: (AgentRunUiState) -> Boolean): AgentRunUiState = uiState.first(predicate)

    companion object {
        const val CASE = "longest-run"
        const val KEY = "sk-ant-api03-TEST-KEY-0123456789"
        const val NOW = 100L * 86_400_000L
        val MODEL = ModelCatalog.defaultModelId(AiProviderKind.ANTHROPIC)
    }

    @Test
    fun `a stored run opens with its transcript and replays through the real graph with every tool result reproduced`() = runTest {
        val e = env()
        val live = e.useCase.run(AgentRequest.Adversary(CASE)).toList()
        val runId = assertIs<AgentEvent.Finished>(live.last()).runId

        val vm = e.viewModel(runId)
        val opened = vm.awaitState { !it.loading }
        assertNull(opened.error)
        val header = assertNotNull(opened.header)
        assertEquals(runId, header.runId)
        assertEquals(CASE, header.caseId)
        assertEquals(e.cases.getCase(CASE).getOrThrow()!!.title, header.caseTitle)
        assertEquals(MODEL, header.model)
        assertFalse(header.isReplay)
        assertEquals(AgentOutcome.WITNESS, opened.outcome)
        assertNull(opened.replayVerified)
        assertNotNull(opened.witnessId, "the live run stored its witness")
        val storedCalls = opened.transcript.filterIsInstance<AgentTranscriptItemUi.ToolCall>()
        assertEquals(listOf("read_case", "run_probe", "run_probe", "reduce_witness", "submit_witness"), storedCalls.map { it.tool })
        assertTrue(storedCalls.all { !it.pending && it.resultPreview != null })
        assertTrue(opened.canReplay)
        assertTrue(opened.canExport)
        assertNull(opened.activeNode, "the graph waits for a replay")

        vm.onUiEvent(AgentRunUiEvent.Replay)
        val done = vm.awaitState { !it.running && it.activeNode == StrategyGraphNodes.FINISH && it.replayVerified != null }
        assertNull(done.error)
        assertEquals(AgentOutcome.WITNESS, done.outcome)
        assertTrue(
            done.visitedNodes.containsAll(listOf(StrategyGraphNodes.ASK_MODEL, StrategyGraphNodes.RUN_TOOLS, StrategyGraphNodes.RETURN_RESULTS, StrategyGraphNodes.FINISH)),
            done.visitedNodes.toString(),
        )
        assertEquals(5, done.replayChecks)
        assertEquals(done.replayChecks, done.reproduced)
        assertEquals("5 of 5 tool results reproduced", done.reproductionText)
        assertEquals(true, done.replayVerified)
        assertEquals(2, done.probes.size)
        assertEquals("[0, 0]", done.probes.last().probeText)
        assertTrue(done.probes.last().split)
        assertEquals(5, done.toolCalls)
        assertTrue(assertNotNull(done.header).isReplay)
        assertTrue(done.transcript.filterIsInstance<AgentTranscriptItemUi.ToolCall>().all { it.reproduced == true })
        assertEquals(true, e.runs.get(runId).getOrThrow()?.replayVerified)
        assertEquals(1, e.factory.created.size, "a replay never builds a live executor")
    }

    @Test
    fun `a fresh Adversary launch from a case stores the run, exports it and opens its witness`() = runTest {
        val e = env()
        val vm = e.viewModel(runId = "", caseId = CASE)
        val effects = effectsOf(vm)
        val done = vm.awaitState { !it.running && it.outcome != null && it.header?.runId != null && it.witnessId != null }

        val header = assertNotNull(done.header)
        val runId = assertNotNull(header.runId)
        assertFalse(header.isReplay)
        assertEquals("anthropic", header.provider)
        assertEquals(MODEL, header.model)
        assertEquals(6, header.llmCalls)
        assertEquals(AgentOutcome.WITNESS, done.outcome)
        assertEquals(StrategyGraphNodes.FINISH, done.activeNode)
        assertEquals(0, done.replayChecks, "a live run checks nothing")
        assertNull(done.reproductionText)
        assertNotNull(e.runs.get(runId).getOrThrow())
        assertTrue(done.canExport)
        assertTrue(done.canOpenWitness)
        assertTrue(done.canRunLive)

        vm.onUiEvent(AgentRunUiEvent.ExportRecording)
        advanceUntilIdle()
        val save = assertIs<AgentRunEffect.SaveRecordingFile>(effects.single())
        assertEquals("adversary-longest-run-$MODEL", save.fileName)
        assertEquals(6, AgentRecordingJson.decode(save.json).turns.size)
        assertFalse(KEY in save.json, "recordings never hold the key")

        vm.onUiEvent(AgentRunUiEvent.RecordingExported("adversary-longest-run.json"))
        assertEquals("Saved adversary-longest-run.json", vm.uiState.value.message)
        vm.onUiEvent(AgentRunUiEvent.MessageShown)
        assertNull(vm.uiState.value.message)

        vm.onUiEvent(AgentRunUiEvent.OpenWitness)
        advanceUntilIdle()
        assertEquals(AgentRunEffect.OpenReplay(done.witnessId!!), effects.last())
    }

    /**
     * Audit 11: Stop then Run live in the same frame. The stopped run's `finally` runs on a later dispatch and used to
     * clear `running` for the new run, so Stop no longer reached it and another run could overlap it.
     */
    @Test
    fun `Run live right after Stop keeps the new run running`() = runTest {
        val e = env()
        e.factory.gateAt = 1
        val vm = e.viewModel(runId = "", caseId = CASE)
        vm.awaitState { it.running && e.factory.created.size == 1 }
        e.factory.created[0].gateReached.await()

        vm.onUiEvent(AgentRunUiEvent.Stop)
        vm.onUiEvent(AgentRunUiEvent.RunLive)
        vm.awaitState { it.running && e.factory.created.size == 2 }
        e.factory.created[1].gateReached.await()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.running, "the second run is still running")
        vm.onUiEvent(AgentRunUiEvent.Stop)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.running)
    }

    /**
     * The header's `N model calls` used to read 0 for the whole live run (the stored `llmCalls` only arrived with the
     * post-run refresh) while `Model · Turn N` rows were already in the transcript: it now counts model turns live.
     */
    @Test
    fun `a live run counts its model calls as the turns arrive`() = runTest {
        val e = env()
        e.factory.gateAt = 3
        val vm = e.viewModel(runId = "", caseId = CASE)
        vm.awaitState { it.running && e.factory.created.size == 1 }
        e.factory.created[0].gateReached.await()

        val mid = vm.awaitState { (it.header?.llmCalls ?: 0) >= 3 }
        assertTrue(mid.running, "still mid-run: the fourth model call is gated")
        assertNull(assertNotNull(mid.header).runId, "nothing is stored yet")
        assertEquals(3, assertNotNull(mid.header).llmCalls)
        assertTrue(mid.toolCalls > 0)

        vm.onUiEvent(AgentRunUiEvent.Stop)
        advanceUntilIdle()
        assertEquals(3, assertNotNull(vm.uiState.value.header).llmCalls, "Stop keeps the count of the turns that ran")
    }

    /** Audit 11: a Foundry run's draft case (`foundry-draft`) is never installed; the header used to show that raw id. */
    @Test
    fun `a stored Foundry run is titled with its own request, not the draft case id`() = runTest {
        val e = env()
        e.factory.script = FoundryScripts.happy()
        val live = e.useCase.run(FoundryScripts.request()).toList()
        val runId = assertIs<AgentEvent.Finished>(live.last()).runId

        val opened = e.viewModel(runId).awaitState { !it.loading }

        assertEquals(FoundryScripts.TITLE, assertNotNull(opened.header).caseTitle)
    }

    @Test
    fun `a bundled-style run without a witness opens its case on the Bench`() = runTest {
        val e = env()
        val live = e.useCase.run(AgentRequest.Adversary(CASE)).toList()
        val runId = assertIs<AgentEvent.Finished>(live.last()).runId
        e.db.witnesses.value = emptyMap()

        val vm = e.viewModel(runId)
        val effects = effectsOf(vm)
        val opened = vm.awaitState { !it.loading }
        assertNull(opened.witnessId)
        assertTrue(opened.canOpenWitness, "a WITNESS run can still show its case")
        vm.onUiEvent(AgentRunUiEvent.OpenWitness)
        advanceUntilIdle()
        assertEquals(AgentRunEffect.OpenCaseOnBench(CASE), effects.single())
        assertEquals(CASE, e.holder.openCaseId.value)
    }

    @Test
    fun `Stop cancels a replay cleanly and a new replay still runs`() = runTest {
        val e = env()
        val live = e.useCase.run(AgentRequest.Adversary(CASE)).toList()
        val runId = assertIs<AgentEvent.Finished>(live.last()).runId
        val vm = e.viewModel(runId, isDesktop = false)
        vm.awaitState { !it.loading }
        assertFalse(vm.uiState.value.canExport, "export is desktop only")

        vm.onUiEvent(AgentRunUiEvent.Replay)
        assertTrue(vm.uiState.value.running)
        vm.onUiEvent(AgentRunUiEvent.Replay) // ignored while running
        vm.onUiEvent(AgentRunUiEvent.Stop)
        advanceUntilIdle()
        val stopped = vm.uiState.value
        assertFalse(stopped.running)
        assertNull(stopped.error)
        assertEquals(AgentTranscriptItemUi.StatusNote(AgentRunViewModel.STOPPED, isError = false), stopped.transcript.last())
        assertNull(stopped.outcome)
        assertTrue(stopped.canReplay)

        vm.onUiEvent(AgentRunUiEvent.Replay)
        val done = vm.awaitState { !it.running && it.activeNode == StrategyGraphNodes.FINISH && it.replayVerified != null }
        assertEquals(5, done.reproduced)
        assertEquals(AgentOutcome.WITNESS, done.outcome)
    }

    @Test
    fun `a missing run or no run at all shows an error`() = runTest {
        val e = env()
        val missing = e.viewModel("missing")
        val state = missing.awaitState { !it.loading }
        assertEquals("Agent run missing was not found.", state.error)
        assertNull(state.header)
        assertFalse(state.canReplay)

        val nothing = e.viewModel("")
        assertEquals(AgentRunViewModel.NO_RUN, nothing.uiState.value.error)
        assertFalse(nothing.uiState.value.loading)
    }

    @Test
    fun `Run live without a provider asks for one, and a replay-only launch replays the newest stored run`() = runTest {
        val e = env()
        val live = e.useCase.run(AgentRequest.Adversary(CASE)).toList()
        val runId = assertIs<AgentEvent.Finished>(live.last()).runId
        e.settings.update { it.copy(ai = AiSettings(provider = AiProviderKind.NONE)) }

        val vm = e.viewModel(runId = "", caseId = CASE)
        val effects = effectsOf(vm)
        val done = vm.awaitState { !it.running && it.activeNode == StrategyGraphNodes.FINISH && it.replayVerified != null }
        assertEquals(runId, done.header?.runId, "ReplayOnly replays the stored run")
        assertTrue(assertNotNull(done.header).isReplay)
        assertEquals(5, done.reproduced)
        assertFalse(done.canRunLive)

        vm.onUiEvent(AgentRunUiEvent.RunLive)
        advanceUntilIdle()
        assertEquals(AgentRunEffect.Message(AgentRunViewModel.NEEDS_PROVIDER), effects.single())
        assertFalse(vm.uiState.value.running)
    }
}
