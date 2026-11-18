@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.RecordedRun
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.presentation.components.replay.TraceUi
import dev.counterproof.app.presentation.screens.replay.state.TraceController
import dev.counterproof.app.presentation.screens.replay.state.TraceLaneSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Seek ordering and playback lifecycle of [TraceController] on the real engine and the inline `longest-run` case:
 * a user seek, a step or a pause stops playback; a burst of seeks leaves the Watch at the newest step; a seek
 * in flight when another recording loads never lands on it.
 */
class TraceControllerTest {
    private val case = CaseFixtures.longestRun()
    private val specs = case.lanes.map { TraceLaneSpec(it.index, it.label, sealed = false) }

    /** Controller scopes: foreground (so advanceUntilIdle runs their seeks), cancelled after each test. */
    private val jobs = mutableListOf<Job>()

    @AfterTest
    fun tearDown() = jobs.forEach { it.cancel() }

    private fun record(vararg xs: Int): RecordedRun = CaseFixtures.engine.record(case, Probe(ProbeValue.IntArrV(xs.toList())))

    private suspend fun TestScope.controller(run: RecordedRun): TraceController {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + Job().also { jobs += it })
        val c = TraceController(CaseFixtures.engine, dispatcher, scope)
        c.load(run, specs)
        advanceUntilIdle()
        return c
    }

    private val TraceController.t: TraceUi get() = assertNotNull(trace.value)

    @Test
    fun `a user seek stops playback and the scrubbed step wins`() = runTest {
        val c = controller(record(7, 3, 3, 9, 4, 4, 8, 1, 6, 2, 5, 7, 9))
        c.seek(0)
        advanceUntilIdle()
        c.togglePlay()
        advanceTimeBy(TraceController.FRAME_MS * 3 + 1)
        runCurrent()
        assertTrue(c.t.playing)
        assertTrue(c.t.playhead in 1 until c.t.maxSteps)

        c.seek(2)
        assertFalse(c.t.playing, "a scrub stops playback")
        advanceTimeBy(TraceController.FRAME_MS * 20)
        advanceUntilIdle()
        assertEquals(2L, c.t.playhead, "no further playback ticks move the playhead")
        assertEquals(2L, c.t.watch?.lane(0)?.step)

        c.togglePlay()
        advanceTimeBy(TraceController.FRAME_MS + 1)
        runCurrent()
        c.stepBy(1)
        val after = c.t.playhead
        advanceTimeBy(TraceController.FRAME_MS * 20)
        advanceUntilIdle()
        assertFalse(c.t.playing)
        assertEquals(after, c.t.playhead)
    }

    @Test
    fun `pause stops playback, as does loading another recording`() = runTest {
        val first = record(7, 3, 3, 9, 4, 4, 8, 1, 6, 2, 5, 7, 9)
        val c = controller(first)
        c.seek(0)
        c.togglePlay()
        advanceTimeBy(TraceController.FRAME_MS + 1)
        runCurrent()
        c.pause()
        val at = c.t.playhead
        advanceTimeBy(TraceController.FRAME_MS * 20)
        advanceUntilIdle()
        assertFalse(c.t.playing)
        assertEquals(at, c.t.playhead)

        c.togglePlay()
        runCurrent()
        val second = record(0, 0)
        c.load(second, specs)
        advanceTimeBy(TraceController.FRAME_MS * 20)
        advanceUntilIdle()
        assertSame(second, c.recorded)
        assertFalse(c.t.playing, "a new recording never inherits the old playback")
        assertEquals(second.firstDivergence?.stepA ?: c.t.maxSteps, c.t.playhead)
    }

    @Test
    fun `a burst of seeks leaves the watch at the newest step`() = runTest {
        val c = controller(record(7, 3, 3, 9, 4, 4, 8, 1, 6))
        for (s in listOf(1L, 9L, 3L, 12L, 5L)) c.seek(s)
        advanceUntilIdle()

        assertEquals(5L, c.t.playhead)
        assertEquals(5L, c.t.watch?.lane(0)?.step, "the Watch shows the newest seek, never an older one")
        assertEquals(5L, c.t.watch?.lane(1)?.step)
    }

    @Test
    fun `a seek in flight when another recording loads is dropped`() = runTest {
        val c = controller(record(7, 3, 3, 9, 4, 4, 8, 1, 6))
        c.seek(11)
        runCurrent() // the seek is now running on the engine dispatcher
        val next = record(0, 0)
        c.load(next, specs)
        advanceUntilIdle()

        val t = c.t
        assertEquals(next.lanes.maxOf { it.steps }, t.maxSteps)
        val expected = next.firstDivergence?.stepA ?: t.maxSteps
        assertEquals(expected, t.playhead)
        assertEquals(expected, t.watch?.lane(0)?.step, "the old recording's step 11 never reaches the new Watch")
    }
}
