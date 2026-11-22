package dev.counterproof.app.data

import dev.counterproof.app.data.corpus.CaseImportReport
import dev.counterproof.app.data.corpus.CaseJsonImporter
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.tunnel.SizeSweep
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.ImportFixtures.portableLine
import dev.counterproof.app.fixtures.TelemetryHarness
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** The desktop dataset importer over the real corpus and the real engine (blueprint Section 5.3). */
class CaseJsonImporterTest {
    private class Env(val cases: CaseRepository, val importer: CaseJsonImporter, val h: TelemetryHarness)

    private suspend fun TestScope.env(): Env {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val h = TelemetryHarness(settings, backgroundScope)
        h.optInFresh()
        val cases = FakeBenchDatabase().caseRepository(StandardTestDispatcher(testScheduler))
        val importer = CaseJsonImporter(CaseFixtures.engine, cases, StandardTestDispatcher(testScheduler), h.logger, clock = { 77L })
        return Env(cases, importer, h)
    }

    private fun ints(vararg v: Int) = Probe(listOf(ProbeValue.IntArrV(v.toList())))

    private fun CaseImportReport.reason(line: Int): String = lines.single { it.lineNumber == line }.reason.orEmpty()

    @Test
    fun `refute, arbitrate, stress and lineage lines import with the imp prefix and compile`() = runTest(timeout = 5.minutes) {
        val e = env()
        val ids = listOf("longest-run", "merge-intervals", "quicksort-first-pivot", "lineage-max-subarray")
        val specs = ids.map { CaseFixtures.loadSpec(it) }
        val content = specs.joinToString("\n\n") { portableLine(it) } + "\n"

        val report = e.importer.import(content)

        assertEquals(4, report.accepted, report.lines.toString())
        assertEquals(0, report.rejected)
        assertEquals(listOf(1, 3, 5, 7), report.lines.map { it.lineNumber }, "blank lines are skipped but keep their numbers")
        assertEquals(ids.map { "imp-$it" }, report.lines.map { it.caseId })
        val stored = e.cases.getAll().getOrThrow()
        assertEquals(listOf(0, 1, 2, 3), stored.map { it.sortOrder })
        for ((id, claim) in ids.zip(listOf(ClaimKind.REFUTE, ClaimKind.ARBITRATE, ClaimKind.STRESS, ClaimKind.LINEAGE))) {
            val case = assertNotNull(e.cases.getCase("imp-$id").getOrThrow())
            assertEquals(CaseSource.IMPORTED, case.source)
            assertEquals(0, case.corpusVersion)
            assertEquals(77L, case.createdAt)
            assertEquals(claim, case.claim)
            assertTrue(e.cases.getLanes("imp-$id").getOrThrow().all { it.origin == LaneInfo.ORIGIN_IMPORTED })
            val spec = assertNotNull(e.cases.loadSpec("imp-$id").getOrThrow())
            assertIs<CompileOutcome.Success>(CaseFixtures.engine.compile(spec), id)
        }
    }

    @Test
    fun `malformed lines, lane-count problems and compile errors are rejected with reasons`() = runTest {
        val e = env()
        val run = CaseFixtures.loadSpec("longest-run")
        val merge = CaseFixtures.loadSpec("merge-intervals")
        val content = listOf(
            "{not json",
            """{"manifest":{"id":"x"}}""",
            portableLine(merge, sources = { it + it.first() }) { m -> m.copy(lanes = m.lanes + m.lanes.first()) },
            portableLine(run, sources = { it.take(1) }),
            portableLine(run, sources = { listOf("fun solve(a: IntArray): Int { return }", it[1]) }),
        ).joinToString("\n")

        val report = e.importer.import(content)

        assertEquals(0, report.accepted)
        assertEquals(5, report.rejected)
        assertTrue(report.reason(1).startsWith("not a portable case"), report.reason(1))
        assertTrue(report.reason(2).startsWith("not a portable case"), report.reason(2))
        assertEquals("8 lanes; at most ${CaseCompiler.MAX_LANES}", report.reason(3))
        assertEquals("1 lane sources for 2 manifest lanes", report.reason(4))
        assertTrue(report.reason(5).startsWith("does not compile: lane_0.kite"), report.reason(5))
        assertEquals("imp-longest-run", report.lines.last().caseId)
        assertTrue(e.cases.getAll().getOrThrow().isEmpty(), "nothing rejected is stored")
    }

