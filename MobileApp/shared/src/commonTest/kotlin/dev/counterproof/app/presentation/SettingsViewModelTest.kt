package dev.counterproof.app.presentation

import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.UserDataRepository
import dev.counterproof.app.data.source.local.dao.UserDataDao
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.usecase.ClearUserDataUseCase
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.presentation.screens.settings.OllamaTestState
import dev.counterproof.app.presentation.screens.settings.SettingsEffect
import dev.counterproof.app.presentation.screens.settings.SettingsUiEvent
import dev.counterproof.app.presentation.screens.settings.SettingsViewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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
import kotlinx.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Settings: provider switching, masked keys, the desktop-only Ollama test, Bench preferences and Delete all data. */
class SettingsViewModelTest {
    private val main = StandardTestDispatcher()
    private val rawKey = "sk-live-abcdef123456"

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class CountingUserDataDao : UserDataDao {
        var cleared = 0

        override suspend fun clearUserData(): Int {
            cleared++
            return 0
        }

        override suspend fun deleteProbeAttempts() = Unit
        override suspend fun deleteSessions() = Unit
        override suspend fun deleteWitnesses() = Unit
        override suspend fun deleteRulings() = Unit
        override suspend fun deleteRatingHistory() = Unit
        override suspend fun deleteDistilledSuites() = Unit
        override suspend fun deleteTunnelRuns() = Unit
        override suspend fun deleteUserCapsules() = Unit
        override suspend fun deleteUserAgentRuns() = Unit
        override suspend fun deleteTelemetryEvents() = Unit
        override suspend fun deleteLanesOfUserCases() = Unit
        override suspend fun deleteUserCases() = 0
        override suspend fun resetBundledCaseProgress() = Unit
        override suspend fun resetLaneStatuses() = Unit
    }

    private class Env(
        val vm: SettingsViewModel,
        val settings: SettingsRepository,
        val dao: CountingUserDataDao,
        val holder: BenchSessionHolder,
        val effects: MutableList<SettingsEffect>,
    ) {
        val state get() = vm.uiState.value
    }

