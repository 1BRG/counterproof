package dev.counterproof.app.data.source.local

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.TelemetryRepository
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.telemetry.TelemetryExporter
import dev.counterproof.app.data.telemetry.TelemetryJson
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.TelemetryTypeCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Room 3 tests for `TelemetryEventDao`, [TelemetryRepository], [TelemetryLogger] and [TelemetryExporter] on SQLite. */
class TelemetryDaoTest {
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

    private fun row(type: String, at: Long = 10, importedFrom: String? = null, exported: Boolean = importedFrom != null) = TelemetryEventEntity(type = type, at = at, participant = "p", payloadJson = """{"k":1}""", exported = exported, importedFrom = importedFrom)

    @Test
    fun pendingExcludesImportedAndExportedRowsAndMarkExportedLeavesImportsAlone() = runTest {
        val dao = database.telemetryEventDao()
        val repository = TelemetryRepository(dao, executor)
        assertEquals(1L, dao.insert(row("case.opened")))
        dao.insert(row("probe.committed"))
        dao.insertAll(listOf(row("case.opened", importedFrom = "a.jsonl", exported = false), row("probe.committed")))

        assertEquals(listOf(1L, 2L, 4L), repository.pending(100).getOrThrow().map { it.seq }, "imported rows are never pending")
        assertEquals(listOf(1L), repository.pending(1).getOrThrow().map { it.seq })
        assertEquals(3, repository.observePendingCount().first())

        repository.markExported(2).getOrThrow()
        assertEquals(listOf(4L), repository.pending(100).getOrThrow().map { it.seq })
        val imported = repository.allOrdered().getOrThrow().single { it.importedFrom != null }
        assertEquals(false, imported.exported, "markExported touches own rows only")
        assertEquals(1, repository.observePendingCount().first())
    }

    @Test
    fun observesLatestCountsByTypeAndDeletesAll() = runTest {
        val dao = database.telemetryEventDao()
        val repository = TelemetryRepository(dao, executor)
        dao.insertAll(listOf(row("probe.committed"), row("case.opened"), row("probe.committed")))

        assertEquals(listOf(3L, 2L), repository.observeLatest(2).first().map { it.seq })
        assertEquals(3, repository.observeCount().first())
        val counts = listOf(TelemetryTypeCount("case.opened", 1), TelemetryTypeCount("probe.committed", 2))
        assertEquals(counts, repository.countByType().getOrThrow())
        assertEquals(counts, repository.observeCountByType().first())

        repository.deleteAll().getOrThrow()
        assertEquals(0, repository.observeCount().first())
        assertTrue(repository.allOrdered().getOrThrow().isEmpty())
    }

    @Test
    fun theLoggerWritesThroughRoomAndTheExporterBuildsJsonl() = runTest {
        val dao = database.telemetryEventDao()
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        val logger = TelemetryLogger(dao, settings, backgroundScope, clock = { 1_795_874_591_000L }, newParticipantId = { "abcdef12-3456" })
        logger.setOptIn(true)
        logger.log("case.opened", caseId = "longest-run") { put("claim", "REFUTE") }
        logger.flush()
        dao.insert(row("case.opened", importedFrom = "b.jsonl"))

        val exporter = TelemetryExporter(dao, settings, appVersion = "1.0.0", platform = "desktop-jvm", clock = { 1_795_874_591_000L })
        val bundle = exporter.build(onlyPending = true)
        assertEquals("counterproof-abcdef12-20261128-1403.jsonl", bundle.fileName)
        assertEquals(listOf("consent.changed", "case.opened"), bundle.text.trimEnd('\n').split('\n').map { TelemetryJson.decode(it).type })
        assertEquals(2L, bundle.maxSeq)

        exporter.markExported(bundle.maxSeq)
        assertTrue(dao.pending(100).isEmpty())
        assertEquals(2, exporter.build(onlyPending = false).count, "all own rows, never the imported one")
    }
}
