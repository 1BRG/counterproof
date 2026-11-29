package dev.counterproof.app.engine.proximity

import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.casefile.Budget
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneManifest
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.fixtures.CaseFixtures
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProximityMonotoneTest {
    private val engine = CaseFixtures.engine

    private fun arr(vararg v: Int) = Probe(ints(*v))

    /**
     * Blueprint Section 4.1 with the minimum fail penalty: `[3, 9, 4]` -> 0.80, `[3, 9, 8]` -> 0.875 held at 0.85
     * (an off-by-one miss still costs a quarter of its rung), `[3, 9, 9]` -> 1.0 with D = 2000.
     */
    @Test
    fun workedExampleOnLongestRun() {
        val case = CaseFixtures.longestRun()
        val session = engine.session(case)

        val far = engine.gauge(case, arr(3, 9, 4), session)
        assertTrue(far.valid)
        assertEquals(TargetKind.Authored, far.targetKind)
        assertEquals(1 - (0.25 + 0.75 * ln(5.0) / ln(2000.0)) / 2, far.proximity.toDouble(), 1e-6)
        assertEquals(0.80, far.proximity.toDouble(), 0.005)
        assertEquals(1, far.gateIndex)
        assertEquals(2, far.gateCount)
        assertEquals("a[i] == a[i - 1]", far.gateText)
        assertEquals(0, far.gateLane)
        assertEquals(5, far.gateLine)
        assertFalse(far.split)

        val near = engine.gauge(case, arr(3, 9, 8), session)
        assertEquals(GaugeReading.REACHED_NO_SPLIT_CAP, near.proximity, "0.875, held at the reached-target cap")
        assertEquals(1, near.gateIndex)

        val hit = engine.gauge(case, arr(3, 9, 9), session)
        assertTrue(hit.split)
        assertEquals(1f, hit.proximity)
        assertEquals(listOf("3", "2"), hit.outputs.map { it.text })
        assertEquals(listOf(0, 1), hit.outputs.map { it.block })
    }

    @Test
    fun proximityRisesMonotonicallyAsTheGapCloses() {
        val case = CaseFixtures.longestRun()
        val session = engine.session(case)
        var previous = -1f
        for (v in -1000..9 step 7) {
            val p = engine.gauge(case, arr(3, 9, v), session).proximity
            assertTrue(p >= previous, "proximity fell at v = $v: $p < $previous")
            previous = p
        }
        val strict = (4..9).map { engine.gauge(case, arr(3, 9, it), session).proximity }
        assertTrue(strict.zipWithNext().all { (a, b) -> b > a }, "strictly increasing as |v - 9| falls: $strict")
        // The first gate (a non-empty loop) is worth a whole rung: a single element sits on gate 0.
        val single = engine.gauge(case, arr(5), session)
        assertEquals(0, single.gateIndex)
        assertEquals("1 < a.size", single.gateText)
        assertTrue(single.proximity < far(case))
    }

    private fun far(case: dev.counterproof.app.engine.casefile.CompiledCase): Float = engine.gauge(case, arr(3, 9, -1000), engine.session(case)).proximity

    @Test
    fun normalizerIsLogarithmicAndBounded() {
        val d = 2000L
        assertEquals(0.0, Normalizer.norm(0, d))
        assertEquals(1.0, Normalizer.norm(d, d), 1e-12)
        assertEquals(1.0, Normalizer.norm(Long.MAX_VALUE, d), "never evaluated reads as D")
        assertEquals(0.25, Normalizer.norm(1, d), 1e-12, "a failing gate always costs at least a quarter of its rung")
        assertEquals(1.0, Normalizer.norm(10 * d, d))
        var previous = 0.0
        for (x in 1L..5000L) {
            val n = Normalizer.norm(x, d)
            assertTrue(n >= previous)
            previous = n
        }
        // Halving the gap moves the ladder by (nearly) the same amount at any scale.
        val big = 1L shl 40
        val stepSmall = Normalizer.norm(4_000, big) - Normalizer.norm(2_000, big)
        val stepLarge = Normalizer.norm(4_000_000, big) - Normalizer.norm(2_000_000, big)
        assertEquals(stepSmall, stepLarge, 1e-3)
        val chain = GateChain.of(Gate(0, true), Gate(1, true), Gate(2, true))
        assertEquals(1.0, Normalizer.chainProximity(ChainProgress(chain, 3, 0), d))
        assertEquals(1 - (2 + Normalizer.norm(7, d)) / 3, Normalizer.chainProximity(ChainProgress(chain, 0, 7), d), 1e-12)
        assertEquals(0.0, Normalizer.chainProximity(ChainProgress(chain, 0, Long.MAX_VALUE), d), 1e-12)
    }

    @Test
    fun reachingTheTargetWithoutASplitIsCappedAtTheReachedCap() {
        val case = CaseFixtures.longestRun()
        val r = engine.gauge(case, arr(1, 2, 3, 1, 1), engine.session(case))
        assertFalse(r.split, "both lanes return 3")
        assertEquals(2, r.gateIndex)
        assertEquals(2, r.gateCount)
        assertEquals(GaugeReading.REACHED_NO_SPLIT_CAP, r.proximity)
        val near = engine.gauge(case, arr(3, 9, 8), engine.session(case))
        assertTrue(near.proximity <= r.proximity, "a near miss never reads above a reached target: ${near.proximity}")
    }

    @Test
    fun invalidProbesAimAtTheFailingRule() {
        val case = CaseFixtures.longestRun()
        val session = engine.session(case)
        val far = engine.gauge(case, arr(0, 1500), session)
        val mid = engine.gauge(case, arr(0, 1100), session)
        val near = engine.gauge(case, arr(0, 1001), session)
        for (r in listOf(far, mid, near)) {
            assertFalse(r.valid)
            assertEquals(TargetKind.Contract, r.targetKind)
            assertEquals("values must be within -1000..1000", r.gateText)
            assertEquals(3, r.gateLine)
            assertTrue(r.outputs.isEmpty())
        }
        assertTrue(far.proximity < mid.proximity && mid.proximity < near.proximity, "${far.proximity} ${mid.proximity} ${near.proximity}")
        assertEquals(4, near.gateIndex, "the four earlier gates of the loop require passed")
        // A schema bound broken by one element still reaches the contract, which names the rule and the distance.
        val tooLong = engine.gauge(case, Probe(ints(*IntArray(65))), session)
        assertFalse(tooLong.valid)
        assertEquals("length must be 1 to 64", tooLong.gateText)
        val wayTooLong = engine.gauge(case, Probe(ints(*IntArray(100))), session)
        assertTrue(tooLong.proximity > wayTooLong.proximity && tooLong.proximity < 1f, "${wayTooLong.proximity} ${tooLong.proximity}")
        // A value of the wrong type cannot be marshalled: the schema reason stands and proximity is 0.
        val wrongType = engine.gauge(case, Probe(dev.counterproof.app.engine.KiteTestSupport.int(3)), session)
        assertFalse(wrongType.valid)
        assertEquals(0f, wrongType.proximity)
        assertTrue(wrongType.gateText!!.startsWith("a:"), wrongType.gateText)
    }

    @Test
    fun sealedLanesHideTheirGateUntilRevealed() {
        val spec = CaseFixtures.refute("sealed", CaseFixtures.LONGEST_RUN_SUSPECT, CaseFixtures.LONGEST_RUN_REFERENCE)
        val sealed = spec.copy(manifest = spec.manifest.copy(lanes = spec.manifest.lanes.map { it.copy(sealed = true) }))
        val case = CaseFixtures.compile(sealed)
        val session = engine.session(case)
        assertNull(engine.gauge(case, arr(3, 9, 4), session).gateText)
        session.reveal(0)
        assertEquals("a[i] == a[i - 1]", engine.gauge(case, arr(3, 9, 4), session).gateText)
    }

    @Test
    fun gaugeIsDeterministicAndMatchesACommittedRun() {
        val case = CaseFixtures.longestRun()
        val session = engine.session(case)
        val probes = listOf(arr(3, 9, 4), arr(5), arr(0, 1500), arr(-3, -3, 7), arr(1, 2, 3, 1, 1))
        val first = probes.map { engine.gauge(case, it, session) }
        val again = probes.reversed().map { engine.gauge(case, it, session) }.reversed()
        assertEquals(first, again, "reused VM state leaks nothing between frames")
        val fresh = probes.map { engine.gauge(case, it, engine.session(case)) }
        assertEquals(first, fresh)
        for ((i, p) in probes.withIndex()) assertEquals(first[i], engine.run(case, p).reading, "probe $p")
    }

    private fun arbitrate(): CaseSpec = CaseSpec(
        CaseFixtures.refute("x", "fun solve(a: IntArray): Int {\n    return 0\n}", "fun solve(a: IntArray): Int {\n    return 0\n}").manifest.copy(
            id = "threshold",
            claim = ClaimKind.ARBITRATE,
            lanes = listOf(LaneManifest("lane_0.kite", "Strict", LaneRole.VARIANT), LaneManifest("lane_1.kite", "Inclusive", LaneRole.VARIANT)),
        ),
        CaseFixtures.INT_ARRAY_CONTRACT.trimIndent(),
        listOf(
            "fun solve(a: IntArray): Int {\n    var s = 0\n    for (x in a) {\n        if (x > 5) {\n            s += x\n        }\n    }\n    return s\n}",
            "fun solve(a: IntArray): Int {\n    var s = 0\n    for (x in a) {\n        if (x >= 5) {\n            s += x\n        }\n    }\n    return s\n}",
        ),
    )

    @Test
    fun frontierTargetsTheNearestUnseenOutcomeAndMovesOn() {
        val case = CaseFixtures.compile(arbitrate())
        val session = engine.session(case)
        assertEquals(0, session.frontier.covered)
        val committed = engine.run(case, arr(1), session = session)
        assertEquals(TargetKind.Frontier, committed.reading.targetKind)
        val covered = session.frontier.covered
        assertTrue(covered > 0)

        val r1 = engine.gauge(case, arr(1), session)
        assertEquals(TargetKind.Frontier, r1.targetKind)
        assertTrue(r1.proximity < GaugeReading.FRONTIER_CAP, "every outcome of [1] is already covered: ${r1.proximity}")
        assertEquals(covered, session.frontier.covered, "gauge never changes the session")
        val r4 = engine.gauge(case, arr(4), session)
        assertTrue(r4.proximity > r1.proximity, "x = 4 is closer to x > 5 / x >= 5 than x = 1")
        val r6 = engine.gauge(case, arr(6), session)
        assertTrue(r6.proximity > r1.proximity && r6.proximity <= GaugeReading.FRONTIER_CAP, "x = 6 produces an unseen outcome without splitting: ${r6.proximity}")
        assertFalse(r6.split)
        assertTrue(engine.gauge(case, arr(5), session).split)

        engine.run(case, arr(6), session = session)
        assertTrue(session.frontier.covered > covered, "the frontier moved on")
        assertTrue(engine.gauge(case, arr(6), session).proximity <= r6.proximity, "committing never raises a repeat")
    }

    @Test
    fun budgetTargetReadsFuelOverBudget() {
        val quadratic = "fun solve(a: IntArray): Int {\n    var c = 0\n    for (x in a) {\n        for (y in a) {\n            if (x == y) {\n                c++\n            }\n        }\n    }\n    return c\n}"
        val base = CaseFixtures.refute("q", quadratic, quadratic).manifest
        val spec = CaseSpec(
            base.copy(
                id = "quadratic",
                claim = ClaimKind.STRESS,
                lanes = listOf(LaneManifest("lane_0.kite", "Lane", LaneRole.SUSPECT)),
                budget = Budget(ComplexityClass.N, 100.0, "a"),
            ),
            CaseFixtures.INT_ARRAY_CONTRACT.trimIndent(),
            listOf(quadratic),
        )
        val case = CaseFixtures.compile(spec)
        val session = engine.session(case)
        val readings = (1..40).map { n -> engine.gauge(case, Probe(ints(*IntArray(n))), session) }
        readings.forEach { assertEquals(TargetKind.Budget, it.targetKind) }
        val small = readings.first()
        assertFalse(small.split)
        assertTrue(small.proximity > 0f && small.proximity < 1f)
        assertTrue(readings.zipWithNext().all { (a, b) -> b.proximity >= a.proximity }, readings.map { it.proximity }.toString())
        val over = readings.first { it.split }
        assertEquals(1f, over.proximity)
        val outcome = engine.run(case, Probe(ints(*IntArray(40))))
        val cost = outcome.split as dev.counterproof.app.engine.run.Split.Cost
        assertEquals(4000, cost.budget, "100 * n at n = 40")
        assertTrue(cost.fuel > cost.budget)
    }
}
