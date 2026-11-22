package dev.counterproof.app.data

import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.telemetry.ImportFileInput
import dev.counterproof.app.data.telemetry.ImportOrigin
import dev.counterproof.app.data.telemetry.ImportOriginCodec
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryImportFileResult
import dev.counterproof.app.data.telemetry.TelemetryImporter
import dev.counterproof.app.data.telemetry.TelemetryTime
import dev.counterproof.app.fixtures.ImportFixtures.envelopeLine
import dev.counterproof.app.fixtures.TelemetryHarness
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The desktop multi-device telemetry importer (blueprint Section 5.4) over the in-memory telemetry DAO. */
class TelemetryImporterTest {
    private class Env(val h: TelemetryHarness, val importer: TelemetryImporter)

    private suspend fun TestScope.env(optIn: Boolean = true): Env {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val h = TelemetryHarness(settings, backgroundScope)
        if (optIn) h.optInFresh()
        return Env(h, TelemetryImporter(h.dao, StandardTestDispatcher(testScheduler), h.logger))
    }

    private val a1 = envelopeLine(1, "alice", TelemetryEvents.CASE_OPENED, case = "longest-run") {
        put("claim", "REFUTE")
        put("family", "duplicates")
    }
    private val a2 = envelopeLine(2, "alice", TelemetryEvents.PROBE_COMMITTED, ts = "2026-11-28T14:03:12.250Z", session = "s1", case = "longest-run") { put("ordinal", 1) }
    private val b1 = envelopeLine(1, "bob", TelemetryEvents.CASE_OPENED, platform = "desktop-jvm", case = "coins-greedy")

    @Test
    fun `one file is stored as imported, exported, with its source seq and platform`() = runTest {
        val e = env(optIn = false)
        val report = e.importer.import(listOf(ImportFileInput("C:\\exports\\alice.jsonl", "$a1\n\n$a2\n")))

        assertEquals(listOf(TelemetryImportFileResult("alice.jsonl", 2, 0, 0)), report.files)
        assertEquals(2, report.accepted)
        val rows = e.h.dao.allOrdered()
        assertEquals(listOf(TelemetryEvents.CASE_OPENED, TelemetryEvents.PROBE_COMMITTED), rows.map { it.type })
        assertTrue(rows.all { it.exported })
        val second = rows[1].toModel()
        assertEquals("alice.jsonl", second.importedFrom, "the screen sees the clean file name")
        assertEquals(2L, second.originSeq)
        assertEquals("android", second.originPlatform)
        assertEquals(TelemetryHarness.T0 + 1_250, second.at)
        assertEquals("s1", second.sessionId)
        assertEquals("longest-run", second.caseId)
        assertEquals("""{"ordinal":1}""", second.payloadJson, "the payload is stored exactly as exported")
        assertTrue(e.h.dao.pending(100).isEmpty(), "imported rows are never pending")
        assertTrue(e.h.exporter().build(onlyPending = false).isEmpty, "imported rows are never exported again")
    }

    @Test
    fun `malformed lines and other versions are rejected per file with reasons`() = runTest {
        val e = env(optIn = false)
        val bad = listOf(
            "{not json",
            a1.replace("\"v\":1", "\"v\":2"),
            envelopeLine(3, " ", TelemetryEvents.CASE_OPENED),
            envelopeLine(0, "alice", TelemetryEvents.CASE_OPENED),
            envelopeLine(4, "alice", ""),
            envelopeLine(5, "alice", TelemetryEvents.CASE_OPENED, ts = "28/11/2026"),
            """{"v":1,"seq":6,"participant":"alice"}""",
        ).joinToString("\n")
        val report = e.importer.import(listOf(ImportFileInput("bad.jsonl", bad), ImportFileInput("bob.jsonl", b1)))

        assertEquals(TelemetryImportFileResult("bob.jsonl", 1, 0, 0), report.files[1])
        val badFile = report.files[0]
        assertEquals(0, badFile.accepted)
        assertEquals(7, badFile.rejected)
        assertEquals(
            listOf(
                "line 1: ${TelemetryImporter.NOT_AN_ENVELOPE}",
                "line 2: unsupported version 2",
                "line 3: no participant",
                "line 4: seq must be positive",
                "line 5: no type",
            ),
            badFile.firstReasons,
            "at most ${TelemetryImporter.MAX_REASONS} reasons",
        )
        assertEquals(1, report.accepted)
        assertEquals(7, report.rejected)
        assertEquals(1, e.h.dao.allOrdered().size)
    }

