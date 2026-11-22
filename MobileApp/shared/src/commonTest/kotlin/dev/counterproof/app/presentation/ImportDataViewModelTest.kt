@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.corpus.CaseJsonImporter
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.TelemetryRepository
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.telemetry.ImportFileInput
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryImportFileResult
import dev.counterproof.app.data.telemetry.TelemetryImporter
import dev.counterproof.app.data.telemetry.ThesisSummary
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.ImportFixtures.envelopeLine
import dev.counterproof.app.fixtures.ImportFixtures.portableLine
import dev.counterproof.app.fixtures.TelemetryHarness
import dev.counterproof.app.presentation.screens.importdata.CaseImportState
import dev.counterproof.app.presentation.screens.importdata.ImportDataUiEvent
import dev.counterproof.app.presentation.screens.importdata.ImportDataUiState
import dev.counterproof.app.presentation.screens.importdata.ImportDataViewModel
import dev.counterproof.app.presentation.screens.importdata.SummaryState
import dev.counterproof.app.presentation.screens.importdata.SummaryWriter
import dev.counterproof.app.presentation.screens.importdata.TelemetryImportState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Import & Thesis Export ViewModel over the real importers, summary and in-memory DAOs. */
class ImportDataViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(val vm: ImportDataViewModel, val h: TelemetryHarness, val cases: CaseRepository) {
        val state: ImportDataUiState get() = vm.uiState.value
    }

    private suspend fun TestScope.env(isDesktop: Boolean = true, maxImportChars: Int = ImportDataViewModel.MAX_IMPORT_CHARS): Env {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val h = TelemetryHarness(settings, backgroundScope)
        val cases = FakeBenchDatabase().caseRepository(main)
        val repository = TelemetryRepository(h.dao, BackgroundExecutor(main))
        val vm = ImportDataViewModel(
            caseImporter = CaseJsonImporter(CaseFixtures.engine, cases, main, h.logger),
            telemetryImporter = TelemetryImporter(h.dao, main, h.logger),
            summary = ThesisSummary(repository, cases, localPlatform = "desktop-jvm", dispatcher = main),
            telemetry = repository,
            isDesktop = isDesktop,
            maxImportChars = maxImportChars,
        )
        advanceUntilIdle()
        return Env(vm, h, cases)
    }

    private class MapWriter : SummaryWriter {
        val files = LinkedHashMap<String, String>()

        override suspend fun write(fileName: String, text: String) {
            files[fileName] = text
        }
    }

    @Test
    fun `a case dataset is imported and reported per line`() = runTest {
        val e = env()
        e.vm.onUiEvent(ImportDataUiEvent.ImportCases("thesis.jsonl", portableLine(CaseFixtures.loadSpec("longest-run")) + "\n{bad"))
        assertEquals(CaseImportState.Working, e.state.caseResult, "busy at once")
        assertTrue(e.state.busy)
        advanceUntilIdle()

        val done = assertIs<CaseImportState.Done>(e.state.caseResult)
        assertEquals("thesis.jsonl", done.fileName)
        assertEquals(1, done.report.accepted)
        assertEquals(1, done.report.rejected)
        assertEquals(CaseSource.IMPORTED, e.cases.getCase("imp-longest-run").getOrThrow()!!.source)
        assertTrue(e.state.canAct)
    }

    @Test
    fun `several telemetry files import together and update the stored counts`() = runTest {
        val e = env()
        e.h.dao.insert(TelemetryEventEntity(type = TelemetryEvents.CONSENT_CHANGED, at = 1, participant = "me", payloadJson = "{}"))
        advanceUntilIdle()
        assertEquals(1 to 0, e.state.ownEvents to e.state.importedEvents)

        val a = envelopeLine(1, "alice", TelemetryEvents.CASE_OPENED, case = "longest-run")
        val b = envelopeLine(1, "bob", TelemetryEvents.CASE_OPENED, platform = "desktop-jvm")
        e.vm.onUiEvent(ImportDataUiEvent.ImportTelemetry(listOf(ImportFileInput("a.jsonl", a), ImportFileInput("b.jsonl", "$b\n$a\nnope"))))
        advanceUntilIdle()

        val done = assertIs<TelemetryImportState.Done>(e.state.telemetryResult)
        assertEquals(listOf(TelemetryImportFileResult("a.jsonl", 1, 0, 0), TelemetryImportFileResult("b.jsonl", 1, 1, 1, done.report.files[1].firstReasons)), done.report.files)
        assertEquals(1 to 2, e.state.ownEvents to e.state.importedEvents)

        e.vm.onUiEvent(ImportDataUiEvent.ImportTelemetry(emptyList()))
        assertEquals(done, e.state.telemetryResult, "an empty pick changes nothing")
    }

    @Test
    fun `the summary writes six CSVs through the folder writer, or reports the failure`() = runTest {
        val e = env()
        e.h.dao.insert(TelemetryEventEntity(type = TelemetryEvents.REDUCE_COMPLETED, at = 1, participant = "me", caseId = "longest-run", payloadJson = """{"fromElements":9,"toElements":2,"evaluations":31,"minimal":true}"""))
        val writer = MapWriter()
        e.vm.onUiEvent(ImportDataUiEvent.WriteSummary("thesis-out", writer))
        assertEquals(SummaryState.Working, e.state.summaryState)
        advanceUntilIdle()

        val written = assertIs<SummaryState.Written>(e.state.summaryState)
        assertEquals("thesis-out", written.folder)
        assertEquals(ThesisSummary.FILES, writer.files.keys.toList())
        assertEquals(ThesisSummary.FILES, written.rowCounts.keys.toList())
        assertEquals(1, written.rowCounts[ThesisSummary.REDUCTION])
        assertEquals("case,fromElements,toElements,evaluations,minimal\nlongest-run,9,2,31,true\n", writer.files[ThesisSummary.REDUCTION])

        e.vm.onUiEvent(ImportDataUiEvent.WriteSummary("read-only", SummaryWriter { _, _ -> throw IllegalStateException("folder is read-only") }))
        advanceUntilIdle()
        assertEquals(SummaryState.Failed("folder is read-only"), e.state.summaryState)
    }

    @Test
    fun `one job at a time - a second request while busy is refused with a message`() = runTest {
        val e = env()
        e.vm.onUiEvent(ImportDataUiEvent.ImportCases("thesis.jsonl", portableLine(CaseFixtures.loadSpec("longest-run"))))
        val writer = MapWriter()
        e.vm.onUiEvent(ImportDataUiEvent.WriteSummary("out", writer))
        e.vm.onUiEvent(ImportDataUiEvent.ImportTelemetry(listOf(ImportFileInput("a.jsonl", envelopeLine(1, "a", TelemetryEvents.CASE_OPENED)))))

        assertEquals(ImportDataViewModel.BUSY, e.state.message)
        assertEquals(SummaryState.Idle, e.state.summaryState)
        assertEquals(TelemetryImportState.Idle, e.state.telemetryResult)
        advanceUntilIdle()
        assertIs<CaseImportState.Done>(e.state.caseResult)
        assertTrue(writer.files.isEmpty())

        e.vm.onUiEvent(ImportDataUiEvent.MessageShown)
        assertNull(e.state.message)
    }

    @Test
    fun `off the desktop nothing runs`() = runTest {
        val e = env(isDesktop = false)
        e.vm.onUiEvent(ImportDataUiEvent.ImportCases("thesis.jsonl", portableLine(CaseFixtures.loadSpec("longest-run"))))
        e.vm.onUiEvent(ImportDataUiEvent.WriteSummary("out", MapWriter()))
        advanceUntilIdle()

        assertEquals(ImportDataViewModel.DESKTOP_ONLY, e.state.message)
        assertEquals(CaseImportState.Idle, e.state.caseResult)
        assertEquals(SummaryState.Idle, e.state.summaryState)
        assertTrue(e.cases.getAll().getOrThrow().isEmpty())
        assertEquals(false, e.state.canAct)
    }

    @Test
    fun `a file that cannot be read becomes a message`() = runTest {
        val e = env()
        e.vm.onUiEvent(ImportDataUiEvent.ReadFailed("access denied"))
        assertEquals("${ImportDataViewModel.READ_FAILED}: access denied", e.state.message)
        assertEquals(CaseImportState.Idle, e.state.caseResult)
    }

    /**
     * Audit of Epic 12: both importers read whole files in memory. A file over the cap is refused with a readable reason
     * before any parsing, and the screen is free again. Before the fix any size was imported.
     */
    @Test
    fun `a file over the import cap is refused with a readable reason`() = runTest {
        val e = env(maxImportChars = 64)
        val line = portableLine(CaseFixtures.loadSpec("longest-run"))
        e.vm.onUiEvent(ImportDataUiEvent.ImportCases("big.jsonl", line))
        advanceUntilIdle()
        assertEquals(CaseImportState.Failed(ImportDataViewModel.tooLarge("big.jsonl", 64)), e.state.caseResult)
        assertEquals("big.jsonl is larger than the import limit of 64 characters", ImportDataViewModel.tooLarge("big.jsonl", 64))
        assertTrue(e.cases.getAll().getOrThrow().isEmpty(), "nothing parsed or installed")

        val ok = ImportFileInput("small.jsonl", envelopeLine(1, "p", TelemetryEvents.CONSENT_CHANGED).take(10))
        e.vm.onUiEvent(ImportDataUiEvent.ImportTelemetry(listOf(ok, ImportFileInput("huge.jsonl", "x".repeat(65)))))
        advanceUntilIdle()
        assertEquals(TelemetryImportState.Failed(ImportDataViewModel.tooLarge("huge.jsonl", 64)), e.state.telemetryResult)
        assertTrue(e.h.dao.rows.value.isEmpty())
        assertTrue(e.state.canAct)
        assertEquals("16 MB", ImportDataViewModel.sizeLabel(ImportDataViewModel.MAX_IMPORT_CHARS))
    }
}
