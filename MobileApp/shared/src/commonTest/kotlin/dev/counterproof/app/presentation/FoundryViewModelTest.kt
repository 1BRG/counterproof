package dev.counterproof.app.presentation

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.streaming.StreamFrame
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.provider.AiProviderConfig
import dev.counterproof.app.ai.provider.ExecutorFactory
import dev.counterproof.app.ai.provider.LiveModel
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.source.preferences.UserPreferences
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.usecase.RunAgentUseCase
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.FoundryScripts
import dev.counterproof.app.fixtures.InMemoryAgentRunDao
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi
import dev.counterproof.app.presentation.screens.foundry.FoundryEffect
import dev.counterproof.app.presentation.screens.foundry.FoundryParamKind
import dev.counterproof.app.presentation.screens.foundry.FoundryParamUi
import dev.counterproof.app.presentation.screens.foundry.FoundryPreset
import dev.counterproof.app.presentation.screens.foundry.FoundryPresets
import dev.counterproof.app.presentation.screens.foundry.FoundryUiEvent
import dev.counterproof.app.presentation.screens.foundry.FoundryUiState
import dev.counterproof.app.presentation.screens.foundry.FoundryViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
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
 * The Foundry screen's view model on the real engine and the real Koog graph with zero network: presets and form
 * checks, a scripted live run filling the variants, Save as case installing a FOUNDRY Arbitrate case that compiles and
 * splits, a replay-only run adopting the recorded request, and Stop cancelling a run mid-flight.
 */
class FoundryViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Plays [script]; at turn [gateAt] (0-based) it waits until cancelled. Counts closes. */
    private class GatedExecutor(private val script: List<Message.Assistant>, private val gateAt: Int?) : PromptExecutor() {
        var calls = 0
        var closed = 0
        val gateReached = CompletableDeferred<Unit>()

        /** Completed by [close]: a test awaits it instead of polling [closed] against a real-time clock. */
        val closedSignal = CompletableDeferred<Unit>()

        override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant {
            if (calls == gateAt) {
                gateReached.complete(Unit)
                awaitCancellation()
            }
            return script.getOrNull(calls++) ?: error("The script has no turn $calls")
        }

        override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = emptyFlow()

        override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult = ModerationResult(false, emptyMap())

        override fun close() {
            closed++
            closedSignal.complete(Unit)
        }
    }

    private class GatedFactory : ExecutorFactory() {
        var script: List<Message.Assistant> = FoundryScripts.happy()
        var gateAt: Int? = null
        val created = mutableListOf<GatedExecutor>()

        override fun create(config: AiProviderConfig): LiveModel? {
            if (config is AiProviderConfig.ReplayOnly) return null
            return LiveModel(GatedExecutor(script, gateAt).also { created += it }, ModelCatalog.resolve(config))
        }
    }

    /** [runsDispatcher] runs the agent-run repository; off the test thread, its reads really suspend. */
    private class Env(scope: TestScope, runsDispatcher: CoroutineDispatcher = Dispatchers.Main) {
        val db = FakeBenchDatabase()

        // Pinned to None (replay only): a fresh install would start on the Counterproof Server.
        val settings = SettingsRepository(FakeUserPreferences(mapOf(UserPreferences.KEY_AI_PROVIDER to AiProviderKind.NONE.id)), scope.backgroundScope)
        val factory = GatedFactory()
        private var ids = 0
        val cases = db.caseRepository(Dispatchers.Main)
        val runs = AgentRunRepository(InMemoryAgentRunDao(), BackgroundExecutor(runsDispatcher))
        val sessions = db.sessionRepository(Dispatchers.Main, clock = { NOW }, newId = { "s${++ids}" })
        val witnesses = db.witnessRepository(Dispatchers.Main)
        val runner = AgentRunner(
            executors = factory,
            settings = settings,
            cases = cases,
            runs = runs,
            sessions = sessions,
            witnesses = witnesses,
            ratings = db.ratingRepository(Dispatchers.Main, settings),
            engine = CaseFixtures.engine,
            glicko = Glicko2(),
            engineDispatcher = Dispatchers.Main,
            isDesktop = true,
            clock = { NOW },
            newId = { "id${++ids}" },
            replayPaceMs = 0,
        )
        val benchSession = BenchSessionHolder()
        val vm = FoundryViewModel(
            runAgent = RunAgentUseCase(runner, runs, witnesses, sessions),
            cases = cases,
            settings = settings,
            engine = CaseFixtures.engine,
            benchSession = benchSession,
            engineDispatcher = Dispatchers.Main,
            isDesktop = true,
            clock = { NOW },
            newId = { "3F9A1C77-0000" },
        )

        suspend fun useProvider() {
            settings.update { it.copy(ai = AiSettings(provider = AiProviderKind.ANTHROPIC, keys = mapOf(AiProviderKind.ANTHROPIC to "sk-test"))) }
        }

        suspend fun replayOnly() {
            settings.update { it.copy(ai = AiSettings(provider = AiProviderKind.NONE)) }
        }
    }

    private fun TestScope.env(runsDispatcher: CoroutineDispatcher = Dispatchers.Main): Env = Env(this, runsDispatcher).also { runCurrent() }

    private fun <T> TestScope.collect(flow: Flow<T>): MutableList<T> {
        val list = mutableListOf<T>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.toList(list) }
        return list
    }

    /** Koog's strategy hops to Dispatchers.Default, so runs finish off the test thread: wait on the state itself. */
    private suspend fun FoundryViewModel.awaitState(predicate: (FoundryUiState) -> Boolean): FoundryUiState = uiState.first(predicate)

    private fun Env.state() = vm.uiState.value

    companion object {
        const val NOW = 100L * 86_400_000L
        const val CASE_ID = "foundry-merge-intervals-3f9a1c"
    }

    @Test
    fun `presets fill the form in one tap and edits switch to Custom`() = runTest {
        val e = env()
        e.useProvider()
        advanceUntilIdle()
        val opening = e.state()
        assertEquals(FoundryPreset.MergeIntervals, opening.preset)
        assertEquals(FoundryPresets.MERGE_TITLE, opening.title)
        assertEquals(listOf(FoundryParamUi("intervals", FoundryParamKind.Intervals)), opening.params)
        assertEquals(KiteType.ListOf(KiteType.Interval), opening.returnType)
        assertEquals(FoundryScripts.SCHEMA, opening.schema(), "the preset's schema is the bundled merge-intervals schema")
        assertTrue(opening.canRunLive)
        assertEquals("Anthropic · ${ModelCatalog.defaultModelId(AiProviderKind.ANTHROPIC)}", opening.providerLabel)

        e.vm.onUiEvent(FoundryUiEvent.PresetSelected(FoundryPreset.DedupKeepOrder))
        assertEquals(FoundryPresets.DEDUP_TITLE, e.state().title)
        assertEquals(listOf(FoundryParamUi("a", FoundryParamKind.IntArray)), e.state().params)
        assertEquals(KiteType.IntArray, e.state().returnType)
        assertEquals(FoundryPresets.DEDUP_CONTRACT, e.state().contractSource)

        e.vm.onUiEvent(FoundryUiEvent.AddParam)
        e.vm.onUiEvent(FoundryUiEvent.ParamKindChanged(1, FoundryParamKind.Int))
        e.vm.onUiEvent(FoundryUiEvent.ParamNameChanged(1, "k"))
        assertEquals(FoundryPreset.Custom, e.state().preset)
        assertEquals(listOf(FoundryParamUi("a", FoundryParamKind.IntArray), FoundryParamUi("k", FoundryParamKind.Int)), e.state().params)
        assertEquals(2000L, e.state().schema().magnitude)
        e.vm.onUiEvent(FoundryUiEvent.RemoveParam(1))
        e.vm.onUiEvent(FoundryUiEvent.RemoveParam(0))
        assertEquals(1, e.state().params.size, "the last parameter stays")

        e.vm.onUiEvent(FoundryUiEvent.CountChanged(12))
        assertEquals(FoundryUiState.MAX_VARIANTS, e.state().count)
        e.vm.onUiEvent(FoundryUiEvent.CountChanged(0))
        assertEquals(FoundryUiState.MIN_VARIANTS, e.state().count)
        assertFalse(e.state().canDecreaseCount)

        e.vm.onUiEvent(FoundryUiEvent.PresetSelected(FoundryPreset.Custom))
        assertEquals(FoundryPresets.DEDUP_TITLE, e.state().title, "Custom keeps what is typed")
        e.vm.onUiEvent(FoundryUiEvent.PresetSelected(FoundryPreset.MergeIntervals))
        assertEquals(FoundryPresets.MERGE_CONTRACT, e.state().contractSource)
    }

    @Test
    fun `Start names a missing field or the contract's diagnostics and starts nothing`() = runTest {
        val e = env()
        e.useProvider()
        advanceUntilIdle()

        e.vm.onUiEvent(FoundryUiEvent.TitleChanged(" "))
        e.vm.onUiEvent(FoundryUiEvent.Start)
        assertEquals(FoundryViewModel.NEED_TITLE, e.state().error)
        e.vm.onUiEvent(FoundryUiEvent.TitleChanged("Merge"))
        e.vm.onUiEvent(FoundryUiEvent.ParamNameChanged(0, "2bad"))
        e.vm.onUiEvent(FoundryUiEvent.Start)
        assertEquals(FoundryViewModel.BAD_PARAMS, e.state().error)
        e.vm.onUiEvent(FoundryUiEvent.ParamNameChanged(0, "xs"))
        e.vm.onUiEvent(FoundryUiEvent.Start)
        advanceUntilIdle()
        val failed = e.state()
        assertFalse(failed.running)
        val diagnostics = assertNotNull(failed.contractError)
        assertTrue(diagnostics.startsWith("contract.kite:"), diagnostics)
        assertTrue("the schema calls it 'xs'" in diagnostics, diagnostics)
        assertTrue(e.factory.created.isEmpty(), "no agent run starts on a broken contract")

        e.vm.onUiEvent(FoundryUiEvent.ContractChanged(FoundryPresets.MERGE_CONTRACT.replace("intervals: List<Interval>", "xs: List<Interval>").replace("intervals.size", "xs.size").replace("in intervals", "in xs")))
        assertNull(e.state().contractError, "editing the contract clears its diagnostics")
    }

    @Test
    fun `a live run fills the variants and Save installs a FOUNDRY Arbitrate case that compiles and splits`() = runTest {
        val e = env()
        e.useProvider()
        advanceUntilIdle()
        val effects = collect(e.vm.effects)
        e.vm.onUiEvent(FoundryUiEvent.CountChanged(3))
        assertFalse(e.state().canSave)

        e.vm.onUiEvent(FoundryUiEvent.Start)
        val done = e.vm.awaitState { !it.running && it.runId != null }
        assertEquals(listOf("Sort + merge", "In-place stack", "Strict overlap"), done.variants.map { it.label })
        assertEquals("finish", done.activeNode)
        assertEquals(ModelCatalog.defaultModelId(AiProviderKind.ANTHROPIC), done.model)
        assertTrue(done.transcript.any { it is AgentTranscriptItemUi.ToolCall && it.tool == "submit_variant" && it.resultPreview?.startsWith("ACCEPTED") == true })
        assertTrue(done.canSave)

        e.vm.onUiEvent(FoundryUiEvent.ToggleVariant(1))
        assertTrue(e.state().variants[1].expanded)

        e.vm.onUiEvent(FoundryUiEvent.SaveAsCase)
        advanceUntilIdle()
        assertEquals(CASE_ID, e.state().savedCaseId)
        assertEquals(listOf<FoundryEffect>(FoundryEffect.OpenRulings(CASE_ID)), effects)
        assertEquals(CASE_ID, e.benchSession.openCaseId.value)

        val summary = assertNotNull(e.cases.getCase(CASE_ID).getOrThrow())
        assertEquals(CaseSource.FOUNDRY, summary.source)
        assertEquals(ClaimKind.ARBITRATE, summary.claim)
        val lanes = e.cases.getLanes(CASE_ID).getOrThrow()
        assertEquals(listOf("Sort + merge", "In-place stack", "Strict overlap"), lanes.map { it.label })
        assertTrue(lanes.all { it.origin == "AGENT:${done.model}" && !it.sealed })
        val spec = assertNotNull(e.cases.loadSpec(CASE_ID).getOrThrow())
        val case = assertIs<CompileOutcome.Success>(CaseFixtures.engine.compile(spec)).case
        val touching = ProbeJson.decode(FoundryScripts.TOUCHING)
        assertNotNull(CaseFixtures.engine.run(case, touching).split, "the saved variants can be arbitrated: strict overlap splits")

        // Saving again opens the same case instead of installing a copy; View run opens the stored run.
        e.vm.onUiEvent(FoundryUiEvent.SaveAsCase)
        e.vm.onUiEvent(FoundryUiEvent.OpenRunDetail)
        advanceUntilIdle()
        assertEquals(FoundryEffect.OpenRulings(CASE_ID), effects[1])
        assertEquals(FoundryEffect.OpenAgentRun(assertNotNull(done.runId)), effects[2])
        assertEquals(1, e.cases.getAll().getOrThrow().size)
    }

    @Test
    fun `with no provider Start replays the recorded run and Save uses its recorded request`() = runTest {
        val e = env()
        e.useProvider()
        advanceUntilIdle()
        e.vm.onUiEvent(FoundryUiEvent.CountChanged(3))
        e.vm.onUiEvent(FoundryUiEvent.Start)
        e.vm.awaitState { !it.running && it.runId != null }

        e.replayOnly()
        advanceUntilIdle()
        assertFalse(e.state().canRunLive)
        e.vm.onUiEvent(FoundryUiEvent.PresetSelected(FoundryPreset.DedupKeepOrder))
        e.vm.onUiEvent(FoundryUiEvent.Start)
        val replayed = e.vm.awaitState { !it.running && it.runId != null && it.variants.size == 3 && it.title == FoundryPresets.MERGE_TITLE }
        assertEquals(listOf(FoundryParamUi("intervals", FoundryParamKind.Intervals)), replayed.params, "the form shows what the replay built")
        assertTrue(replayed.transcript.any { it is AgentTranscriptItemUi.StatusNote && it.text == FoundryViewModel.REPLAYING })
        assertEquals(1, e.factory.created.size, "replay-only creates no executor")

        e.vm.onUiEvent(FoundryUiEvent.SaveAsCase)
        advanceUntilIdle()
        assertEquals(CASE_ID, e.state().savedCaseId)
        assertEquals(FoundryPresets.MERGE_STATEMENT, e.cases.loadSpec(CASE_ID).getOrThrow()?.manifest?.statement)
    }

    /**
     * Audit 11: a replay may replay a Foundry run of another statement, whose recorded request then replaces the form.
     * Save used to be enabled (running cleared) before that request was adopted, so a Save in between installed the
     * form's statement and schema with variants written for another one. Save is enabled only once the request is in.
     */
    @Test
    fun `Save enabled by a finished replay always saves the replayed run's request`() = runTest {
        val e = env(runsDispatcher = Dispatchers.Default)
        e.useProvider()
        advanceUntilIdle()
        e.vm.onUiEvent(FoundryUiEvent.CountChanged(3))
        e.vm.onUiEvent(FoundryUiEvent.Start)
        e.vm.awaitState { !it.running && it.runId != null }

        e.replayOnly()
        advanceUntilIdle()
        e.vm.onUiEvent(FoundryUiEvent.PresetSelected(FoundryPreset.DedupKeepOrder))
        e.vm.onUiEvent(FoundryUiEvent.Start)
        // The very first state in which Save is enabled: the person taps it at once.
        val first = e.vm.awaitState { it.canSave }
        assertEquals(FoundryPresets.MERGE_TITLE, first.title, "Save is enabled before the replayed request is shown")
        e.vm.onUiEvent(FoundryUiEvent.SaveAsCase)
        val saved = e.vm.awaitState { !it.saving && (it.savedCaseId != null || it.error != null) }

        assertNull(saved.error)
        assertEquals(CASE_ID, saved.savedCaseId)
        assertEquals(FoundryPresets.MERGE_STATEMENT, e.cases.loadSpec(CASE_ID).getOrThrow()?.manifest?.statement)
    }

    /**
     * Audit 11: Stop then Start in the same frame. The stopped run's `finally` runs on a later dispatch and used to
     * clear `running` for the new run, so Stop no longer reached it and a third run could overlap it.
     */
    @Test
    fun `a Start right after Stop keeps the new run running`() = runTest {
        val e = env()
        e.useProvider()
        e.factory.gateAt = 5
        advanceUntilIdle()
        e.vm.onUiEvent(FoundryUiEvent.Start)
        e.vm.awaitState { it.variants.size == 1 }
        e.factory.created.single().gateReached.await()

        e.vm.onUiEvent(FoundryUiEvent.Stop)
        e.vm.onUiEvent(FoundryUiEvent.Start)
        e.vm.awaitState { it.variants.size == 1 && e.factory.created.size == 2 }
        e.factory.created[1].gateReached.await()
        e.factory.created[0].closedSignal.await()
        advanceUntilIdle()

        assertTrue(e.state().running, "the second run is still running")
        e.vm.onUiEvent(FoundryUiEvent.Stop)
        e.factory.created[1].closedSignal.await()
        assertFalse(e.state().running)
    }

    @Test
    fun `Stop cancels a running Foundry, closes the executor and keeps the variants so far`() = runTest {
        val e = env()
        e.useProvider()
        e.factory.gateAt = 5
        advanceUntilIdle()
        e.vm.onUiEvent(FoundryUiEvent.Start)
        e.vm.awaitState { it.variants.size == 1 }
        e.factory.created.single().gateReached.await()

        e.vm.onUiEvent(FoundryUiEvent.Stop)
        val stopped = e.state()
        assertFalse(stopped.running)
        assertEquals(AgentTranscriptItemUi.StatusNote(FoundryViewModel.STOPPED, isError = false), stopped.transcript.last())
        assertEquals(1, stopped.variants.size)
        assertFalse(stopped.canSave, "one variant is not a case")
        // The cancelled run unwinds through Koog on Dispatchers.Default; its executor is closed on the way out. The test
        // waits on that close itself (no real-time polling), bounded only by runTest's own timeout.
        val executor = e.factory.created.single()
        executor.closedSignal.await()
        advanceUntilIdle()
        assertEquals(1, executor.closed)
        assertNull(e.state().runId)
        assertTrue(e.runs.observeAll().first().isEmpty(), "a stopped run stores nothing")

        // Start works again after a stop.
        e.factory.gateAt = null
        e.vm.onUiEvent(FoundryUiEvent.CountChanged(3))
        e.vm.onUiEvent(FoundryUiEvent.Start)
        assertEquals(3, e.vm.awaitState { !it.running && it.runId != null }.variants.size)
    }
}