    /** Ollama answers on host `ok`; any other host refuses the connection. */
    private fun ollamaClient(): HttpClient = HttpClient(
        MockEngine(
            MockEngineConfig().apply {
                dispatcher = main
                addHandler { request ->
                    if (request.url.host != "ok") throw IOException("Connection refused")
                    respond(
                        """{"models":[{"name":"llama3.2:latest"},{"name":"qwen2.5-coder:32b"}]}""",
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        ),
    )

    private fun TestScope.env(isDesktop: Boolean, initial: (AppSettings) -> AppSettings = { it }): Env {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        backgroundScope.launch { settings.update(initial) }
        runCurrent()
        val dao = CountingUserDataDao()
        val holder = BenchSessionHolder()
        val clear = ClearUserDataUseCase(
            userData = UserDataRepository(dao, BackgroundExecutor(main)),
            cases = FakeBenchDatabase().caseRepository(main),
            settings = settings,
            benchSession = holder,
        )
        val vm = SettingsViewModel(settings, clear, ollamaClient(), isDesktop = isDesktop, defaultParallelism = 3)
        val effects = mutableListOf<SettingsEffect>()
        // Unconfined: effects are collected the moment they are sent (advanceUntilIdle skips background work).
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        advanceUntilIdle()
        return Env(vm, settings, dao, holder, effects)
    }

    private fun Env.messages(): List<String> = effects.filterIsInstance<SettingsEffect.Message>().map { it.text }

    @Test
    fun `settings load with the platform's providers`() = runTest {
        val android = env(isDesktop = false)
        assertFalse(android.state.loading)
        assertEquals(AiProviderKind.DEMO, android.state.provider, "a fresh install starts on the Counterproof Server")
        assertFalse(AiProviderKind.OLLAMA in android.state.providers)
        assertEquals(3, android.state.effectiveFuzzWorkers)
        assertEquals("42", android.state.seedText)

        val desktop = env(isDesktop = true)
        assertTrue(AiProviderKind.OLLAMA in desktop.state.providers)
    }

    @Test
    fun `switching provider resets the model to the new default and persists`() = runTest {
        val e = env(isDesktop = false)

        e.vm.onUiEvent(SettingsUiEvent.ProviderChanged(AiProviderKind.OPENAI))
        advanceUntilIdle()
        assertEquals(AiProviderKind.OPENAI, e.state.provider)
        assertEquals("gpt-6.2-sol", e.state.defaultModel)
        assertEquals(ModelCatalog.defaultModelId(AiProviderKind.OPENAI), e.state.defaultModel)
        assertEquals(ModelCatalog.suggestions(AiProviderKind.OPENAI), e.state.modelSuggestions)
        assertEquals(AiProviderKind.OPENAI, e.settings.current().ai.provider)

        e.vm.onUiEvent(SettingsUiEvent.ModelChanged("gpt-4.1"))
        advanceUntilIdle()
        assertEquals("gpt-4.1", e.settings.current().ai.model)

        e.vm.onUiEvent(SettingsUiEvent.ProviderChanged(AiProviderKind.ANTHROPIC))
        advanceUntilIdle()
        assertEquals("", e.state.model)
        assertEquals("", e.settings.current().ai.model)
        assertEquals("claude-sonnet-5-5", e.state.defaultModel)
        assertEquals(listOf("claude-sonnet-5-5", "claude-haiku-5-5", "claude-opus-5-5", "claude-fable-5-2"), e.state.modelSuggestions)

        e.vm.onUiEvent(SettingsUiEvent.DeidentifyToggled(false))
        advanceUntilIdle()
        assertFalse(e.settings.current().ai.deidentify)
    }

    @Test
    fun `api keys are stored but only their masked form reaches the state`() = runTest {
        val e = env(isDesktop = false)
        e.vm.onUiEvent(SettingsUiEvent.ProviderChanged(AiProviderKind.OPENAI))

        e.vm.onUiEvent(SettingsUiEvent.SaveApiKey(AiProviderKind.OPENAI, "  $rawKey "))
        advanceUntilIdle()

        assertEquals(rawKey, e.settings.current().ai.keyFor(AiProviderKind.OPENAI))
        assertEquals("••••3456", e.state.activeKey?.masked)
        assertFalse(rawKey in e.state.toString())
        assertFalse(rawKey in SettingsUiEvent.SaveApiKey(AiProviderKind.OPENAI, rawKey).toString())
        assertTrue(e.messages().none { rawKey in it })
        assertTrue("OpenAI key saved." in e.messages())

        e.vm.onUiEvent(SettingsUiEvent.SaveApiKey(AiProviderKind.OPENAI, "   "))
        advanceUntilIdle()
        assertTrue("Enter a key first." in e.messages())
        assertEquals(rawKey, e.settings.current().ai.keyFor(AiProviderKind.OPENAI))

        e.vm.onUiEvent(SettingsUiEvent.ClearApiKey(AiProviderKind.OPENAI))
        advanceUntilIdle()
        assertNull(e.state.activeKey?.masked)
        assertEquals("", e.settings.current().ai.keyFor(AiProviderKind.OPENAI))
    }

    @Test
    fun `ollama is refused on android`() = runTest {
        val e = env(isDesktop = false)

        e.vm.onUiEvent(SettingsUiEvent.ProviderChanged(AiProviderKind.OLLAMA))
        e.vm.onUiEvent(SettingsUiEvent.TestOllamaConnection)
        advanceUntilIdle()

        assertEquals(AiProviderKind.DEMO, e.state.provider, "the refused switch leaves the fresh-install provider")
        assertEquals(OllamaTestState.Idle, e.state.ollamaTest)
        assertTrue("Ollama runs on desktop only." in e.messages())
        assertEquals(AiProviderKind.DEMO, e.settings.current().ai.provider, "nothing is stored by the refused switch")
    }

    @Test
    fun `a stored ollama provider shows as none on android`() = runTest {
        val e = env(isDesktop = false) { it.copy(ai = it.ai.copy(provider = AiProviderKind.OLLAMA)) }
        assertEquals(AiProviderKind.NONE, e.state.provider)
    }

    @Test
    fun `the desktop ollama test lists models or explains the failure`() = runTest {
        val e = env(isDesktop = true)
        e.vm.onUiEvent(SettingsUiEvent.ProviderChanged(AiProviderKind.OLLAMA))
        e.vm.onUiEvent(SettingsUiEvent.BaseUrlChanged("http://ok:11434"))

        e.vm.onUiEvent(SettingsUiEvent.TestOllamaConnection)
        assertEquals(OllamaTestState.Testing, e.state.ollamaTest)
        advanceUntilIdle()
        assertEquals(OllamaTestState.Connected(listOf("llama3.2:latest", "qwen2.5-coder:32b")), e.state.ollamaTest)
        assertEquals("http://ok:11434", e.settings.current().ai.baseUrl)

        e.vm.onUiEvent(SettingsUiEvent.ModelChanged("qwen2.5-coder:32b"))
        advanceUntilIdle()
        assertEquals("qwen2.5-coder:32b", e.settings.current().ai.model)

        e.vm.onUiEvent(SettingsUiEvent.BaseUrlChanged("http://down:11434"))
        assertEquals(OllamaTestState.Idle, e.state.ollamaTest)
        e.vm.onUiEvent(SettingsUiEvent.TestOllamaConnection)
        advanceUntilIdle()
        val failed = assertIs<OllamaTestState.Failed>(e.state.ollamaTest)
        assertTrue("Connection refused" in failed.message, failed.message)
    }

    @Test
    fun `fuzz workers and the seed are validated before they are stored`() = runTest {
        val e = env(isDesktop = false)

        e.vm.onUiEvent(SettingsUiEvent.FuzzWorkersChanged(5))
        advanceUntilIdle()
        assertEquals(5, e.state.fuzzWorkers)
        assertEquals(5, e.settings.current().fuzzWorkers)

        e.vm.onUiEvent(SettingsUiEvent.FuzzWorkersChanged(SettingsViewModel.MAX_FUZZ_WORKERS + 1))
        e.vm.onUiEvent(SettingsUiEvent.FuzzWorkersChanged(-1))
        advanceUntilIdle()
        assertEquals(5, e.settings.current().fuzzWorkers)
        assertEquals(2, e.messages().count { "Fuzz workers" in it })

        e.vm.onUiEvent(SettingsUiEvent.FuzzWorkersChanged(0))
        advanceUntilIdle()
        assertEquals(0, e.settings.current().fuzzWorkers)
        assertEquals(3, e.state.effectiveFuzzWorkers)

        e.vm.onUiEvent(SettingsUiEvent.SessionSeedChanged("12x"))
        advanceUntilIdle()
        assertEquals("12x", e.state.seedText)
        assertTrue(e.state.seedError != null)
        assertEquals(AppSettings.DEFAULT_SESSION_SEED, e.settings.current().sessionSeed)

        e.vm.onUiEvent(SettingsUiEvent.SessionSeedChanged("-4"))
        advanceUntilIdle()
        assertTrue(e.state.seedError != null)

        e.vm.onUiEvent(SettingsUiEvent.SessionSeedChanged("1234"))
        advanceUntilIdle()
        assertNull(e.state.seedError)
        assertEquals(1234L, e.settings.current().sessionSeed)

        e.vm.onUiEvent(SettingsUiEvent.HapticsToggled(false))
        e.vm.onUiEvent(SettingsUiEvent.ReduceMotionToggled(true))
        e.vm.onUiEvent(SettingsUiEvent.SoundEffectsToggled(false))
        advanceUntilIdle()
        assertFalse(e.settings.current().haptics)
        assertTrue(e.settings.current().reduceMotion)
        assertFalse(e.settings.current().soundEffects)
        assertFalse(e.state.soundEffects)
    }

    @Test
    fun `delete all data asks first, then resets everything but the corpus version`() = runTest {
        val e = env(isDesktop = false) {
            it.copy(
                corpusVersion = 5,
                introSeen = true,
                sessionSeed = 7,
                ai = it.ai.copy(provider = AiProviderKind.OPENAI, keys = mapOf(AiProviderKind.OPENAI to rawKey)),
            )
        }
        e.holder.open("longest-run")

        e.vm.onUiEvent(SettingsUiEvent.RequestDeleteAllData)
        assertTrue(e.state.confirmDelete)
        e.vm.onUiEvent(SettingsUiEvent.DismissDeleteAllData)
        assertFalse(e.state.confirmDelete)
        advanceUntilIdle()
        assertEquals(0, e.dao.cleared)

        e.vm.onUiEvent(SettingsUiEvent.RequestDeleteAllData)
        e.vm.onUiEvent(SettingsUiEvent.ConfirmDeleteAllData)
        assertTrue(e.state.deleting)
        advanceUntilIdle()

        assertEquals(1, e.dao.cleared)
        assertFalse(e.state.deleting)
        assertFalse(e.state.confirmDelete)
        assertEquals(AppSettings.Default.copy(corpusVersion = 5), e.settings.current())
        assertEquals(AiProviderKind.DEMO, e.state.provider, "reset returns to the fresh-install provider")
        assertTrue(e.state.keys.none { it.isSet })
        assertEquals("42", e.state.seedText)
        assertNull(e.holder.focus.value)
        assertTrue(SettingsEffect.DataCleared in e.effects)
    }
}
