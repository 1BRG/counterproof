package dev.counterproof.app.engine.distill

import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.fuzz.EquivalenceClass
import dev.counterproof.app.engine.fuzz.FuzzQueue
import dev.counterproof.app.engine.fuzz.QueueEntry
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.Partition
import dev.counterproof.app.fixtures.CaseFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SetCoverDistillerTest {
    private val engine = BenchEngine()

    private fun probe(vararg v: Int) = Probe(ints(*v))

    /** On the max case with lane 2 (zero seed) and lane 3 (skips the last element) struck, lane 0 accepted. */
    @Test
    fun killMatrixFromLaneRuns() {
        val case = CaseFixtures.maxCase()
        val candidates = listOf(probe(5), probe(-1), probe(0, 1), probe(-2, -1), probe(5)).map { DistillCandidate(it, CandidateOrigin.ClassRepresentative) }
        val result = engine.distill(case, candidates, accepted = 0, killLanes = listOf(2, 3))
        val m = result.matrix
        assertEquals(4, result.candidates.size, "the duplicate [5] is dropped")
        assertEquals(
            listOf(
                Obligation.Kill(2),
                Obligation.Kill(3),
                Obligation.Separate(0, 2),
                Obligation.Separate(0, 3),
                Obligation.Separate(1, 2),
                Obligation.Separate(1, 3),
                Obligation.Separate(2, 3),
            ),
            m.obligations,
            "0 and 1 are never told apart, so they owe no Separate",
        )
        assertEquals(emptyList(), m.coverOf(0), "[5]: everyone answers 5")
        assertEquals(listOf(0, 2, 4, 6), m.coverOf(1), "[-1]: only the zero seed differs")
        assertEquals(listOf(1, 3, 5, 6), m.coverOf(2), "[0, 1]: only skip-last differs")
        assertEquals((0..6).toList(), m.coverOf(3), "[-2, -1]: three blocks")
        assertTrue(m.covers(3, 0))
        assertFalse(m.covers(0, 0))

        assertEquals(listOf(3), result.set.tests, "one probe tells every lane apart")
        assertEquals(listOf(DistillStep(3, (0..6).toList(), 0)), result.set.steps)
        assertEquals(emptyList(), result.set.uncoverable)

        // Contract-rejected candidates never become rows.
        val rejected = engine.distill(case, listOf(DistillCandidate(probe(5000), CandidateOrigin.QueueEntry)), accepted = 0, killLanes = listOf(2))
        assertEquals(emptyList(), rejected.candidates)
        assertEquals(listOf(0), rejected.set.uncoverable, "Kill(2) has no candidate")
    }

    /**
     * Obligations 0..6; 6 is uncoverable. t0 covers {0,1,2}; t1 {3}; t2 {1,4}; t3 {2,5}; t4 {0,3}.
     * Greedy takes t0 (3), then a four-way tie of gain 1 is won by the smallest probe t4, then t2 and t3 tie on size
     * and t2 wins on index. Reverse delete then removes t0: t4, t2 and t3 cover 0, 1 and 2 between them.
     */
    @Test
    fun greedyStepsTiesAndReverseDelete() {
        val cover = mapOf(0 to setOf(0, 1, 2), 1 to setOf(3), 2 to setOf(1, 4), 3 to setOf(2, 5), 4 to setOf(0, 3))
        val tests = listOf(probe(5, 6, 7), probe(1, 2), probe(1), probe(1), probe(0))
        val obligations = (0..6).map { Obligation.Kill(it) }
        val matrix = KillMatrix.of(tests, obligations) { t, o -> o in cover.getValue(t) }
        val set = SetCoverDistiller().distill(matrix)
        assertEquals(
            listOf(
                DistillStep(0, listOf(0, 1, 2), 3),
                DistillStep(4, listOf(3), 2),
                DistillStep(2, listOf(4), 1),
                DistillStep(3, listOf(5), 0),
            ),
            set.steps,
        )
        assertEquals(listOf(4, 2, 3), set.tests, "t0 was subsumed by later picks")
        assertEquals(listOf(6), set.uncoverable)
        // Every coverable obligation is still covered by the pruned suite.
        for (o in 0..5) assertTrue(set.tests.any { matrix.covers(it, o) }, "obligation $o")
    }

    @Test
    fun equalGainsPreferTheSmallerProbeThenTheLowerIndex() {
        val tests = listOf(probe(9, 9), probe(3), probe(3), probe(4))
        val matrix = KillMatrix.of(tests, listOf(Obligation.Kill(0))) { _, _ -> true }
        assertEquals(listOf(1), SetCoverDistiller().distill(matrix).tests)
        val empty = KillMatrix.of(emptyList(), listOf(Obligation.Separate(0, 1))) { _, _ -> true }
        assertEquals(DistilledSet(emptyList(), emptyList(), listOf(0)), SetCoverDistiller().distill(empty))
    }

    @Test
    fun candidatesAreAggregatedInBlueprintOrder() {
        fun cls(id: Int, rep: Probe, status: ClassStatus) = EquivalenceClass(id, "k$id", Partition(listOf(listOf(0), listOf(1))), rep, listOf("a", "b"), 1, 0, emptyList(), status)
        val queue = FuzzQueue(tripleCount = 200, capacity = 200)
        for (i in 0 until 70) queue.insert(probe(100 + i), IntArray(i % 5 + 1) { (i * 5 + it) % 200 }.also { it.sort() }, epoch = 0)
        val out = SetCoverDistiller.candidates(
            classes = listOf(cls(0, probe(1), ClassStatus.Open), cls(1, probe(2), ClassStatus.OpenClause), cls(2, probe(3), ClassStatus.Closed)),
            guardWitnesses = listOf(probe(4), probe(1)),
            sealedWitnesses = listOf(probe(5)),
            queue = queue.snapshot(),
        )
        assertEquals(listOf(probe(1), probe(3), probe(4), probe(5)), out.take(4).map { it.probe }, "open-clause classes are emitted as comments, duplicates dropped")
        assertEquals(
            listOf(CandidateOrigin.ClassRepresentative, CandidateOrigin.ClassRepresentative, CandidateOrigin.GuardWitness, CandidateOrigin.SealedWitness),
            out.take(4).map { it.origin },
        )
        val fromQueue = out.drop(4)
        assertEquals(SetCoverDistiller.QUEUE_CANDIDATES, fromQueue.size)
        val ranked = queue.snapshot().withIndex().sortedWith(compareByDescending<IndexedValue<QueueEntry>> { it.value.coverage }.thenBy { it.value.size })
        assertEquals(ranked.take(64).map { it.value.probe }, fromQueue.map { it.probe })
    }

    @Test
    fun acceptedLaneAndKillLanesPerClaim() {
        assertEquals(1, SetCoverDistiller.acceptedLane(Claim.Refute(0, 1)))
        assertEquals(listOf(0), SetCoverDistiller.killLanes(Claim.Refute(0, 1)))
        assertEquals(2, SetCoverDistiller.acceptedLane(Claim.Lineage(listOf(0, 1, 2))))
        assertEquals(listOf(0, 1), SetCoverDistiller.killLanes(Claim.Lineage(listOf(0, 1, 2))))
        val arbitrate = Claim.Arbitrate(listOf(0, 1, 2, 3))
        assertEquals(1, SetCoverDistiller.acceptedLane(arbitrate, setOf(1, 3)))
        assertEquals(listOf(0, 2), SetCoverDistiller.killLanes(arbitrate, setOf(1, 3)))
        assertEquals(emptyList(), SetCoverDistiller.killLanes(arbitrate))
    }
}
