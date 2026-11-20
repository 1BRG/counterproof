package dev.counterproof.app.tools

import dev.counterproof.app.engine.bots.BotRoster
import dev.counterproof.app.engine.casefile.ClaimKind
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * The calibration is a regression test for the proximity engine (blueprint Section 6.1): on every `jvmTest` run the
 * four probers play the 32 bundled Refute, Stress and Lineage cases with [BotCalibrationReport.FAST_SEEDS] seeds, and
 * Gradient must break at least 80% of the Refute cases with an authored target. With
 * `COUNTERPROOF_RUN_CALIBRATION` set, [fullCalibration] plays the full 20 seeds and prints the table and JSON.
 */
class BotCalibrationReportTest {
    @Test
    fun fullCalibration() = runTest(timeout = 60.minutes) {
        if (System.getenv(BotCalibrationReport.RUN_ENV).isNullOrBlank()) return@runTest
        val report = BotCalibrationReport.run(BotCalibrationReport.cases(), BotCalibrationReport.FULL_SEEDS)
        println(report.table())
        println(report.jsonText())
        assertTrue(report.gradientRefuteRate >= BotCalibrationReport.GRADIENT_REFUTE_BAR, report.table())
        for (r in report.probers.values + report.cases.values) assertTrue(r.rating in 0.0..4000.0 && r.volatility in 0.0..1.0, "$r")
        assertTrue(report.probers.getValue("gradient").rating > report.probers.getValue("scatter").rating, report.table())
    }

    @Test
    fun gradientBreaksMostAuthoredRefuteCasesAndRatingsAreSane() = runTest(timeout = 10.minutes) {
        val cases = BotCalibrationReport.cases()
        assertEquals(32, cases.size, "22 Refute + 6 Stress + 4 Lineage")
        val report = BotCalibrationReport.run(cases, BotCalibrationReport.FAST_SEEDS)
        val table = report.table()
        println(table)

        // The regression bar: >= 80% of the authored-target Refute cases (18 of 22).
        assertEquals(22, report.authoredRefute.size)
        assertTrue(report.gradientRefuteRate >= BotCalibrationReport.GRADIENT_REFUTE_BAR, "Gradient fell below 80%: missed ${report.gradientMissed}\n$table")

        // Every session honoured its budget; ratings are finite and ordered.
        val roster = BotRoster.default()
        assertEquals(4 * 32 * BotCalibrationReport.FAST_SEEDS, report.bouts.size)
        for (b in report.bouts) assertTrue(b.probesUsed in 1..roster.first { it.id == b.prober }.maxProbes, "$b")
        for (r in report.probers.values + report.cases.values) {
            assertTrue(r.rating.isFinite() && r.deviation.isFinite() && r.volatility.isFinite(), "$r")
            assertTrue(r.rating in 0.0..4000.0 && r.volatility in 0.0..1.0, "calibration diverged: $r")
        }
        assertEquals(roster.map { it.id }, report.probers.keys.toList())
        assertTrue(report.probers.getValue("gradient").rating > report.probers.getValue("scatter").rating, table)

        // Formatting: a row per case, the summary, and JSON that parses with every prober and case.
        assertTrue(cases.all { c -> table.lines().any { it.startsWith(c.id) } }, table)
        assertTrue(table.contains("gradient breaks"), table)
        val json = Json.parseToJsonElement(report.jsonText()).jsonObject
        assertEquals(roster.map { it.id }.toSet(), json.getValue("probers").jsonObject.keys)
        assertEquals(cases.map { it.id }.toSet(), json.getValue("cases").jsonObject.keys)
        assertTrue(report.bouts.none { it.claim == ClaimKind.ARBITRATE })
    }
}
