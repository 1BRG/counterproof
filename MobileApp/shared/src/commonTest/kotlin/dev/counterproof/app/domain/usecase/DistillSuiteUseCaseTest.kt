package dev.counterproof.app.domain.usecase

import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv.Companion.MERGE
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv.Companion.awaitClass
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.engine.distill.Obligation
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** [DistillSuiteUseCase] on the real engine: an Arbitrate case with an open clause and struck lanes, and a Refute case. */
class DistillSuiteUseCaseTest {
    /** Every obligation some candidate covers is covered by a chosen test. */
    private fun DistillSuiteResult.assertCovers() {
        val set = distilled.set
        for (o in matrix.obligations.indices) {
            if (!matrix.coverable(o)) continue
            assertTrue(set.tests.any { matrix.covers(it, o) }, "obligation ${matrix.obligations[o]} is not covered by ${set.tests}")
        }
    }

    /** A plausible `kotlin.test` file: one class, balanced braces, an `@Test` per chosen test. */
    private fun assertKotlinTest(source: String, title: String, tests: Int) {
        assertTrue(source.startsWith("// Distilled by Counterproof"), source)
        assertTrue("import kotlin.test.Test" in source, source)
        assertTrue("class ${KotlinTestEmitter.className(title)} {" in source, source)
        assertEquals(source.count { it == '{' }, source.count { it == '}' }, "balanced braces")
        assertEquals(tests, Regex("@Test").findAll(source).count())
    }

    @Test
    fun `an arbitration distills kill tests for struck lanes and keeps its open clause`() = runTest(timeout = 3.minutes) {
        val e = ArbitrateTestEnv(this)
        e.install(MERGE)
        val session = e.open(MERGE)
        val clause = session.awaitClass { open -> open.firstOrNull { it.partition.signature == "0,1,2,4,5,6|3" } }
        session.rule(clause.id, ArbitrateDecision.BothAcceptable).getOrThrow() // touching intervals: a spec question
        val block = session.awaitClass { open -> open.firstOrNull { it.partition.blocks.size >= 3 } }
        val ruled = session.rule(block.id, ArbitrateDecision.Block(block.partition.blockOf(0)), thinkMillis = 900).getOrThrow()
        val struck = ruled.struckLanes
        assertTrue(struck.isNotEmpty())

        val live = e.distill(
            MERGE,
            DistillInputs(
                classes = session.classes,
                queueProbes = session.queue(),
                seed = session.seed,
                discriminatingProbes = session.executions,
                rulingNotes = mapOf(block.key to "nested intervals merge"),
            ),
        ).getOrThrow()

        assertEquals(0, live.distilled.accepted, "the lowest surviving lane")
        val kills = live.matrix.obligations.filterIsInstance<Obligation.Kill>().map { it.lane }
        assertEquals(struck, kills, "one Kill per struck lane")
        live.assertCovers()
        assertTrue(live.distilled.set.tests.isNotEmpty())
        assertEquals(e.suites.latestForCase(MERGE).getOrThrow(), live.suite, "saved")
        assertEquals(live.distilled.candidates.size, live.suite.candidateCount)
        assertEquals(live.matrix.obligations.size, live.suite.obligationCount)
        assertEquals(live.distilled.set.uncoverable.size, live.suite.uncoverableCount)
        assertEquals(live.kotlinSource, live.suite.kotlinSource)
        assertKotlinTest(live.kotlinSource, "Merge intervals", live.distilled.set.tests.size)
        assertTrue("// OPEN CLAUSE" in live.kotlinSource, live.kotlinSource)
        assertTrue("Seed: ${session.seed}." in live.kotlinSource, live.kotlinSource.lineSequence().first())
        assertTrue(live.distilled.candidates.none { it.probe == clause.representative }, "an open clause is a comment, not a candidate")
        assertTrue(live.distilled.candidates.any { it.note == "nested intervals merge" }, "a ruling note names its class's test")
        val tests = Json.parseToJsonElement(live.suite.testsJson).jsonArray
        assertEquals(live.distilled.set.tests.size, tests.size)
        assertTrue(tests.all { "probe" in it.jsonObject && ("result" in it.jsonObject || "trap" in it.jsonObject) })

        // From Room alone (Rulings, Debrief and Ledger have no live session): rulings and witnesses rebuild the suite.
        e.now += 1
        val stored = e.distill(MERGE).getOrThrow()

        assertEquals(kills, stored.matrix.obligations.filterIsInstance<Obligation.Kill>().map { it.lane })
        stored.assertCovers()
        assertTrue("// OPEN CLAUSE" in stored.kotlinSource, stored.kotlinSource)
        assertEquals(stored.suite, e.suites.latestForCase(MERGE).getOrThrow(), "the newest suite")
        val rebuilt = DistillSuiteUseCase.storedClasses(e.rulings.byCase(MERGE).getOrThrow())
        assertEquals(listOf(ClassStatus.OpenClause, ClassStatus.Ruled), rebuilt.map { it.status })
    }

    @Test
    fun `a refute case distills its witnesses against the reference`() = runTest(timeout = 3.minutes) {
        val e = ArbitrateTestEnv(this)
        val id = "longest-run"
        e.install(id)
        val raw = Probe(ProbeValue.IntArrV(listOf(7, 3, 3, 9, 4, 4, 8, 1, 6)))
        val minimal = Probe(ProbeValue.IntArrV(listOf(0, 0)))
        e.witnesses.save(Witness("w1", id, null, raw, minimal, isMinimal = true, splitKind = SplitKind.OUTPUT, partitionSignature = "0|1", reductionEvaluations = 9, createdAt = 1)).getOrThrow()

        val result = e.distill(id).getOrThrow()

        assertEquals(1, result.distilled.accepted, "the Reference")
        assertEquals(listOf(Obligation.Kill(0), Obligation.Separate(0, 1)), result.matrix.obligations)
        result.assertCovers()
        assertEquals(1, result.distilled.set.tests.size, "one witness kills the Suspect and separates the pair")
        assertEquals(minimal, result.distilled.candidates[result.distilled.set.tests.single()].probe)
        assertEquals(0, result.suite.uncoverableCount)
        val title = CaseFixtures.loadSpec(id).manifest.title
        assertKotlinTest(result.kotlinSource, title, 1)
        assertTrue("solve(intArrayOf(0, 0))" in result.kotlinSource, result.kotlinSource)
        assertTrue("OPEN CLAUSE" !in result.kotlinSource)
        assertEquals(result.suite, e.suites.latestForCase(id).getOrThrow())
        assertTrue(e.distill("no-such-case").isFailure)
    }
}
