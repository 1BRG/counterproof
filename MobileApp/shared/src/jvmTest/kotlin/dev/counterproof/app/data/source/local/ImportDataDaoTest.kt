package dev.counterproof.app.data.source.local

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.corpus.CaseJsonImporter
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.TelemetryRepository
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.telemetry.ImportFileInput
import dev.counterproof.app.data.telemetry.ImportOriginCodec
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryExporter
import dev.counterproof.app.data.telemetry.TelemetryImportFileResult
import dev.counterproof.app.data.telemetry.TelemetryImporter
import dev.counterproof.app.data.telemetry.TelemetryJson
import dev.counterproof.app.data.telemetry.ThesisSummary
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.ImportFixtures.envelopeLine
import dev.counterproof.app.fixtures.ImportFixtures.portableLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Epic 12B end to end on Room 3 (bundled SQLite): the dataset importer, the telemetry importer's dedupe across stored
 * rows, the exporter ignoring imported rows, the thesis summary reading them back, and the untouched schema.
 */
class ImportDataDaoTest {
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

    private fun cases() = CaseRepository(database.caseDao(), database.laneDao(), executor)

    @Test
    fun casesImportIntoRoomAsImportedAndReloadToACompilingSpec() = runTest {
        val cases = cases()
        val importer = CaseJsonImporter(CaseFixtures.engine, cases, Dispatchers.Default)
        val report = importer.import(portableLine(CaseFixtures.loadSpec("longest-run")) + "\n" + portableLine(CaseFixtures.loadSpec("merge-intervals")))

        assertEquals(2, report.accepted, report.lines.toString())
        val stored = cases.getAll().getOrThrow()
        assertEquals(listOf("imp-longest-run", "imp-merge-intervals"), stored.map { it.id })
        assertTrue(stored.all { it.source == CaseSource.IMPORTED && it.corpusVersion == 0 })
        val lanes = cases.getLanes("imp-merge-intervals").getOrThrow()
        assertEquals(7, lanes.size)
        assertTrue(lanes.all { it.origin == LaneInfo.ORIGIN_IMPORTED && it.truthCorrect != null }, "truth is kept for the thesis")
        assertIs<CompileOutcome.Success>(CaseFixtures.engine.compile(cases.loadSpec("imp-merge-intervals").getOrThrow()!!))
        assertEquals(0, database.caseDao().countBundled(5), "imported cases never count as bundled")
    }

    @Test
    fun telemetryDedupesAgainstRoomAndImportedRowsAreNeverExportedButFeedTheSummary() = runTest {
        val dao = database.telemetryEventDao()
        val repository = TelemetryRepository(dao, executor)
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        val importer = TelemetryImporter(dao, Dispatchers.Default)
        // This desktop's own row: participant "me", local seq 1.
        assertEquals(1L, dao.insert(TelemetryEventEntity(type = TelemetryEvents.CONSENT_CHANGED, at = 1, participant = "me", payloadJson = """{"optIn":true}""")))

        val export = listOf(
            envelopeLine(1, "me", TelemetryEvents.CONSENT_CHANGED, platform = "desktop-jvm") { put("optIn", true) },
            envelopeLine(1, "alice", TelemetryEvents.REDUCE_COMPLETED, case = "longest-run") {
                put("fromElements", 9)
                put("toElements", 2)
                put("evaluations", 31)
                put("minimal", true)
            },
            envelopeLine(2, "alice", TelemetryEvents.SESSION_CONCLUDED, session = "s1", case = "longest-run") { put("outcome", "WITNESS") },
        ).joinToString("\n")
        val first = importer.import(listOf(ImportFileInput("alice.jsonl", export)))
        assertEquals(TelemetryImportFileResult("alice.jsonl", 2, 1, 0), first.files.single())
        val again = importer.import(listOf(ImportFileInput("alice-again.jsonl", export)))
        assertEquals(TelemetryImportFileResult("alice-again.jsonl", 0, 3, 0), again.files.single(), "dedupe reads the stored origin seq back from Room")

        val raw = dao.allOrdered().filter { it.importedFrom != null }
        assertEquals(2, raw.size)
        assertTrue(raw.all { it.exported && it.importedFrom!!.contains(ImportOriginCodec.SEPARATOR) })
        val records = repository.allOrdered().getOrThrow().filter { it.isImported }
        assertEquals(listOf("alice.jsonl", "alice.jsonl"), records.map { it.importedFrom })
        assertEquals(listOf(1L, 2L), records.map { it.originSeq })
        assertEquals(listOf("android", "android"), records.map { it.originPlatform })
        assertEquals(2, repository.observeImportedCount().first())
        assertEquals(1, repository.observePendingCount().first(), "only the own row is pending")

        val exported = TelemetryExporter(dao, settings, "1.0.0", "desktop-jvm").build(onlyPending = false)
        assertEquals(1, exported.count, "imported rows are never exported again")
        assertEquals("me", TelemetryJson.decode(exported.text.trim()).participant)

        val bundle = ThesisSummary(repository, cases(), "desktop-jvm", Dispatchers.Default).build()
        assertEquals(1, bundle.ownEvents)
        assertEquals(2, bundle.importedEvents)
        assertEquals("participant,platform,case,claim,family,outcome,probesTotal,probesValid,elapsedMs,efficiency,witnessElements,minimalElements\nalice,android,longest-run,,,WITNESS,0,0,,,,\n", bundle.files[ThesisSummary.SESSIONS])
        assertEquals("case,fromElements,toElements,evaluations,minimal\nlongest-run,9,2,31,true\n", bundle.files[ThesisSummary.REDUCTION])
    }

    /** Room `version` 1 and the `telemetry_events` columns are exactly what existing desktop databases have. */
    @Test
    fun theRoomSchemaIsUntouched() {
        val schema = Json.parseToJsonElement(File("schemas/dev.counterproof.app.data.source.local.AppDatabase/1.json").readText()).jsonObject
        val db = schema["database"]!!.jsonObject
        assertEquals(1, db["version"]!!.jsonPrimitive.int)
        assertEquals("90589dba5327553405c63ff93ff98cc7", db["identityHash"]!!.jsonPrimitive.content)
        val telemetry = db["entities"]!!.jsonArray.map { it.jsonObject }.single { it["tableName"]!!.jsonPrimitive.content == "telemetry_events" }
        assertEquals(
            listOf("seq", "type", "at", "participant", "sessionId", "caseId", "payloadJson", "exported", "importedFrom"),
            telemetry["fields"]!!.jsonArray.map { it.jsonObject["columnName"]!!.jsonPrimitive.content },
        )
    }
}
