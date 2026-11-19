package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.guards.GuardCheck
import dev.counterproof.app.engine.fuzz.guards.GuardViolation
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Audit of Epic 8: pausing an Arbitrate bench cancels the fuzzer's collector in the middle of a batch. The worker must
 * stop at the next probe (not at the end of the batch or epoch), let the `CancellationException` through, and leave
 * the session exactly as it was before the epoch, so the next collection re-runs it identically.
 */
class FuzzCancellationTest {
    private val case = CaseFixtures.maxCase()

    private val config = FuzzConfig(
        seed = 42,
        activeLanes = setOf(0, 1, 2, 3),
        guards = listOf(Guard.SortedOutput), // any per-probe guard: the worker consults it on unanimous probes
        batchSize = 48,
        batchesPerEpoch = 8,
        maxEpochs = 3,
    )

    /** Holds every guard; the first check (inside batch 0 of epoch 0) cancels [victim]. */
    private class CancelOnFirstCheck : GuardCheck {
        var victim: Job? = null
        var calls = 0
        var callsWhenCancelled = -1

        override fun check(case: CompiledCase, guard: Guard, lane: Int, probe: Probe): GuardViolation? {
            calls++
            if (callsWhenCancelled < 0) {
                callsWhenCancelled = calls
                victim?.cancel()
            }
            return null
        }
    }

    @Test
    fun cancellingMidBatchStopsAtTheNextProbeAndLeavesTheEpochUntouched() = runTest(timeout = 120.seconds) {
        val guard = CancelOnFirstCheck()
        val fuzzer = DifferentialFuzzer(case, config, guardCheck = guard)
        val events = ArrayList<FuzzEvent>()
        val job = launch { fuzzer.events().collect { events += it } }
        guard.victim = job
        job.join()

        assertTrue(job.isCancelled, "the collector was cancelled, not completed")
        assertTrue(events.isEmpty(), "no event of the interrupted epoch escapes: $events")
        // One check per unanimous probe: without a check between probes the whole epoch (384 probes) would run on.
        assertEquals(guard.callsWhenCancelled, guard.calls, "the batch stopped at the probe after the cancel")
        assertEquals(0, fuzzer.epoch)
        assertEquals(0L, fuzzer.executions)
        assertEquals(0L, fuzzer.rejected)
        assertEquals(0, fuzzer.coverage)
        assertTrue(fuzzer.queue().isEmpty())
        assertTrue(fuzzer.classes.isEmpty())
        assertTrue(fuzzer.brokenGuards.isEmpty())
        assertNull(fuzzer.finished, "a pause is not a stop")

        // Resuming re-runs the interrupted epoch exactly as a session that was never interrupted.
        val fresh = DifferentialFuzzer(case, config, guardCheck = GuardCheck.None).events().toList()
        assertEquals(fresh, fuzzer.events().toList())
        assertEquals(StopReason.MaxEpochs, fuzzer.finished)
    }
}
