package dev.counterproof.app.presentation

import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.domain.model.AgentRun
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.InMemoryAgentRunDao
import dev.counterproof.app.presentation.screens.lab.LabEffect
import dev.counterproof.app.presentation.screens.lab.LabUiEvent
import dev.counterproof.app.presentation.screens.lab.LabViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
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
import kotlin.test.assertTrue

/** The Lab over real repositories: provider summary, run shelves, the default case and the effects. */
class LabViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(
        val vm: LabViewModel,
        val settings: SettingsRepository,
        val runs: AgentRunRepository,
        val cases: CaseRepository,
        val holder: BenchSessionHolder,
        val effects: MutableList<LabEffect>,
    ) {
        val state get() = vm.uiState.value
    }

    private suspend fun TestScope.env(isDesktop: Boolean = false, openCase: String? = null, ai: AiSettings = AiSettings(provider = AiProviderKind.NONE)): Env {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        settings.update { it.copy(ai = ai) }
        val cases = FakeBenchDatabase().caseRepository(main)
        CASES.forEachIndexed { i, id ->
            cases.install(CaseFixtures.loadSpec(id), CaseSource.BUNDLED, corpusVersion = 5, sortOrder = i, createdAt = 0).getOrThrow()
        }
        val runs = AgentRunRepository(InMemoryAgentRunDao(), BackgroundExecutor(main))
        val holder = BenchSessionHolder()
        openCase?.let { holder.open(it) }
        val vm = LabViewModel(runs = runs, settings = settings, cases = cases, benchSession = holder, isDesktop = isDesktop)
        val effects = mutableListOf<LabEffect>()
        // Unconfined: the state is shared while subscribed, and effects are collected the moment they are sent.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        advanceUntilIdle()
        return Env(vm, settings, runs, cases, holder, effects)
    }

    private fun run(id: String, caseId: String, bundled: Boolean, startedAt: Long, verified: Boolean? = null) = AgentRun(
        id = id,
        caseId = caseId,
        agentKind = AgentKind.ADVERSARY,
        provider = "anthropic",
        model = "claude-sonnet-5-5",
        recordingJson = "{}",
        outcome = AgentOutcome.WITNESS,
        llmCalls = 6,
        toolCalls = 5,
        durationMs = 1_000,
        bundled = bundled,
        deidentified = false,
        replayVerified = verified,
        startedAt = startedAt,
    )

    companion object {
        val CASES = listOf("midpoint-overflow", "longest-run", "coins-greedy")
    }

    @Test
    fun `the provider card reads replay only, cloud and desktop Ollama`() = runTest {
        val replay = LabViewModel.providerOf(AiSettings(provider = AiProviderKind.NONE), isDesktop = false)
        assertFalse(replay.configured)
        assertEquals(AiProviderKind.NONE, replay.kind)
        assertEquals("", replay.modelLabel)

        val noKey = LabViewModel.providerOf(AiSettings(provider = AiProviderKind.ANTHROPIC), isDesktop = true)
        assertFalse(noKey.configured, "a cloud provider without a key only replays")
        assertEquals("Anthropic", noKey.providerLabel)

        val cloud = LabViewModel.providerOf(AiSettings(provider = AiProviderKind.ANTHROPIC, keys = mapOf(AiProviderKind.ANTHROPIC to "sk-test-1234")), isDesktop = false)
        assertTrue(cloud.configured)
        assertEquals(ModelCatalog.defaultModelId(AiProviderKind.ANTHROPIC), cloud.modelLabel)
        assertTrue(cloud.deidentify)

        val ollama = AiSettings(provider = AiProviderKind.OLLAMA, model = "qwen2.5-coder:32b", deidentify = false)
        val desktop = LabViewModel.providerOf(ollama, isDesktop = true)
        assertTrue(desktop.configured)
        assertEquals("Ollama", desktop.providerLabel)
        assertEquals("qwen2.5-coder:32b", desktop.modelLabel)
        assertFalse(desktop.deidentify)
        assertFalse(LabViewModel.providerOf(ollama, isDesktop = false).configured, "Ollama never runs on Android")

        // The view model shows the stored settings.
        val e = env(ai = AiSettings(provider = AiProviderKind.ANTHROPIC, keys = mapOf(AiProviderKind.ANTHROPIC to "sk-test-1234")))
        assertFalse(e.state.loading)
        assertTrue(e.state.provider.configured)
        assertFalse("sk-test-1234" in e.state.toString(), "keys never reach the state")
    }

    @Test
    fun `runs split into bundled and own shelves, newest first, with case titles`() = runTest {
        val e = env()
        e.runs.save(run("bundled:a", "longest-run", bundled = true, startedAt = 10, verified = true)).getOrThrow()
        e.runs.save(run("bundled:b", "coins-greedy", bundled = true, startedAt = 20)).getOrThrow()
        e.runs.save(run("mine-1", "midpoint-overflow", bundled = false, startedAt = 30)).getOrThrow()
        e.runs.save(run("mine-2", "gone-case", bundled = false, startedAt = 40, verified = false)).getOrThrow()
        advanceUntilIdle()

        assertEquals(listOf("bundled:b", "bundled:a"), e.state.bundledRuns.map { it.id })
        assertEquals(listOf("mine-2", "mine-1"), e.state.myRuns.map { it.id })
        assertTrue(e.state.bundledRuns.all { it.bundled } && e.state.myRuns.none { it.bundled })
        val longestTitle = e.cases.getCase("longest-run").getOrThrow()!!.title
        assertEquals(longestTitle, e.state.bundledRuns.single { it.id == "bundled:a" }.caseTitle)
        assertEquals(true, e.state.bundledRuns.single { it.id == "bundled:a" }.replayVerified)
        assertEquals("gone-case", e.state.myRuns.first().caseTitle, "an uninstalled case shows its id")
        assertEquals(false, e.state.myRuns.first().replayVerified)
    }

    /** Audit 11: a Foundry run's draft case (`foundry-draft`) is never installed, so its card read the raw id. */
    @Test
    fun `a Foundry run card reads Foundry, not its draft case id`() = runTest {
        val e = env()
        e.runs.save(run("foundry-1", "foundry-draft", bundled = false, startedAt = 50).copy(agentKind = AgentKind.FOUNDRY, outcome = AgentOutcome.VARIANTS)).getOrThrow()
        advanceUntilIdle()

        assertEquals(LabViewModel.FOUNDRY_RUN_TITLE, e.state.myRuns.single { it.id == "foundry-1" }.caseTitle)
    }

    @Test
    fun `the selected case follows the Bench, then longest-run, and a pick wins`() = runTest {
        val plain = env()
        assertEquals("longest-run", plain.state.selectedCaseId)
        assertEquals(CASES.size, plain.state.cases.size)

        val onBench = env(openCase = "coins-greedy")
        assertEquals("coins-greedy", onBench.state.selectedCaseId)
        onBench.holder.open("not-installed")
        advanceUntilIdle()
        assertEquals("longest-run", onBench.state.selectedCaseId, "a Bench case that is not installed is ignored")

        onBench.vm.onUiEvent(LabUiEvent.CaseSelected("midpoint-overflow"))
        advanceUntilIdle()
        assertEquals("midpoint-overflow", onBench.state.selectedCaseId)
        onBench.holder.open("coins-greedy")
        advanceUntilIdle()
        assertEquals("midpoint-overflow", onBench.state.selectedCaseId, "the person's pick wins over the Bench")
    }

    @Test
    fun `on the desktop OpenImport pushes Import and Thesis Export`() = runTest {
        val e = env(isDesktop = true)
        e.vm.onUiEvent(LabUiEvent.OpenImport)
        advanceUntilIdle()
        assertEquals(listOf<LabEffect>(LabEffect.OpenImport), e.effects)
    }

    @Test
    fun `events become navigation effects or messages`() = runTest {
        val e = env()
        e.vm.onUiEvent(LabUiEvent.OpenRun("bundled:a"))
        e.vm.onUiEvent(LabUiEvent.StartAdversary("longest-run"))
        e.vm.onUiEvent(LabUiEvent.OpenSettings)
        e.vm.onUiEvent(LabUiEvent.OpenFoundry)
        e.vm.onUiEvent(LabUiEvent.OpenTelemetry)
        e.vm.onUiEvent(LabUiEvent.OpenImport)
        advanceUntilIdle()
        assertEquals(
            listOf(
                LabEffect.OpenRun("bundled:a"),
                LabEffect.StartAdversary("longest-run"),
                LabEffect.OpenSettings,
                LabEffect.OpenFoundry,
                LabEffect.OpenTelemetry,
            ),
            e.effects,
            "Import is desktop only: nothing on Android",
        )

        e.vm.onUiEvent(LabUiEvent.StartAdversary("not-installed"))
        advanceUntilIdle()
        assertEquals(5, e.effects.size, "an unknown case starts nothing")
        assertEquals(LabViewModel.PICK_A_CASE, e.state.message)
        e.vm.onUiEvent(LabUiEvent.MessageShown)
        advanceUntilIdle()
        assertEquals(null, e.state.message)
    }

    @Test
    fun `desktop-only tools follow the platform flag`() = runTest {
        assertFalse(env(isDesktop = false).state.isDesktop)
        assertTrue(env(isDesktop = true).state.isDesktop)
    }
}
