@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.data

import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.source.preferences.UserPreferences
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.presentation.screens.settings.SettingsViewModel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsRepositoryTest {

    /** Records every key written, on top of the in-memory fake. */
    private class RecordingPreferences(private val delegate: FakeUserPreferences = FakeUserPreferences()) : UserPreferences by delegate {
        val writes = mutableListOf<String>()

        override suspend fun putString(key: String, value: String) {
            writes += key
            delegate.putString(key, value)
        }

        override suspend fun putInt(key: String, value: Int) {
            writes += key
            delegate.putInt(key, value)
        }

        override suspend fun putLong(key: String, value: Long) {
            writes += key
            delegate.putLong(key, value)
        }

        override suspend fun putBoolean(key: String, value: Boolean) {
            writes += key
            delegate.putBoolean(key, value)
        }
    }

    @Test
    fun `settings are null until the first load, then the documented defaults`() = runTest {
        val repository = SettingsRepository(FakeUserPreferences(), backgroundScope)

        assertNull(repository.settings.value)
        runCurrent() // the initial load runs on backgroundScope, which advanceUntilIdle does not wait for

        val loaded = repository.settings.value
        assertEquals(AppSettings.Default, loaded)
        assertEquals(RatingSnapshot(1500.0, 350.0, 0.06), loaded?.rigor)
        assertEquals(AiProviderKind.DEMO, loaded?.ai?.provider)
        assertEquals("http://localhost:11434", loaded?.ai?.baseUrl)
        assertEquals(true, loaded?.ai?.deidentify)
        assertEquals(true, loaded?.haptics)
        assertEquals(42L, loaded?.sessionSeed)
        assertEquals(0, loaded?.corpusVersion)
        assertNull(loaded?.lastCaseId)
    }

    @Test
    fun `load reads stored keys, including ratings stored as strings`() = runTest {
        val prefs = FakeUserPreferences().apply {
            putString(UserPreferences.KEY_RIGOR_RATING, "1612.5")
            putString(UserPreferences.KEY_RIGOR_DEVIATION, "not a number")
            putString(UserPreferences.KEY_AI_PROVIDER, "anthropic")
            putString(UserPreferences.KEY_AI_KEY_ANTHROPIC, "sk-ant-secret")
            putBoolean(UserPreferences.KEY_TELEMETRY_OPT_IN, true)
            putInt(UserPreferences.KEY_CORPUS_VERSION, 3)
            putString(UserPreferences.KEY_LAST_CASE_ID, "longest-run")
        }

        val loaded = SettingsRepository(prefs, backgroundScope).current()

        assertEquals(1612.5, loaded.rigor.rating)
        assertEquals(350.0, loaded.rigor.deviation) // unparsable value falls back to the default
        assertEquals(AiProviderKind.ANTHROPIC, loaded.ai.provider)
        assertEquals("sk-ant-secret", loaded.ai.activeKey)
        assertTrue(loaded.telemetryOptIn)
        assertEquals(3, loaded.corpusVersion)
        assertEquals("longest-run", loaded.lastCaseId)
    }

    @Test
    fun `update writes only the keys that changed and survives a reload`() = runTest {
        val prefs = RecordingPreferences()
        val repository = SettingsRepository(prefs, backgroundScope)

        repository.update { it.copy(rigor = it.rigor.copy(rating = 1550.25), haptics = false) }

        assertEquals(listOf(UserPreferences.KEY_RIGOR_RATING, UserPreferences.KEY_HAPTICS), prefs.writes)

        prefs.writes.clear()
        repository.update { it } // no change, no write
        assertTrue(prefs.writes.isEmpty())

        val reloaded = SettingsRepository(prefs, backgroundScope).current()
        assertEquals(1550.25, reloaded.rigor.rating)
        assertFalse(reloaded.haptics)
    }

    @Test
    fun `tourSeen defaults to false, writes only its own key and survives a reload`() = runTest {
        val prefs = RecordingPreferences()
        val repository = SettingsRepository(prefs, backgroundScope)
        assertFalse(repository.current().tourSeen)

        repository.update { it.copy(tourSeen = true) }

        assertEquals(listOf(UserPreferences.KEY_TOUR_SEEN), prefs.writes)
        assertEquals("tour_seen", UserPreferences.KEY_TOUR_SEEN)
        assertTrue(SettingsRepository(prefs, backgroundScope).current().tourSeen)
    }

    @Test
    fun `update is a single writer`() = runTest {
        val repository = SettingsRepository(FakeUserPreferences(), backgroundScope)

        val jobs = List(50) { launch { repository.update { it.copy(fuzzWorkers = it.fuzzWorkers + 1) } } }
        jobs.forEach { it.join() }

        assertEquals(50, repository.current().fuzzWorkers)
    }

    @Test
    fun `api keys round-trip per provider and never appear in toString`() = runTest {
        val prefs = RecordingPreferences()
        val repository = SettingsRepository(prefs, backgroundScope)

        val updated = repository.update {
            it.copy(ai = it.ai.copy(provider = AiProviderKind.OPENAI, model = "gpt", keys = mapOf(AiProviderKind.OPENAI to "sk-openai-123")))
        }

        assertTrue(UserPreferences.KEY_AI_KEY_OPENAI in prefs.writes)
        assertFalse(UserPreferences.KEY_AI_KEY_ANTHROPIC in prefs.writes)
        assertEquals("sk-openai-123", SettingsRepository(prefs, backgroundScope).current().ai.keyFor(AiProviderKind.OPENAI))
        assertFalse("sk-openai-123" in updated.toString())
        assertFalse("sk-openai-123" in updated.ai.toString())
        assertTrue("openai" in updated.ai.toString())
    }

    @Test
    fun `derived flows emit distinct values only`() = runTest {
        val repository = SettingsRepository(FakeUserPreferences(), backgroundScope)
        val optIn = mutableListOf<Boolean>()
        val rigor = mutableListOf<RatingSnapshot>()
        val ai = mutableListOf<AiSettings>()
        val collector = UnconfinedTestDispatcher(testScheduler)
        backgroundScope.launch(collector) { repository.telemetryOptIn.toList(optIn) }
        backgroundScope.launch(collector) { repository.rigor.toList(rigor) }
        backgroundScope.launch(collector) { repository.aiConfig.toList(ai) }
        advanceUntilIdle()

        repository.update { it.copy(telemetryOptIn = true, participantId = "p-1") }
        repository.update { it.copy(haptics = false) } // unrelated: no new emission on the three flows
        repository.update { it.copy(rigor = RatingSnapshot(1600.0, 300.0, 0.06)) }
        repository.update { it.copy(ai = it.ai.copy(provider = AiProviderKind.OLLAMA, model = "qwen")) }
        advanceUntilIdle()

        assertEquals(listOf(false, true), optIn)
        assertEquals(listOf(RatingSnapshot.Default, RatingSnapshot(1600.0, 300.0, 0.06)), rigor)
        assertEquals(listOf(AiProviderKind.DEMO, AiProviderKind.OLLAMA), ai.map { it.provider })
        assertEquals("qwen", ai.last().model)
    }

    @Test
    fun `a fresh install with no stored provider starts on the Counterproof Server`() = runTest {
        val repository = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()

        val ai = repository.settings.value!!.ai
        assertEquals(AiProviderKind.DEMO, ai.provider)
        assertEquals("", ai.model, "a blank model resolves to the server's default model")
        assertEquals("Counterproof Server", SettingsViewModel.providerName(ai.provider))
    }

    @Test
    fun `an explicitly stored provider, including none, wins over the fresh-install default`() = runTest {
        for (kind in listOf(AiProviderKind.NONE, AiProviderKind.OLLAMA, AiProviderKind.OPENAI)) {
            val prefs = FakeUserPreferences().apply { putString(UserPreferences.KEY_AI_PROVIDER, kind.id) }
            val repository = SettingsRepository(prefs, backgroundScope)
            runCurrent()
            assertEquals(kind, repository.settings.value?.ai?.provider)
        }
    }

    @Test
    fun `switching off the default persists none and it survives a reload`() = runTest {
        val prefs = FakeUserPreferences()
        val repository = SettingsRepository(prefs, backgroundScope)
        runCurrent()
        repository.update { it.copy(ai = it.ai.copy(provider = AiProviderKind.NONE)) }
        advanceUntilIdle()

        assertEquals("none", prefs.getString(UserPreferences.KEY_AI_PROVIDER))
        val reloaded = SettingsRepository(prefs, backgroundScope)
        runCurrent()
        assertEquals(AiProviderKind.NONE, reloaded.settings.value?.ai?.provider)
    }

    @Test
    fun `provider ids map back to kinds and unknown ids fall back to none`() {
        AiProviderKind.entries.forEach { assertEquals(it, AiProviderKind.fromId(it.id)) }
        assertEquals(AiProviderKind.NONE, AiProviderKind.fromId("mystery"))
        assertEquals(AiProviderKind.NONE, AiProviderKind.fromId(null))
        assertEquals(listOf(AiProviderKind.OPENAI, AiProviderKind.ANTHROPIC, AiProviderKind.GOOGLE, AiProviderKind.OPENROUTER), AiProviderKind.cloud)
    }
}
