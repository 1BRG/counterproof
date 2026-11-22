package dev.counterproof.app.data

import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.telemetry.TelemetryEnvelope
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryExporter
import dev.counterproof.app.data.telemetry.TelemetryJson
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.data.telemetry.TelemetryTime
import dev.counterproof.app.data.telemetry.putProbe
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.fixtures.TelemetryHarness
import dev.counterproof.app.fixtures.TelemetryHarness.Companion.T0
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Telemetry's envelope, UTC formatting, the strict opt-in gate, consent changes and the JSONL exporter (Section 5.4). */
class TelemetryJsonlTest {
    private fun TestScope.harness(): TelemetryHarness {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        return TelemetryHarness(settings, backgroundScope)
    }

    @Test
    fun `timestamps are ISO-8601 UTC and file stamps yyyyMMdd-HHmm`() {
        assertEquals("2026-11-28T14:03:11Z", TelemetryTime.isoUtc(T0))
        assertEquals("2026-11-28T14:03:11Z", TelemetryTime.isoUtc(T0 + 999), "milliseconds are truncated")
        assertEquals("20261128-1403", TelemetryTime.fileStamp(T0))
        assertEquals("1970-01-01T00:00:00Z", TelemetryTime.isoUtc(0))
        assertEquals("2024-02-29T23:59:59Z", TelemetryTime.isoUtc(1_709_251_199_000L), "a leap day")
        assertEquals("1969-12-31T23:59:59Z", TelemetryTime.isoUtc(-1_000L), "before the epoch")
        assertEquals("2000-03-01T00:00:00Z", TelemetryTime.isoUtc(951_868_800_000L))
    }

    @Test
    fun `an envelope encodes as the documented line and decodes back`() {
        val envelope = TelemetryEnvelope(
            seq = 57,
            ts = TelemetryTime.isoUtc(T0),
            participant = "3f6c1e0a",
            platform = "android",
            app = "1.0.0",
            vm = Kite.VM_VERSION,
            session = "b1d2",
            case = "longest-run",
            type = TelemetryEvents.PROBE_COMMITTED,
            data = buildJsonObject {
                put("ordinal", 3)
                putProbe("probe", Probe(ProbeValue.IntArrV(listOf(3, 9, 9))))
                put("viaBrush", null as String?)
            },
        )
        val line = TelemetryJson.encode(envelope)
        assertEquals(
            """{"v":1,"seq":57,"ts":"2026-11-28T14:03:11Z","participant":"3f6c1e0a","platform":"android","app":"1.0.0","vm":1,""" +
                """"session":"b1d2","case":"longest-run","type":"probe.committed","data":{"ordinal":3,"probe":{"values":[{"type":"ints","values":[3,9,9]}]},"viaBrush":null}}""",
            line,
        )
        assertEquals(envelope, TelemetryJson.decode(line))

        val bare = TelemetryJson.encode(envelope.copy(session = null, case = null))
        assertFalse("\"session\"" in bare || "\"case\"" in bare, "absent session and case are left out: $bare")
        assertEquals(envelope.copy(session = null, case = null), TelemetryJson.decode(bare))
        assertEquals(20, TelemetryEvents.ALL.toSet().size, "the twenty documented event types")
    }

    @Test
    fun `nothing is recorded unless the person opted in with a participant id`() = runTest {
        val h = harness()
        repeat(5) { h.logger.log(TelemetryEvents.PROBE_COMMITTED) { put("ordinal", it) } }
        h.logger.flush()
        assertTrue(h.dao.rows.value.isEmpty(), "opted out by default")
        assertFalse(h.logger.isRecording)

        // An opt-in flag without a participant id (never through setOptIn) still records nothing.
        h.settings.update { it.copy(telemetryOptIn = true, participantId = "") }
        h.logger.log(TelemetryEvents.CASE_OPENED)
        h.logger.flush()
        assertTrue(h.dao.rows.value.isEmpty())

        TelemetryLogger.NoOp.log(TelemetryEvents.CASE_OPENED)
        TelemetryLogger.NoOp.flush()
        assertNull(TelemetryLogger.NoOp.setOptIn(true))
    }

    @Test
    fun `opting in creates the participant once, keeps it across toggles and logs every consent change`() = runTest {
        val h = harness()

        val on = h.logger.setOptIn(true)!!
        assertTrue(on.telemetryOptIn && on.consentAsked)
        val participant = on.participantId
        assertTrue(participant.isNotBlank())
        h.logger.setOptIn(true) // no change, no event
        h.logger.log(TelemetryEvents.CASE_OPENED, caseId = "longest-run") { put("claim", "REFUTE") }

        val off = h.logger.setOptIn(false)!!
        assertFalse(off.telemetryOptIn)
        assertEquals(participant, off.participantId, "the id survives an opt-out")
        h.logger.log(TelemetryEvents.CASE_OPENED, caseId = "longest-run") // dropped: opted out
        h.logger.setOptIn(false) // no change, no event

        val again = h.logger.setOptIn(true)!!
        assertEquals(participant, again.participantId, "re-opting in keeps the same participant")
        h.logger.flush()

        assertEquals(
            listOf(TelemetryEvents.CONSENT_CHANGED, TelemetryEvents.CASE_OPENED, TelemetryEvents.CONSENT_CHANGED, TelemetryEvents.CONSENT_CHANGED),
            h.dao.types,
        )
        assertEquals(listOf(true, false, true), h.dao.payloads(TelemetryEvents.CONSENT_CHANGED).map { it.getValue("optIn").jsonPrimitive.boolean })
        assertTrue(h.dao.rows.value.all { it.participant == participant })
        assertEquals(T0, h.dao.rows.value.first().at)
    }