    @Test
    fun `duplicates on participant and seq are skipped within a batch, across imports and against own rows`() = runTest {
        val e = env(optIn = false)
        // An own row: alice's local seq 1 is seq 1 of an export from this very device.
        assertEquals(1L, e.h.dao.insert(TelemetryEventEntity(type = TelemetryEvents.CONSENT_CHANGED, at = 1, participant = "alice", payloadJson = "{}")))
        val first = e.importer.import(
            listOf(
                ImportFileInput("alice.jsonl", "$a1\n$a2"),
                ImportFileInput("alice-copy.jsonl", "$a2\n$b1"),
            ),
        )
        assertEquals(listOf(TelemetryImportFileResult("alice.jsonl", 1, 1, 0), TelemetryImportFileResult("alice-copy.jsonl", 1, 1, 0)), first.files)
        assertEquals(2, first.accepted)
        assertEquals(2, first.duplicates)
        assertEquals(0, first.rejected)

        val again = e.importer.import(listOf(ImportFileInput("alice.jsonl", "$a1\n$a2\n$b1")))
        assertEquals(TelemetryImportFileResult("alice.jsonl", 0, 3, 0), again.files.single(), "a repeated import adds nothing")
        val imported = e.h.dao.allOrdered().filter { it.importedFrom != null }.map { it.toModel() }
        assertEquals(listOf("alice" to 2L, "bob" to 1L), imported.map { it.participant to it.originSeq })
        assertEquals(listOf("alice.jsonl", "alice-copy.jsonl"), imported.map { it.importedFrom })
    }

    @Test
    fun `each import logs one import completed with telemetry counts`() = runTest {
        val e = env()
        e.importer.import(listOf(ImportFileInput("a.jsonl", "$a1\n$a1\n{x")))
        e.h.logger.flush()

        val logged = e.h.dao.rowsOf(TelemetryEvents.IMPORT_COMPLETED).single()
        assertNull(logged.importedFrom, "the event is this device's own row")
        val payload = e.h.dao.payloads(TelemetryEvents.IMPORT_COMPLETED).single()
        assertEquals("telemetry", payload["kind"]!!.jsonPrimitive.content)
        assertEquals(1, payload["accepted"]!!.jsonPrimitive.int)
        assertEquals(1, payload["rejected"]!!.jsonPrimitive.int)
        assertEquals(1, payload["duplicates"]!!.jsonPrimitive.int)
    }

    @Test
    fun `ISO-8601 UTC timestamps parse back to the exported millis`() {
        // 951_782_400_000 is 2000-02-29 (a leap day); -86_400_000 is 1969-12-31.
        for (millis in listOf(0L, TelemetryHarness.T0, 951_782_400_000L, -86_400_000L, 4_102_444_799_000L)) {
            assertEquals(millis, TelemetryTime.parseIsoUtc(TelemetryTime.isoUtc(millis)))
        }
        assertEquals(TelemetryHarness.T0 + 5, TelemetryTime.parseIsoUtc("2026-11-28T14:03:11.005Z"))
        assertEquals(TelemetryHarness.T0 + 123, TelemetryTime.parseIsoUtc("2026-11-28T14:03:11.123456Z"))
        assertEquals(TelemetryHarness.T0, TelemetryTime.parseIsoUtc("2026-11-28T14:03:11+00:00"))
        for (bad in listOf("2026-11-28T14:03:11", "2026-11-28T14:03:11+01:00", "2026-02-29T00:00:00Z", "2026-13-01T00:00:00Z", "2026-11-28T24:00:00Z", "", "now")) {
            assertNull(TelemetryTime.parseIsoUtc(bad), bad)
        }
    }

    @Test
    fun `the origin codec round-trips and reads legacy file names`() {
        val origin = ImportOrigin("alice.jsonl", 42, "android")
        val encoded = ImportOriginCodec.encode(origin)
        assertEquals(origin, ImportOriginCodec.decode(encoded))
        assertEquals(ImportOrigin("old.jsonl"), ImportOriginCodec.decode("old.jsonl"))
        assertNull(ImportOriginCodec.decode(null))
        assertEquals(ImportOrigin("a.jsonl", 7, null), ImportOriginCodec.decode(ImportOriginCodec.encode(ImportOrigin("dir/a.jsonl", 7, null))))
        assertEquals(ImportOriginCodec.UNNAMED, ImportOriginCodec.cleanFileName("  "))
    }
}
