package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.Partition
import dev.counterproof.app.fixtures.CaseFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Lanes of [CaseFixtures.maxCase]: 0 and 1 correct, 2 seeds the maximum with zero, 3 skips the last element.
 * - A `[-7, -3, -9, -2]`: `0,1 | 2 | 3`, reduces to `[-2, -1]`.
 * - B `[-5, -9]`: `0,1,3 | 2`, reduces to `[-1]`.
 * - C `[3, 8]`: `0,1,2 | 3`, reduces to `[0, 1]`.
 */
class ClustererTest {
    private val engine = BenchEngine()
    private val case = CaseFixtures.maxCase()

    private fun probe(vararg v: Int) = Probe(ints(*v))

    private fun disagreement(vararg v: Int): Disagreement {
        val outcome = engine.run(case, probe(*v))
        return Disagreement(outcome.probe, outcome.partition, outcome.lanes.map { it.valueText })
    }

    private fun blocks(vararg b: List<Int>) = Partition(b.toList())

    @Test
    fun reducesUnderSamePartition() {
        val clusterer = DisagreementClusterer(case, emptyList())
        clusterer.add(disagreement(-7, -3, -9, -2), epoch = 5)
        val cls = clusterer.classes.single()
        assertEquals(blocks(listOf(0, 1), listOf(2), listOf(3)), cls.partition)
        assertEquals(probe(-2, -1), cls.representative)
        assertEquals(listOf("-1", "0", "-2"), cls.outputsByBlock)
        assertEquals(1, cls.count)
        assertEquals(5, cls.firstEpoch)
        assertEquals(ClassStatus.Open, cls.status)
        assertTrue(cls.key.startsWith("0,1|2|3#"), cls.key)
        assertEquals(16, cls.key.substringAfter('#').length)
        assertEquals(1, clusterer.reductions)
        // The representative still splits the lanes exactly the same way.
        assertEquals(cls.partition, engine.run(case, cls.representative).partition)
    }

    @Test
    fun duplicatesSkipReductionOnceACountReachesThree() {
        val clusterer = DisagreementClusterer(case, emptyList())
        repeat(3) { clusterer.add(disagreement(-7, -3, -9, -2), epoch = it) }
        assertEquals(3, clusterer.reductions, "below a count of 3 every disagreement is reduced")
        assertEquals(3, clusterer.classes.single().count)

        clusterer.add(disagreement(-8, -6, -4, -2), epoch = 3)
        clusterer.add(disagreement(-2, -1), epoch = 3) // equal to the representative: not smaller
        assertEquals(3, clusterer.reductions, "same partition, not smaller: count only")
        val cls = clusterer.classes.single()
        assertEquals(5, cls.count)
        assertEquals(0, cls.firstEpoch)

        clusterer.add(disagreement(-5, -9), epoch = 4) // another partition is still reduced
        assertEquals(4, clusterer.reductions)
        assertEquals(2, clusterer.classes.size)
    }

    @Test
    fun keepsAtMostTheCapOfOpenClassesPreferringSmallRepresentatives() {
        assertEquals(24, DisagreementClusterer.MAX_OPEN_CLASSES)
        val clusterer = DisagreementClusterer(case, emptyList(), maxOpen = 2)
        clusterer.add(disagreement(-7, -3, -9, -2), epoch = 0)
        val a = assertIs<FuzzEvent.ClassFound>(clusterer.drainEvents().single()).cls
        clusterer.add(disagreement(-5, -9), epoch = 1)
        val b = assertIs<FuzzEvent.ClassFound>(clusterer.drainEvents().single()).cls
        assertEquals(probe(-1), b.representative)
        clusterer.add(disagreement(3, 8), epoch = 2)
        val events = clusterer.drainEvents()
        // A ([-2, -1]) is the largest representative, so it leaves; C ([0, 1]) stays.
        assertEquals(2, events.size)
        assertEquals(FuzzEvent.ClassDropped(a.id, a.key), events[0])
        val c = assertIs<FuzzEvent.ClassFound>(events[1]).cls
        assertEquals(probe(0, 1), c.representative)
        assertEquals(listOf(b.id, c.id), clusterer.classes.map { it.id })

        // A ruled class no longer counts against the cap.
        clusterer.setStatus(b.id, ClassStatus.Ruled)
        assertEquals(1, clusterer.openCount)
        assertEquals(listOf(FuzzEvent.ClassUpdated(clusterer.byId(b.id)!!)), clusterer.drainEvents())
        clusterer.add(disagreement(-7, -3, -9, -2), epoch = 3)
        assertEquals(3, clusterer.classes.size)
        assertEquals(2, clusterer.openCount)
    }

    @Test
    fun strikeClosesUnanimousClassesAndMergesCoincidingKeys() {
        val clusterer = DisagreementClusterer(case, emptyList())
        clusterer.add(disagreement(-7, -3, -9, -2), epoch = 0) // A
        clusterer.add(disagreement(-5, -9), epoch = 1) // B
        clusterer.add(disagreement(3, 8), epoch = 2) // C
        val (a, b, c) = clusterer.classes
        clusterer.drainEvents()

        // Strike lane 2: A becomes 0,1 | 3 on [-2, -1]; C is 0,1 | 3 on [0, 1] with the same path; B agrees.
        clusterer.applyStrike(setOf(0, 1, 3))
        val events = clusterer.drainEvents()
        val merged = clusterer.byId(a.id)!!
        val closed = clusterer.byId(b.id)!!
        assertEquals(listOf(FuzzEvent.ClassUpdated(merged), FuzzEvent.ClassUpdated(closed), FuzzEvent.ClassDropped(c.id, c.key)), events)

        assertEquals(ClassStatus.Closed, closed.status)
        assertEquals(blocks(listOf(0, 1, 3)), closed.partition)

        assertEquals(blocks(listOf(0, 1), listOf(3)), merged.partition)
        assertTrue(merged.key.startsWith("0,1|3#"), merged.key)
        assertEquals(2, merged.count, "the counts add up")
        assertEquals(0, merged.firstEpoch)
        assertEquals(probe(0, 1), merged.representative, "the smaller representative wins")
        assertEquals(listOf("1", "0"), merged.outputsByBlock)
        assertEquals(ClassStatus.Open, merged.status)
        assertEquals(listOf(a.id, b.id), clusterer.classes.map { it.id })

        // Striking the last disagreeing lane closes everything.
        clusterer.applyStrike(setOf(0, 1))
        assertTrue(clusterer.classes.all { it.status == ClassStatus.Closed })
        assertEquals(0, clusterer.openCount)
    }

    @Test
    fun strikeKeepsTheMostOpenStatusWhenMerging() {
        val clusterer = DisagreementClusterer(case, emptyList())
        clusterer.add(disagreement(-7, -3, -9, -2), epoch = 0) // A
        clusterer.add(disagreement(3, 8), epoch = 1) // C
        val (a, c) = clusterer.classes
        clusterer.setStatus(a.id, ClassStatus.OpenClause)
        clusterer.setStatus(c.id, ClassStatus.Ruled)
        clusterer.applyStrike(setOf(0, 1, 3))
        val merged = clusterer.classes.single()
        assertEquals(a.id, merged.id)
        assertEquals(ClassStatus.OpenClause, merged.status)
    }
}
