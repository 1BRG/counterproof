package dev.counterproof.app.engine.bots

import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The probers of blueprint Section 6.1: same seed, same session (probes, outcomes and notes, byte for byte, on every
 * platform the test runs on), honest budgets, a stop at the first split, no play on Arbitrate, and each strategy's
 * niche on the bundled corpus.
 */
class ProberDeterminismTest {
    private val engine = CaseFixtures.engine

    private suspend fun case(id: String): CompiledCase = CaseFixtures.compile(CaseFixtures.loadSpec(id))

    /** Every step of a session, drained. */
    private fun drain(session: ProberSession): List<ProberStep> {
        val out = ArrayList<ProberStep>()
        while (true) out += session.next() ?: break
        return out
    }

    /** Everything observable about a step, as text: probe, note, recipe, admission, split, lane results and the reading. */
    private fun fingerprint(step: ProberStep): String = buildString {
        append(ProbeJson.encode(step.probe)).append(" | ").append(step.note).append(" | ").append(step.recipe)
        val o = step.outcome
        append(" | valid=").append(o.valid).append(" split=").append(o.split).append(" path=").append(o.pathSignature)
        for (l in o.lanes) append(" | ${l.lane}:${l.result?.hex}:${l.trap?.kind}:${l.fuel}:${l.steps}")
        append(" | ").append(o.reading.proximity).append('/').append(o.reading.gateIndex).append('/').append(o.reading.gateText)
    }

    private fun play(prober: Prober, case: CompiledCase, seed: Long, lineagePair: Int? = null): List<ProberStep> = drain(prober.open(case, engine, seed, lineagePair))

    private fun roster(maxProbes: Int): List<Prober> = listOf(ScatterProber(maxProbes), EdgewalkerProber(maxProbes), SaboteurProber(maxProbes), GradientProber(maxProbes))

    @Test
    fun sameSeedSameSessionOnRefuteStressAndLineage() = runTest {
        for (id in listOf("knapsack-density", "longest-run", "distinct-nested-scan", "lineage-max-subarray")) {
            val c = case(id)
            for (prober in roster(60)) {
                val a = play(prober, c, seed = 7L).map(::fingerprint)
                val b = play(prober, c, seed = 7L).map(::fingerprint)
                assertTrue(a.isNotEmpty(), "${prober.id} on $id")
                assertEquals(a, b, "${prober.id} on $id is not deterministic")
            }
        }
    }

    @Test
    fun stochasticProbersDivergeAcrossSeeds() = runTest {
        val knapsack = case("knapsack-density")
        assertNotEquals(play(ScatterProber(20), knapsack, 1L).map(::fingerprint), play(ScatterProber(20), knapsack, 2L).map(::fingerprint))
        assertNotEquals(play(GradientProber(), knapsack, 1L).map(::fingerprint), play(GradientProber(), knapsack, 2L).map(::fingerprint))
        // No size parameter: the Saboteur climbs by random mutation from the start.
        val midpoint = case("midpoint-overflow")
        assertNotEquals(play(SaboteurProber(40), midpoint, 1L).map(::fingerprint), play(SaboteurProber(40), midpoint, 2L).map(::fingerprint))
        // The Edgewalker's enumeration ignores the seed.
        assertEquals(play(EdgewalkerProber(30), knapsack, 1L).map(::fingerprint), play(EdgewalkerProber(30), knapsack, 2L).map(::fingerprint))
    }

