package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class FuzzDeterminismTest {
    private val case = CaseFixtures.maxCase()

    private fun config(seed: Long = 42, epochs: Int = 6, lanes: Set<Int> = setOf(0, 1, 2, 3), stable: Int = 40) = FuzzConfig(seed = seed, activeLanes = lanes, guards = emptyList(), batchSize = 48, batchesPerEpoch = 8, maxEpochs = epochs, stableEpochsToStop = stable)

    /** Blueprint Section 4.3: worker count changes speed only. */
    @Test
    fun sameEventsForOneAndFourWorkers() = runTest(timeout = 120.seconds) {
        val one = BenchEngine(parallelism = 1).fuzz(case, config()).toList()
        val four = BenchEngine(parallelism = 4).fuzz(case, config()).toList()
        assertEquals(one, four)

        val progress = one.filterIsInstance<FuzzEvent.Progress>()
        assertEquals((0 until 6).toList(), progress.map { it.epoch })
        assertTrue(progress.last().executions > 0)
        assertTrue(progress.last().coverage > 0)
        assertTrue(progress.last().queueSize > 0, "coverage gains fill the queue")
        assertEquals(FuzzEvent.Finished(StopReason.MaxEpochs, progress.last().executions), one.last())
        val found = one.filterIsInstance<FuzzEvent.ClassFound>().map { it.cls }
        assertTrue(found.isNotEmpty(), "the zero-seed and skip-last variants disagree with the others")
        assertTrue(found.map { it.partition.signature }.containsAll(listOf("0,1|2|3", "0,1,3|2", "0,1,2|3")), found.map { it.key }.toString())
        for (cls in found) assertEquals(cls.partition, BenchEngine().run(case, cls.representative).partition)

        // And again: the same seed asks the same questions; another seed asks others.
        assertEquals(one, BenchEngine(parallelism = 3).fuzz(case, config()).toList())
        assertNotEquals(one, BenchEngine().fuzz(case, config(seed = 43)).toList())
    }

    @Test
    fun sessionsMatchStateForStateAcrossWorkerCounts() = runTest(timeout = 120.seconds) {
        val a = BenchEngine(parallelism = 1).fuzzer(case, config(epochs = 4))
        val b = BenchEngine(parallelism = 4).fuzzer(case, config(epochs = 4))
        a.events().toList()
        b.events().toList()
        assertEquals(a.queue().map { Triple(it.probe, it.picks, it.coverageKey) }, b.queue().map { Triple(it.probe, it.picks, it.coverageKey) })
        assertTrue(a.queue().any { it.picks > 0 }, "queue entries are picked for mutation")
        assertEquals(a.classes, b.classes)
        assertEquals(a.coverage, b.coverage)
        assertEquals(a.executions, b.executions)
        assertEquals(a.rejected, b.rejected)
        assertEquals(4, a.epoch)
    }

    /** A session resumes from the next epoch: epoch by epoch, or paused and collected again, it emits the same events. */
    @Test
    fun resumingContinuesFromTheNextEpoch() = runTest(timeout = 120.seconds) {
        val whole = BenchEngine().fuzzer(case, config(epochs = 5)).events().toList()
        val stepped = BenchEngine(parallelism = 2).fuzzer(case, config(epochs = 5))
        val first = stepped.runEpoch() + stepped.runEpoch()
        assertEquals(2, stepped.epoch)
        val rest = stepped.events().toList()
        assertEquals(whole, first + rest)
        assertEquals(StopReason.MaxEpochs, stepped.finished)
        assertEquals(listOf(rest.last()), stepped.events().toList(), "a finished session repeats its Finished")
    }

    @Test
    fun strikesTakeEffectFromTheNextEpochAndOneLaneLeftFinishes() = runTest(timeout = 120.seconds) {
        val fuzzer = BenchEngine().fuzzer(case, config(epochs = 50))
        fuzzer.runEpoch()
        fuzzer.runEpoch()
        val queueBefore = fuzzer.queue().size
        val classesBefore = fuzzer.classes.size
        assertTrue(classesBefore > 0)
        fuzzer.applyStrike(setOf(0, 1, 3)) // strike the zero seed
        assertEquals(setOf(0, 1, 3), fuzzer.activeLanes)
        assertTrue(fuzzer.classes.none { it.isOpen && 2 in it.partition.lanes }, "no open class still names a struck lane")
        val next = fuzzer.runEpoch()
        assertTrue(next.filterIsInstance<FuzzEvent.ClassFound>().all { 2 !in it.cls.partition.lanes })
        assertTrue(fuzzer.queue().size >= queueBefore, "the queue survives the ruling")

        fuzzer.applyStrike(setOf(0))
        assertEquals(listOf<FuzzEvent>(FuzzEvent.Finished(StopReason.OneLaneLeft, fuzzer.executions)), fuzzer.events().toList())
    }

    @Test
    fun stopReasons() = runTest(timeout = 120.seconds) {
        val engine = BenchEngine()
        assertEquals(listOf<FuzzEvent>(FuzzEvent.Finished(StopReason.OneLaneLeft, 0)), engine.fuzz(case, config(lanes = setOf(1))).toList())
        assertEquals(listOf<FuzzEvent>(FuzzEvent.Finished(StopReason.MaxEpochs, 0)), engine.fuzz(case, config(epochs = 0)).toList())

        // Two correct variants never disagree; once coverage saturates the session is stable.
        val stable = engine.fuzz(case, config(epochs = 100, lanes = setOf(0, 1), stable = 2)).toList()
        val finished = assertIs<FuzzEvent.Finished>(stable.last())
        assertEquals(StopReason.Stable, finished.reason)
        assertTrue(stable.none { it is FuzzEvent.ClassFound })
        assertTrue(stable.filterIsInstance<FuzzEvent.Progress>().size < 100)

        val stopped = engine.fuzzer(case, config())
        stopped.runEpoch()
        stopped.stop()
        assertEquals(StopReason.Cancelled, assertIs<FuzzEvent.Finished>(stopped.events().toList().single()).reason)
    }

    @Test
    fun batchSeedsFollowTheBlueprint() {
        val c = config(seed = 0x1234)
        assertEquals(0x1234L xor (3L shl 20) xor 5L, c.batchSeed(3, 5))
        assertFailsWith<IllegalArgumentException> { c.copy(batchSize = 0) }
    }

    @Test
    fun queueEvictsTheLargestEntryWithNoUniqueTriple() {
        val queue = FuzzQueue(tripleCount = 8, capacity = 2)
        assertNull(queue.insert(Probe(ints(5, 6, 7)), intArrayOf(0, 1), epoch = 0))
        assertNull(queue.insert(Probe(ints(1)), intArrayOf(0, 1, 2), epoch = 0))
        // [5, 6, 7] holds no triple of its own: it goes, although [1] is older than the new entry.
        val evicted = queue.insert(Probe(ints(3, 4)), intArrayOf(3), epoch = 1)
        assertEquals(Probe(ints(5, 6, 7)), evicted?.probe)
        assertEquals(listOf(Probe(ints(1)), Probe(ints(3, 4))), queue.snapshot().map { it.probe })
        // Every entry now holds a unique triple: the largest other than the newcomer goes.
        val fallback = queue.insert(Probe(ints(9)), intArrayOf(4), epoch = 2)
        assertEquals(Probe(ints(3, 4)), fallback?.probe)
        assertEquals(listOf(Probe(ints(1)), Probe(ints(9))), queue.snapshot().map { it.probe })
        assertEquals(512, FuzzQueue.CAPACITY)

        val entry = queue.snapshot()[0]
        assertEquals(3, entry.coverage)
        assertEquals(FuzzQueue.coverageKey(intArrayOf(0, 1, 2)), entry.coverageKey)
        assertEquals(0, entry.epoch)
        queue.addPicks(intArrayOf(2, 0))
        assertEquals(listOf(2, 0), queue.snapshot().map { it.picks })
    }

    @Test
    fun selectionWeighsOneOverOnePlusPicks() {
        val queue = FuzzQueue(tripleCount = 4, capacity = 4)
        queue.insert(Probe(ints(1)), intArrayOf(0), epoch = 0)
        queue.insert(Probe(ints(2)), intArrayOf(1), epoch = 0)
        queue.addPicks(intArrayOf(0, 3)) // weights 1 and 1/4
        val entries = queue.snapshot()
        assertEquals(FuzzQueue.WEIGHT_UNIT, FuzzQueue.weight(0))
        assertEquals(FuzzQueue.WEIGHT_UNIT / 4, FuzzQueue.weight(3))

        val rng = Rng(9)
        val counts = IntArray(2)
        repeat(10_000) { counts[FuzzQueue.select(entries, rng)]++ }
        assertTrue(counts[0] in 7_700..8_300, "expected about 8,000 of 10,000, got ${counts[0]}")

        // The picks a batch has made so far count too: with 3 extra picks on entry 0 both weigh 1/4.
        val even = IntArray(2)
        val rng2 = Rng(9)
        repeat(10_000) { even[FuzzQueue.select(entries, rng2, intArrayOf(3, 0))]++ }
        assertTrue(even[0] in 4_700..5_300, "expected about 5,000, got ${even[0]}")

        val r1 = Rng(5)
        val r2 = Rng(5)
        assertEquals(List(50) { FuzzQueue.select(entries, r1) }, List(50) { FuzzQueue.select(entries, r2) })
        assertSame(entries[0].probe, queue.snapshot()[0].probe)
    }

    @Test
    fun skewedSizesFavourSmallValues() {
        val rng = Rng(1)
        val sizes = List(4_000) { ProbeGenerator.skewed(64, rng) }
        assertTrue(sizes.all { it in 0..64 })
        assertTrue(sizes.count { it < 16 } > sizes.count { it >= 48 } * 2, "u * u leans small")
        assertEquals(0, ProbeGenerator.skewed(0, rng))
    }
}