    @Test
    fun `every stated witness must pass the contract and split`() = runTest(timeout = 5.minutes) {
        val e = env()
        val run = CaseFixtures.loadSpec("longest-run")
        val stress = CaseFixtures.loadSpec("quicksort-first-pivot")
        val recipe = stress.manifest.referenceRecipe!!
        val smaller = SizeSweep.defaultSizes(CaseFixtures.compile(stress)).filter { it < recipe.size }.max()
        val lineage = CaseFixtures.loadSpec("lineage-max-subarray")
        val content = listOf(
            portableLine(run) { it.copy(referenceWitness = ints(1, 2)) },
            portableLine(run) { it.copy(rawWitness = ints()) },
            portableLine(stress) { it.copy(referenceRecipe = recipe.copy(size = smaller)) },
            portableLine(lineage) { it.copy(pairWitnesses = it.pairWitnesses.reversed()) },
            portableLine(lineage) { it.copy(pairWitnesses = it.pairWitnesses.take(1)) },
            portableLine(run) { it.copy(pairWitnesses = listOf(ints(0, 0))) },
        ).joinToString("\n")

        val report = e.importer.import(content)

        assertEquals(0, report.accepted, report.lines.toString())
        assertEquals("referenceWitness does not split the lanes", report.reason(1))
        assertTrue(report.reason(2).startsWith("rawWitness is out of contract"), report.reason(2))
        assertEquals("referenceRecipe does not split the lanes", report.reason(3))
        assertEquals("pairWitnesses[1] does not separate revisions 2 and 3", report.reason(4))
        assertEquals("1 pairWitnesses for 2 adjacent revision pairs", report.reason(5))
        assertEquals("pairWitnesses are for Lineage cases only", report.reason(6))
    }

    @Test
    fun `ids are normalised once and never replace another source or repeat in a file`() = runTest {
        val e = env()
        val run = CaseFixtures.loadSpec("longest-run")
        e.cases.install(CaseSpec(run.manifest.copy(id = "imp-bundled"), run.contractSource, run.laneSources), CaseSource.BUNDLED, 5, 0, 0).getOrThrow()
        val content = listOf(
            portableLine(run) { it.copy(id = "imp-already") },
            portableLine(run) { it.copy(id = "bundled") },
            portableLine(run) { it.copy(id = "has space") },
            portableLine(run) { it.copy(id = "  ") },
            portableLine(run) { it.copy(id = "already") },
        ).joinToString("\n")

        val report = e.importer.import(content)

        assertEquals("imp-already", report.lines[0].caseId, "no imp-imp- double prefix")
        assertTrue(report.lines[0].accepted)
        assertEquals("imp-bundled is a bundled case and is never replaced", report.reason(2))
        assertEquals("invalid case id 'has space'", report.reason(3))
        assertEquals("invalid case id ''", report.reason(4))
        assertEquals("duplicate case id imp-already (line 1)", report.reason(5))
        assertEquals(CaseSource.BUNDLED, e.cases.getCase("imp-bundled").getOrThrow()!!.source)

        // A second import of the same dataset replaces the imported case in place.
        val again = e.importer.import(portableLine(run) { it.copy(id = "already", title = "Renamed") })
        assertEquals(1, again.accepted)
        val case = e.cases.getCase("imp-already").getOrThrow()!!
        assertEquals("Renamed", case.title)
        assertEquals(1, case.sortOrder, "keeps its place after the bundled case")
    }

    @Test
    fun `each dataset logs one import completed with counts and never a source`() = runTest {
        val e = env()
        val run = CaseFixtures.loadSpec("longest-run")
        e.importer.import(portableLine(run) + "\n{broken")
        e.h.logger.flush()

        assertEquals(listOf(TelemetryEvents.IMPORT_COMPLETED), e.h.dao.types)
        val payload = e.h.dao.payloads(TelemetryEvents.IMPORT_COMPLETED).single()
        assertEquals("cases", payload["kind"]!!.jsonPrimitive.content)
        assertEquals(1, payload["accepted"]!!.jsonPrimitive.int)
        assertEquals(1, payload["rejected"]!!.jsonPrimitive.int)
        assertEquals(setOf("kind", "accepted", "rejected"), payload.keys)
        assertFalse(e.h.dao.rows.value.single().payloadJson.contains("fun "), "no source in telemetry")
    }

    @Test
    fun `normalizedId keeps one prefix and rejects unusable ids`() {
        assertEquals("imp-a.b_c-1", CaseJsonImporter.normalizedId(" a.b_c-1 "))
        assertEquals("imp-x", CaseJsonImporter.normalizedId("imp-x"))
        assertEquals(null, CaseJsonImporter.normalizedId("imp-"))
        assertEquals(null, CaseJsonImporter.normalizedId("a/b"))
        assertEquals(null, CaseJsonImporter.normalizedId("x".repeat(61)))
        assertEquals("imp-" + "x".repeat(60), CaseJsonImporter.normalizedId("x".repeat(60)))
    }

    /**
     * Audit of Epic 12: the byte order mark the importer strips was an empty string, so a dataset saved as "UTF-8 with
     * BOM" (Windows editors) lost its first case as "not a portable case".
     */
    @Test
    fun `a dataset with a UTF-8 byte order mark and CRLF line ends imports every line`() = runTest(timeout = 2.minutes) {
        val e = env()
        val run = CaseFixtures.loadSpec("longest-run")
        val content = "\uFEFF" + portableLine(run) + "\r\n" + portableLine(run) { it.copy(id = "second") } + "\r\n"

        val report = e.importer.import(content)

        assertEquals(listOf(true, true), report.lines.map { it.accepted }, report.lines.toString())
        assertEquals(listOf("imp-longest-run", "imp-second"), report.lines.map { it.caseId })
    }
}