    @Test
    fun `declining marks the consent asked and never records, even an opt-out`() = runTest {
        val h = harness()
        val declined = h.logger.declineConsent()!!
        assertTrue(declined.consentAsked)
        assertFalse(declined.telemetryOptIn)
        assertEquals("", declined.participantId)
        h.logger.setOptIn(false)
        h.logger.log(TelemetryEvents.CASE_OPENED)
        h.logger.flush()
        assertTrue(h.dao.rows.value.isEmpty())
    }

    @Test
    fun `a failing insert is logged and the single writer keeps going`() = runTest {
        val h = harness()
        h.optInFresh()
        h.dao.failingInserts = 1
        h.logger.log(TelemetryEvents.CASE_OPENED, caseId = "a")
        h.logger.log(TelemetryEvents.CASE_OPENED, caseId = "b")
        h.logger.flush()
        assertEquals(listOf("b"), h.dao.rows.value.map { it.caseId })
    }

    @Test
    fun `export pending and export all build one envelope per own row and mark only on request`() = runTest {
        val h = harness()
        h.logger.setOptIn(true)
        h.logger.log(TelemetryEvents.CASE_OPENED, sessionId = null, caseId = "longest-run") { put("claim", "REFUTE") }
        h.logger.log(TelemetryEvents.PROBE_COMMITTED, sessionId = "s1", caseId = "longest-run") { put("ordinal", 1) }
        h.logger.flush()
        // A row brought in by the desktop importer is never exported again.
        h.dao.insert(TelemetryEventEntity(type = TelemetryEvents.CASE_OPENED, at = 1, participant = "someone-else", payloadJson = "{}", exported = true, importedFrom = "other.jsonl"))
        val exporter = h.exporter(platform = "android", appVersion = "1.2.3")
        val participant = h.settings.current().participantId

        val pending = exporter.build(onlyPending = true)
        assertEquals(3, pending.count)
        assertEquals(3L, pending.maxSeq)
        assertEquals("counterproof-3f6c1e0a-20261128-1403.jsonl", pending.fileName)
        val lines = pending.text.trimEnd('\n').split('\n')
        assertEquals(3, lines.size)
        val envelopes = lines.map(TelemetryJson::decode)
        assertEquals(listOf(1L, 2L, 3L), envelopes.map { it.seq })
        assertEquals(listOf(TelemetryEvents.CONSENT_CHANGED, TelemetryEvents.CASE_OPENED, TelemetryEvents.PROBE_COMMITTED), envelopes.map { it.type })
        assertTrue(envelopes.all { it.v == 1 && it.platform == "android" && it.app == "1.2.3" && it.vm == Kite.VM_VERSION && it.participant == participant })
        assertTrue(envelopes.all { it.ts == "2026-11-28T14:03:11Z" })
        assertEquals("s1", envelopes[2].session)
        assertEquals("longest-run", envelopes[2].case)
        assertEquals(JsonPrimitive(1), envelopes[2].data["ordinal"])

        // Building marks nothing; markExported (after a save) does.
        assertEquals(3, exporter.build(onlyPending = true).count)
        exporter.markExported(pending.maxSeq)
        assertTrue(exporter.build(onlyPending = true).isEmpty)
        assertTrue(h.dao.rows.value.single { it.importedFrom != null }.exported, "imported rows are untouched")

        h.logger.log(TelemetryEvents.REVEAL_USED) { put("gateIndex", 0) }
        h.logger.flush()
        assertEquals(listOf(5L), exporter.build(onlyPending = true).text.trimEnd('\n').split('\n').map { TelemetryJson.decode(it).seq })
        val all = exporter.build(onlyPending = false)
        assertEquals(4, all.count, "every own row, exported or not, never the imported one")
        assertFalse("someone-else" in all.text)
        assertEquals(5L, all.maxSeq)
    }

    @Test
    fun `file names use the first 8 of the participant, with a fallback`() {
        assertEquals("counterproof-3f6c1e0a-20261128-1403.jsonl", TelemetryExporter.fileName("3f6c1e0a-1b2c-4d5e", T0))
        assertEquals("counterproof-anonymous-20261128-1403.jsonl", TelemetryExporter.fileName("", T0))
        assertEquals("counterproof-ab-20261128-1403.jsonl", TelemetryExporter.fileName("a/b", T0), "only letters and digits")
        assertEquals(JsonObject(emptyMap()), TelemetryExporter.payloadOf("not json"))
    }

    @Test
    fun `exports never carry an API key or anything from the settings but the participant`() = runTest {
        val h = harness()
        val key = "sk-ant-api03-SECRET-KEY-0123456789"
        h.settings.update { it.copy(ai = AiSettings(provider = AiProviderKind.ANTHROPIC, keys = mapOf(AiProviderKind.ANTHROPIC to key))) }
        h.logger.setOptIn(true)
        h.logger.log(TelemetryEvents.CASE_OPENED, caseId = "longest-run") { put("claim", "REFUTE") }
        h.logger.flush()

        val text = h.exporter().build(onlyPending = false).text
        assertFalse(key in text)
        assertFalse("anthropic" in text, "the AI settings never reach telemetry")
        assertTrue(h.settings.current().participantId in text)
    }
}