    @Test
    fun budgetsAreHonestAndSessionsStopAtTheFirstSplit() = runTest {
        val knapsack = case("knapsack-density")
        for (prober in roster(5)) {
            val session = prober.open(knapsack, engine, 3L)
            val steps = drain(session)
            assertTrue(steps.size <= 5, "${prober.id} ran ${steps.size} probes")
            assertEquals(steps.size, session.probesUsed, "${prober.id}: every evaluated probe is a step")
            assertNull(session.next())
            assertEquals(steps.size, session.probesUsed)
        }
        val longestRun = case("longest-run")
        for (prober in roster(Prober.DEFAULT_MAX_PROBES)) {
            val session = prober.open(longestRun, engine, 1L)
            val steps = drain(session)
            assertEquals(steps.size, session.probesUsed)
            assertTrue(steps.size <= prober.maxProbes)
            val splits = steps.indices.filter { steps[it].outcome.split != null }
            assertTrue(splits.isEmpty() || splits == listOf(steps.lastIndex), "${prober.id}: splits at $splits of ${steps.size}")
            repeat(3) { assertNull(session.next(), "${prober.id} resumed after its session ended") }
        }
    }

    @Test
    fun arbitrateCasesOpenFinishedSessions() = runTest {
        val sort = case("sort-variants")
        assertIs<Claim.Arbitrate>(sort.claim)
        for (prober in BotRoster.default()) {
            val session = prober.open(sort, engine, 1L)
            assertNull(session.next(), prober.id)
            assertEquals(0, session.probesUsed)
        }
    }

    @Test
    fun rosterAndIdentities() {
        val roster = BotRoster.default()
        assertEquals(listOf("scatter", "edgewalker", "saboteur", "gradient"), roster.map { it.id })
        assertEquals(listOf(800.0, 1150.0, 1300.0, 1500.0), roster.map { it.rigor.rating })
        assertEquals(listOf(6.0, 4.0, 4.0, 8.0), roster.map { it.probesPerSecond })
        assertTrue(roster.all { it.maxProbes == 400 && it.rigor.deviation == 80.0 && it.rigor.volatility == 0.06 })
        assertEquals("gradient", BotRoster.byId("gradient")?.id)
        assertNull(BotRoster.byId("nobody"))
    }

    @Test
    fun lineagePairAimsTheSessionAtOnePair() = runTest {
        val c = case("lineage-max-subarray")
        val pairs = (c.claim as Claim.Lineage).pairs
        for ((index, pair) in pairs.withIndex()) {
            val last = play(EdgewalkerProber(), c, 1L, lineagePair = index).last()
            val split = assertIs<Split.Output>(last.outcome.split, "pair $index")
            assertTrue(split.partition.separates(pair.first, pair.second), "pair $index: $split")
        }
    }

    @Test
    fun edgewalkerSolvesBoundaryCases() = runTest {
        for (id in listOf("max-zero-seed", "mean-empty", "longest-run", "connected-by-degree")) {
            val steps = play(EdgewalkerProber(), case(id), 1L)
            assertNotNull(steps.last().outcome.split, "Edgewalker missed $id in ${steps.size} probes")
        }
    }

    @Test
    fun gradientClimbsProximityAndSolvesOverflowGreedyAndGraphCases() = runTest {
        for (id in listOf("midpoint-overflow", "longest-run", "coins-greedy", "bfs-on-weights")) {
            val steps = play(GradientProber(), case(id), 1L)
            assertNotNull(steps.last().outcome.split, "Gradient missed $id in ${steps.size} probes")
        }
        // The overflow is reached by climbing: the readings rise before the split.
        val steps = play(GradientProber(), case("midpoint-overflow"), 1L)
        val before = steps.dropLast(1).map { it.outcome.reading.proximity }
        assertTrue(before.size >= 3, "split after ${steps.size} probes")
        assertTrue(before.max() > before.first(), "proximity never rose: $before")
    }

    @Test
    fun saboteurBreaksStressCasesWithARecipe() = runTest {
        for (id in listOf("quicksort-first-pivot", "ancestor-walk", "tree-height-recursive", "distinct-nested-scan")) {
            val c = case(id)
            val steps = play(SaboteurProber(), c, 1L)
            val last = steps.last()
            assertIs<Split.Cost>(last.outcome.split, "Saboteur missed $id in ${steps.size} probes")
            val recipe = assertNotNull(last.recipe, "$id: the breach carries its recipe")
            assertEquals(last.probe, engine.expand(c, recipe), "$id: the recipe reproduces the probe")
        }
    }
}
