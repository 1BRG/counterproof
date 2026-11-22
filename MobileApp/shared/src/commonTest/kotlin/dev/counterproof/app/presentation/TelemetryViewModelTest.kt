@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.TelemetryRepository
import dev.counterproof.app.data.repository.UserDataRepository
import dev.counterproof.app.data.source.local.dao.UserDataDao
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryJson
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.usecase.ClearUserDataUseCase
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.TelemetryHarness
import dev.counterproof.app.presentation.screens.telemetry.TelemetryConsentUiEvent
import dev.counterproof.app.presentation.screens.telemetry.TelemetryConsentUiState
import dev.counterproof.app.presentation.screens.telemetry.TelemetryConsentViewModel
import dev.counterproof.app.presentation.screens.telemetry.TelemetryEffect
import dev.counterproof.app.presentation.screens.telemetry.TelemetryExportState
import dev.counterproof.app.presentation.screens.telemetry.TelemetryUiEvent
import dev.counterproof.app.presentation.screens.telemetry.TelemetryUiState
import dev.counterproof.app.presentation.screens.telemetry.TelemetryViewModel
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
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Telemetry screen's ViewModel (opt-in, export, share, Delete all) and the one-time consent sheet's. */
class TelemetryViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(val h: TelemetryHarness, val vm: TelemetryViewModel, val appUtil: RecordingAppUtil, val effects: List<TelemetryEffect>) {
        val state: TelemetryUiState get() = vm.uiState.value
    }

    private suspend fun TestScope.env(isDesktop: Boolean = true): Env {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val h = TelemetryHarness(settings, backgroundScope)
        val appUtil = RecordingAppUtil()
        val vm = TelemetryViewModel(
            telemetry = h.logger,
            repository = TelemetryRepository(h.dao, BackgroundExecutor(main)),
            exporter = h.exporter(),
            settings = settings,
            appUtil = appUtil,
            isDesktop = isDesktop,
        )
        val effects = mutableListOf<TelemetryEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        advanceUntilIdle()
        return Env(h, vm, appUtil, effects)
    }

    /** Opts in through the screen and logs [n] probe events. */
    private suspend fun TestScope.recording(e: Env, n: Int = 2) {
        e.vm.onUiEvent(TelemetryUiEvent.ToggleOptIn(true))
        advanceUntilIdle()
        repeat(n) { i -> e.h.logger.log(TelemetryEvents.PROBE_COMMITTED, sessionId = "s1", caseId = "longest-run") { put("ordinal", i + 1) } }
        e.h.logger.flush()
        advanceUntilIdle()
    }

    @Test
    fun `the switch opts in with a participant, shows the rows and opts out again`() = runTest {
        val e = env()
        assertFalse(e.state.loading)
        assertFalse(e.state.optIn)
        assertNull(e.state.participantShort)
        assertEquals(0, e.state.count)

        recording(e, n = 1)
        val participant = e.h.settings.current().participantId
        assertTrue(e.state.optIn)
        assertEquals(participant.take(8), e.state.participantShort)
        assertEquals(2, e.state.count)
        assertEquals(2, e.state.pending)
        assertEquals(listOf(TelemetryEvents.PROBE_COMMITTED, TelemetryEvents.CONSENT_CHANGED), e.state.rows.map { it.type }, "newest first")
        assertEquals("2026-11-28T14:03:11Z", e.state.rows.first().time)
        assertEquals("""{"ordinal":1}""", e.state.rows.first().payload)
        assertEquals(listOf(TelemetryEvents.CONSENT_CHANGED, TelemetryEvents.PROBE_COMMITTED), e.state.typeCounts.map { it.type })

        e.vm.onUiEvent(TelemetryUiEvent.ToggleOptIn(false))
        advanceUntilIdle()
        e.h.logger.flush()
        advanceUntilIdle()
        assertFalse(e.state.optIn)
        assertNull(e.state.participantShort)
        assertEquals(3, e.state.count, "the opt-out itself is the last row")
        assertEquals("""{"optIn":false}""", e.state.rows.first().payload)
    }

    @Test
    fun `export pending asks the screen to save and marks rows only once the file is written`() = runTest {
        val e = env()
        recording(e)
        assertTrue(e.state.canExportPending)

        e.vm.onUiEvent(TelemetryUiEvent.Export(onlyPending = true))
        advanceUntilIdle()
        val save = assertIs<TelemetryEffect.SaveFile>(e.effects.single())
        assertTrue(save.fileName.startsWith("counterproof-3f6c1e0a-") && save.fileName.endsWith(".jsonl"), save.fileName)
        assertEquals(3, save.text.trimEnd('\n').split('\n').map(TelemetryJson::decode).size)
        assertEquals(TelemetryExportState.Working, e.state.exportState)
        assertEquals(3, e.state.pending, "nothing is marked before the save")

        e.vm.onUiEvent(TelemetryUiEvent.FileSaved("export.jsonl", null))
        advanceUntilIdle()
        assertEquals(TelemetryExportState.Saved("export.jsonl", 3), e.state.exportState)
        assertEquals(0, e.state.pending)
        assertEquals(3, e.state.count)
        assertFalse(e.state.canExportPending)

        // With nothing pending, a pending export says so and opens no dialog.
        e.vm.onUiEvent(TelemetryUiEvent.Export(onlyPending = true))
        advanceUntilIdle()
        assertEquals(TelemetryExportState.NothingToExport, e.state.exportState)
        assertEquals(1, e.effects.size)

        // Export all still offers every own row.
        e.vm.onUiEvent(TelemetryUiEvent.Export(onlyPending = false))
        advanceUntilIdle()
        assertEquals(3, assertIs<TelemetryEffect.SaveFile>(e.effects.last()).text.trimEnd('\n').split('\n').size)
    }

    @Test
    fun `a failed or cancelled save marks nothing`() = runTest {
        val e = env()
        recording(e)

        e.vm.onUiEvent(TelemetryUiEvent.Export(onlyPending = true))
        advanceUntilIdle()
        e.vm.onUiEvent(TelemetryUiEvent.FileSaved(null, "disk full"))
        advanceUntilIdle()
        assertEquals(TelemetryExportState.Failed("disk full"), e.state.exportState)
        assertEquals(3, e.state.pending)

        e.vm.onUiEvent(TelemetryUiEvent.Export(onlyPending = true))
        advanceUntilIdle()
        e.vm.onUiEvent(TelemetryUiEvent.FileSaved(null, null))
        advanceUntilIdle()
        assertEquals(TelemetryExportState.Idle, e.state.exportState)
        assertEquals(3, e.state.pending)
        assertTrue(e.h.dao.rows.value.none { it.exported })
    }

    @Test
    fun `share hands every own row to the share sheet without marking them`() = runTest {
        val e = env(isDesktop = false)
        recording(e)

        e.vm.onUiEvent(TelemetryUiEvent.Share)
        advanceUntilIdle()
        val (title, text) = e.appUtil.shared.single()
        assertEquals(TelemetryViewModel.SHARE_TITLE, title)
        assertEquals(3, text.trimEnd('\n').split('\n').size)
        assertEquals(TelemetryExportState.Shared(3), e.state.exportState)
        assertEquals(3, e.state.pending)
        assertFalse(e.state.isDesktop)
    }

    @Test
    fun `delete all asks first, then removes every event`() = runTest {
        val e = env()
        recording(e)

        e.vm.onUiEvent(TelemetryUiEvent.DeleteAll)
        advanceUntilIdle()
        assertTrue(e.state.confirmDelete)
        e.vm.onUiEvent(TelemetryUiEvent.DismissDeleteAll)
        advanceUntilIdle()
        assertFalse(e.state.confirmDelete)
        assertEquals(3, e.state.count)

        e.vm.onUiEvent(TelemetryUiEvent.DeleteAll)
        e.vm.onUiEvent(TelemetryUiEvent.ConfirmDeleteAll)
        advanceUntilIdle()
        assertFalse(e.state.confirmDelete)
        assertEquals(0, e.state.count)
        assertTrue(e.state.rows.isEmpty())
        assertEquals(TelemetryViewModel.DELETED, e.state.message)
        assertTrue(e.state.optIn, "deleting the log does not change the opt-in")
        e.vm.onUiEvent(TelemetryUiEvent.MessageShown)
        advanceUntilIdle()
        assertNull(e.state.message)
    }

    @Test
    fun `the raw viewer never shows a ruling's stored truth`() {
        assertEquals(
            """{"questionIndex":1,"decision":"BLOCK"}""",
            TelemetryViewModel.displayPayload("""{"questionIndex":1,"matchedTruth":true,"decision":"BLOCK"}"""),
        )
        assertEquals("not json", TelemetryViewModel.displayPayload("not json"))
    }

    // ── The consent sheet ─────────────────────────────────────────────────────

    private class ConsentEnv(val h: TelemetryHarness, val db: FakeBenchDatabase, val vm: TelemetryConsentViewModel) {
        val visible: Boolean get() = vm.uiState.value.visible
    }

    private suspend fun TestScope.consentEnv(): ConsentEnv {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val h = TelemetryHarness(settings, backgroundScope)
        val db = FakeBenchDatabase()
        val cases = db.caseRepository(main)
        cases.install(CaseFixtures.loadSpec("longest-run"), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 0, createdAt = 0).getOrThrow()
        val vm = TelemetryConsentViewModel(settings, cases, h.logger)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        advanceUntilIdle()
        return ConsentEnv(h, db, vm)
    }

    private suspend fun TestScope.closeFirstCase(c: ConsentEnv) {
        c.db.caseRepository(main).markClosed("longest-run", at = 5, efficiency = 80).getOrThrow()
        advanceUntilIdle()
    }

    @Test
    fun `the consent sheet waits for the first closed case and accepting opts in`() = runTest {
        val c = consentEnv()
        assertFalse(c.visible, "no closed case yet")

        closeFirstCase(c)
        assertTrue(c.visible)

        c.vm.onUiEvent(TelemetryConsentUiEvent.Accept)
        runCurrent()
        assertFalse(c.visible, "the sheet goes")
        advanceUntilIdle()
        c.h.logger.flush()
        val s = c.h.settings.current()
        assertTrue(s.consentAsked && s.telemetryOptIn && s.participantId.isNotBlank())
        assertEquals(listOf(TelemetryEvents.CONSENT_CHANGED), c.h.dao.types)

        // A later sheet (another launch) never shows again.
        val again = TelemetryConsentViewModel(c.h.settings, c.db.caseRepository(main), c.h.logger)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { again.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(TelemetryConsentUiState(visible = false), again.uiState.value)
    }

    @Test
    fun `not now and dismissing mark the consent asked and record nothing`() = runTest {
        for (event in listOf(TelemetryConsentUiEvent.Decline, TelemetryConsentUiEvent.Dismiss)) {
            val c = consentEnv()
            closeFirstCase(c)
            assertTrue(c.visible)

            c.vm.onUiEvent(event)
            c.vm.onUiEvent(TelemetryConsentUiEvent.Accept) // a second tap after the choice is ignored
            advanceUntilIdle()
            c.h.logger.flush()
            assertFalse(c.visible)
            val s = c.h.settings.current()
            assertTrue(s.consentAsked, "$event")
            assertFalse(s.telemetryOptIn, "$event")
            assertEquals("", s.participantId)
            assertTrue(c.h.dao.rows.value.isEmpty())
        }
    }

    // ── Audit of Epic 12 ──────────────────────────────────────────────────────

    /**
     * Audit of Epic 12: Clear user data resets `consentAsked` while the app runs, and the nav host's consent ViewModel
     * lives on. Before the fix its local "decided" flag stayed set, so the sheet never asked again until a restart.
     */
    @Test
    fun `the consent sheet asks again after the user data is cleared`() = runTest {
        val c = consentEnv()
        closeFirstCase(c)
        c.vm.onUiEvent(TelemetryConsentUiEvent.Decline)
        advanceUntilIdle()
        assertFalse(c.visible)

        c.h.settings.update { AppSettings.Default.copy(corpusVersion = it.corpusVersion) } // what the wipe writes
        advanceUntilIdle()
        assertTrue(c.visible, "a closed case and the consent not asked: the sheet is back")

        c.vm.onUiEvent(TelemetryConsentUiEvent.Accept)
        advanceUntilIdle()
        c.h.logger.flush()
        assertFalse(c.visible)
        assertTrue(c.h.settings.current().telemetryOptIn, "the new choice is taken")
    }

    /**
     * Audit of Epic 12: an event logged while Clear user data runs (a site that fires during the wipe, or one still in
     * the logger's queue) was written after the telemetry table was emptied, keeping a row of the old participant.
     */
    @Test
    fun `clearing user data leaves no telemetry row behind, queued or logged during the wipe`() = runTest {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val h = TelemetryHarness(settings, backgroundScope)
        h.optInFresh()
        val dao = object : UserDataDao {
            override suspend fun deleteProbeAttempts() = Unit
            override suspend fun deleteSessions() = Unit
            override suspend fun deleteWitnesses() = Unit
            override suspend fun deleteRulings() = Unit
            override suspend fun deleteRatingHistory() = Unit
            override suspend fun deleteDistilledSuites() = Unit
            override suspend fun deleteTunnelRuns() = Unit
            override suspend fun deleteUserCapsules() = Unit
            override suspend fun deleteUserAgentRuns() = Unit
            override suspend fun deleteTelemetryEvents() = h.dao.deleteAll()
            override suspend fun deleteLanesOfUserCases() = Unit
            override suspend fun deleteUserCases(): Int {
                h.logger.log(TelemetryEvents.REVEAL_USED, sessionId = "s1", caseId = "longest-run") { put("gateIndex", 0) }
                return 0
            }
            override suspend fun resetBundledCaseProgress() = Unit
            override suspend fun resetLaneStatuses() = Unit
        }
        val clear = ClearUserDataUseCase(
            userData = UserDataRepository(dao, BackgroundExecutor(main)),
            cases = FakeBenchDatabase().caseRepository(main),
            settings = settings,
            benchSession = BenchSessionHolder(),
            telemetry = h.logger,
        )
        h.logger.log(TelemetryEvents.PROBE_COMMITTED, sessionId = "s1", caseId = "longest-run") { put("ordinal", 1) }

        clear().getOrThrow()
        h.logger.flush()
        advanceUntilIdle()

        assertEquals(emptyList(), h.dao.types)
        assertFalse(settings.current().telemetryOptIn)
        assertEquals("", settings.current().participantId)
    }
}
